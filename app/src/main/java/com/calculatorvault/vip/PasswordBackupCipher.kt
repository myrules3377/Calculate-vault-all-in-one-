package com.calculatorvault.vip

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-encrypted portable backup container.
 * Format: CVB1 | 16-byte salt | 12-byte IV | AES-256-GCM ciphertext + tag.
 */
internal object PasswordBackupCipher {
    private val MAGIC = byteArrayOf(0x43, 0x56, 0x42, 0x31) // CVB1
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val TAG_BITS = 128
    private const val MIN_PASSWORD_LENGTH = 10

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKeySpec {
        require(password.size >= MIN_PASSWORD_LENGTH) { "Backup password must contain at least 10 characters." }
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    fun encrypt(input: InputStream, output: OutputStream, password: CharArray) {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(TAG_BITS, iv))
        output.write(MAGIC)
        output.write(salt)
        output.write(iv)
        CipherOutputStream(output, cipher).use { encrypted -> input.copyTo(encrypted) }
    }

    fun decrypt(input: InputStream, output: OutputStream, password: CharArray) {
        val magic = ByteArray(MAGIC.size)
        require(readFully(input, magic) && magic.contentEquals(MAGIC)) { "Invalid backup file." }
        val salt = ByteArray(SALT_BYTES)
        val iv = ByteArray(IV_BYTES)
        require(readFully(input, salt) && readFully(input, iv)) { "Backup file is incomplete." }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt), GCMParameterSpec(TAG_BITS, iv))
        CipherInputStream(input, cipher).use { decrypted -> decrypted.copyTo(output) }
    }

    fun encryptFile(source: File, destination: File, password: CharArray): Boolean =
        transformFile(source, destination) { input, output -> encrypt(input, output, password) }

    fun decryptFile(source: File, destination: File, password: CharArray): Boolean =
        transformFile(source, destination) { input, output -> decrypt(input, output, password) }

    private fun transformFile(source: File, destination: File, transform: (InputStream, OutputStream) -> Unit): Boolean {
        val parent = destination.parentFile ?: return false
        if (!parent.exists() && !parent.mkdirs()) return false
        val temp = File(parent, destination.name + ".partial")
        return try {
            FileInputStream(source).use { input ->
                FileOutputStream(temp).use { output -> transform(input, output) }
            }
            if (destination.exists() && !destination.delete()) return false
            temp.renameTo(destination).also { if (!it) temp.delete() }
        } catch (_: Exception) {
            temp.delete()
            false
        }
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
}
