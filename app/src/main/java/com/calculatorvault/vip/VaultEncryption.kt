package com.calculatorvault.vip

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM storage backed by a non-exportable Android Keystore key.
 * File format: 4-byte magic, 12-byte IV, authenticated ciphertext + 16-byte tag.
 */
internal class VaultEncryption(
    private val context: Context?,
    private val testKeyProvider: (() -> SecretKey)? = null
) {
    companion object {
        private const val KEY_ALIAS = "calculator_vault_file_key_v1"
        private val MAGIC = byteArrayOf(0x43, 0x56, 0x47, 0x31) // CVG1
        private val CHUNK_MAGIC = byteArrayOf(0x43, 0x56, 0x47, 0x32) // CVG2
        internal const val CHUNK_SIZE = 1024 * 1024
        internal const val CHUNK_HEADER_SIZE = 24
        internal const val CHUNK_TAG_SIZE = 16
        private const val IV_LENGTH = 12
        private const val TAG_BITS = 128
    }

    @Volatile private var cachedSecretKey: SecretKey? = null

    private fun key(): SecretKey {
        cachedSecretKey?.let { return it }
        return synchronized(this) {
            cachedSecretKey?.let { return@synchronized it }
            val loaded = testKeyProvider?.invoke() ?: run {
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                (store.getKey(KEY_ALIAS, null) as? SecretKey) ?: run {
                    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                    generator.init(
                        KeyGenParameterSpec.Builder(
                            KEY_ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                        ).setKeySize(256)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setRandomizedEncryptionRequired(true)
                            .build()
                    )
                    generator.generateKey()
                }
            }
            cachedSecretKey = loaded
            loaded
        }
    }

    fun isEncrypted(file: File): Boolean {
        if (!file.isFile || file.length() < MAGIC.size) return false
        return try {
            FileInputStream(file).use { input ->
                val header = ByteArray(MAGIC.size)
                if (!readFully(input, header)) false
                else when {
                    header.contentEquals(MAGIC) -> file.length() >= MAGIC.size + IV_LENGTH + 16
                    header.contentEquals(CHUNK_MAGIC) -> file.length() >= CHUNK_HEADER_SIZE
                    else -> false
                }
            }
        } catch (_: Exception) { false }
    }

    /** Copies new vault items without app-level encryption for faster media access. */
    fun copyUnencrypted(input: InputStream, destination: File): Boolean {
        val temp = File(destination.parentFile, destination.name + ".copying")
        return try {
            destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) return false }
            FileOutputStream(temp).use { output -> input.copyTo(output, 256 * 1024) }
            replaceFileSafely(temp, destination).also { if (!it) temp.delete() }
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    private fun replaceFileSafely(temp: File, destination: File): Boolean {
        val backup = File(destination.parentFile, destination.name + ".replace-backup")
        backup.delete()
        if (destination.exists() && !destination.renameTo(backup)) return false
        if (temp.renameTo(destination)) {
            backup.delete()
            return true
        }
        if (backup.exists()) backup.renameTo(destination)
        return false
    }

    fun encrypt(input: InputStream, destination: File): Boolean {
        val temp = File(destination.parentFile, destination.name + ".encrypting")
        return try {
            destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) return false }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            FileOutputStream(temp).use { raw ->
                raw.write(MAGIC)
                raw.write(cipher.iv)
                CipherOutputStream(raw, cipher).use { encrypted -> input.copyTo(encrypted, 256 * 1024) }
            }
            if (temp.length() < MAGIC.size + IV_LENGTH + 16) {
                temp.delete()
                false
            } else {
                replaceFileSafely(temp, destination).also { if (!it) temp.delete() }
            }
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    fun decrypt(encryptedFile: File, destination: File): Boolean {
        if (!isEncrypted(encryptedFile)) {
            return try { FileInputStream(encryptedFile).use { copyUnencrypted(it, destination) } }
            catch (_: Exception) { false }
        }
        if (isChunked(encryptedFile)) return decryptChunkedToFile(encryptedFile, destination)
        val temp = File(destination.parentFile, destination.name + ".decrypting")
        return try {
            FileInputStream(encryptedFile).use { raw ->
                val header = ByteArray(MAGIC.size)
                require(readFully(raw, header) && header.contentEquals(MAGIC)) { "Invalid vault file" }
                val iv = ByteArray(IV_LENGTH)
                require(readFully(raw, iv)) { "Invalid vault header" }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
                destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) return false }
                FileOutputStream(temp).use { output ->
                    CipherInputStream(raw, cipher).use { decrypted -> decrypted.copyTo(output, 256 * 1024) }
                }
            }
            // An authenticated empty file is valid; the GCM tag still proves integrity.
            replaceFileSafely(temp, destination).also { if (!it) temp.delete() }
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }


    internal data class ChunkedInfo(val chunkSize: Int, val plainLength: Long, val noncePrefix: ByteArray) {
        val chunkCount: Long get() = if (plainLength == 0L) 0L else (plainLength + chunkSize - 1) / chunkSize
    }

    fun isChunked(file: File): Boolean = try {
        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4)
            raf.readFully(magic)
            magic.contentEquals(CHUNK_MAGIC)
        }
    } catch (_: Exception) { false }

    internal fun chunkedInfo(file: File): ChunkedInfo {
        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4); raf.readFully(magic)
            require(magic.contentEquals(CHUNK_MAGIC)) { "Unsupported vault video format" }
            val size = raf.readInt()
            val length = raf.readLong()
            val prefix = ByteArray(8); raf.readFully(prefix)
            require(size in 64 * 1024..4 * 1024 * 1024 && length >= 0L) { "Invalid chunked vault header" }
            val count = if (length == 0L) 0L else (length + size - 1) / size
            val expected = CHUNK_HEADER_SIZE.toLong() + length + count * CHUNK_TAG_SIZE
            require(raf.length() == expected) { "Incomplete or damaged encrypted video" }
            return ChunkedInfo(size, length, prefix)
        }
    }

    fun encryptChunked(input: InputStream, destination: File): Boolean {
        val temp = File(destination.parentFile, destination.name + ".encrypting")
        return try {
            destination.parentFile?.let { if (!it.exists() && !it.mkdirs()) return false }
            val prefix = ByteArray(8).also { java.security.SecureRandom().nextBytes(it) }
            val buffer = ByteArray(CHUNK_SIZE)
            var total = 0L
            FileOutputStream(temp).use { output ->
                output.write(CHUNK_MAGIC)
                output.write(ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).putInt(CHUNK_SIZE).putLong(-1L).array())
                output.write(prefix)
                var index = 0L
                while (true) {
                    var count = 0
                    while (count < buffer.size) {
                        val n = input.read(buffer, count, buffer.size - count)
                        if (n < 0) break
                        if (n == 0) continue
                        count += n
                    }
                    if (count == 0) break
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    val nonce = ByteBuffer.allocate(12).put(prefix).putInt(index.toInt()).array()
                    cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
                    cipher.updateAAD(ByteBuffer.allocate(8).putLong(index).array())
                    output.write(cipher.doFinal(buffer, 0, count))
                    total += count
                    index++
                    if (count < buffer.size) break
                }
            }
            RandomAccessFile(temp, "rw").use { raf ->
                raf.seek(8L)
                raf.writeLong(total)
                raf.fd.sync()
            }
            val info = chunkedInfo(temp)
            if (info.plainLength != total) { temp.delete(); false }
            else replaceFileSafely(temp, destination).also { if (!it) temp.delete() }
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    internal fun decryptChunk(file: File, info: ChunkedInfo, index: Long): ByteArray {
        require(index in 0 until info.chunkCount) { "Invalid video chunk" }
        val plainOffset = index * info.chunkSize
        val plainCount = minOf(info.chunkSize.toLong(), info.plainLength - plainOffset).toInt()
        val encrypted = ByteArray(plainCount + CHUNK_TAG_SIZE)
        val physicalOffset = CHUNK_HEADER_SIZE.toLong() + index * (info.chunkSize.toLong() + CHUNK_TAG_SIZE)
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(physicalOffset)
            raf.readFully(encrypted)
        }
        val nonce = ByteBuffer.allocate(12).put(info.noncePrefix).putInt(index.toInt()).array()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(ByteBuffer.allocate(8).putLong(index).array())
        return cipher.doFinal(encrypted)
    }

    /** Decrypts a vault item directly to a caller-owned output stream without a plaintext temp file. */
    fun decryptToOutputStream(encryptedFile: File, output: java.io.OutputStream): Boolean {
        if (!encryptedFile.isFile) return false
        return try {
            if (!isEncrypted(encryptedFile)) {
                FileInputStream(encryptedFile).use { it.copyTo(output, 256 * 1024) }
                output.flush()
                return true
            }
            if (isChunked(encryptedFile)) {
                val info = chunkedInfo(encryptedFile)
                var index = 0L
                while (index < info.chunkCount) {
                    output.write(decryptChunk(encryptedFile, info, index))
                    index++
                }
            } else {
                FileInputStream(encryptedFile).use { raw ->
                    val magic = ByteArray(MAGIC.size)
                    require(readFully(raw, magic) && magic.contentEquals(MAGIC)) { "Invalid vault file" }
                    val iv = ByteArray(IV_LENGTH)
                    require(readFully(raw, iv)) { "Invalid vault header" }
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
                    CipherInputStream(raw, cipher).use { decrypted -> decrypted.copyTo(output, 256 * 1024) }
                }
            }
            output.flush()
            true
        } catch (_: Exception) {
            false
        }
    }
    private fun decryptChunkedToFile(encryptedFile: File, destination: File): Boolean {
        val temp = File(destination.parentFile, destination.name + ".decrypting")
        return try {
            val info = chunkedInfo(encryptedFile)
            FileOutputStream(temp).use { output ->
                var index = 0L
                while (index < info.chunkCount) {
                    output.write(decryptChunk(encryptedFile, info, index))
                    index++
                }
            }
            replaceFileSafely(temp, destination).also { if (!it) temp.delete() }
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }


    /** Converts legacy whole-file CVG1 video encryption directly into authenticated chunks. */
    fun migrateLegacyVideoToChunked(file: File): Boolean {
        if (isChunked(file)) return true
        if (!isEncrypted(file)) return false
        val temp = File(file.parentFile, file.name + ".chunk-migration")
        val backup = File(file.parentFile, file.name + ".legacy-backup")
        temp.delete()
        return try {
            val converted = FileInputStream(file).use { raw ->
                val magic = ByteArray(MAGIC.size)
                require(readFully(raw, magic) && magic.contentEquals(MAGIC)) { "Not a legacy encrypted video" }
                val iv = ByteArray(IV_LENGTH)
                require(readFully(raw, iv)) { "Invalid legacy video header" }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
                CipherInputStream(raw, cipher).use { decrypted -> encryptChunked(decrypted, temp) }
            }
            if (!converted || !isChunked(temp)) {
                temp.delete()
                return false
            }
            backup.delete()
            if (!file.renameTo(backup)) {
                temp.delete()
                return false
            }
            if (!temp.renameTo(file)) {
                backup.renameTo(file)
                temp.delete()
                return false
            }
            backup.delete()
            true
        } catch (_: Exception) {
            temp.delete()
            if (!file.exists() && backup.exists()) backup.renameTo(file)
            false
        }
    }

    /** Encrypts legacy plaintext files in-place; keeps the original if conversion fails. */
    fun migrateDirectory(directory: File, migratePlaintext: Boolean = false): Boolean {
        if (!directory.exists()) return true
        val files = directory.listFiles() ?: return false
        // Recover interrupted legacy-video swaps before treating directory leftovers as user files.
        for (backup in files.filter { it.name.endsWith(".legacy-backup") }) {
            val original = File(directory, backup.name.removeSuffix(".legacy-backup"))
            if (!original.exists()) {
                if (!backup.renameTo(original)) return false
            } else if (isEncrypted(original)) {
                backup.delete()
            }
        }
        for (partial in directory.listFiles() ?: return false) {
            if (partial.name.endsWith(".chunk-migration") ||
                partial.name.endsWith(".chunk-migration.encrypting")) partial.delete()
        }
        // Recover or clean up leftovers from every possible migration interruption point.
        for (backup in files.filter { it.name.endsWith(".plaintext-backup") }) {
            val original = File(directory, backup.name.removeSuffix(".plaintext-backup"))
            if (original.exists() && isEncrypted(original)) {
                backup.delete()
            } else if (!original.exists()) {
                if (!backup.renameTo(original)) return false
            }
        }
        for (file in files.filter { it.name.endsWith(".migration") }) {
            val original = File(directory, file.name.removeSuffix(".migration"))
            val backup = File(directory, original.name + ".plaintext-backup")
            if (!original.exists() && isEncrypted(file)) {
                if (!file.renameTo(original)) return false
            } else {
                file.delete()
            }
            if (original.exists()) backup.delete()
        }
        if (migratePlaintext) {
        for (file in directory.listFiles() ?: return false) {
            if (!file.isFile || file.name.endsWith(".encrypting") || file.name.endsWith(".decrypting") ||
                file.name.endsWith(".migration") || file.name.endsWith(".plaintext-backup") ||
                file.name.endsWith(".legacy-backup") || file.name.endsWith(".chunk-migration") ||
                file.name.endsWith(".chunk-migration.encrypting")) continue
            if (isEncrypted(file)) continue
            val encrypted = File(directory, file.name + ".migration")
            val success = FileInputStream(file).use { encrypt(it, encrypted) }
            if (!success) {
                encrypted.delete()
                return false
            }
            val backup = File(directory, file.name + ".plaintext-backup")
            if (!file.renameTo(backup)) {
                encrypted.delete()
                return false
            }
            if (!encrypted.renameTo(file)) {
                backup.renameTo(file)
                encrypted.delete()
                return false
            }
            backup.delete()
        }
        }
        return true
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var offset = 0
        while (offset < buffer.size) {
            val count = input.read(buffer, offset, buffer.size - offset)
            if (count < 0) return false
            offset += count
        }
        return true
    }

    fun decryptToCache(file: File): File? {
        if (!file.isFile) return null
        if (!isEncrypted(file)) return file
        val appContext = context ?: return null
        val cache = File(appContext.cacheDir, "vault-preview")
        if (!cache.exists() && !cache.mkdirs()) return null
        val output = File(cache, file.name + ".clear")
        val marker = File(cache, file.name + ".verified")
        val sourceStamp = "${file.length()}:${file.lastModified()}"
        if (output.isFile && marker.isFile && runCatching { marker.readText() == sourceStamp }.getOrDefault(false)) return output
        output.delete()
        marker.delete()
        if (!decrypt(file, output)) return null
        return try { marker.writeText(sourceStamp); output } catch (_: Exception) { output.delete(); null }
    }

    fun clearPreviewCache() {
        val appContext = context ?: return
        File(appContext.cacheDir, "vault-preview").deleteRecursively()
    }
}
