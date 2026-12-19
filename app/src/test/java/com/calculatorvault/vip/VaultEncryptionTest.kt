package com.calculatorvault.vip

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator

class VaultEncryptionTest {
    private fun testCipher(): VaultEncryption {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return VaultEncryption(null) { key }
    }

    @Test
    fun encryptsAndDecryptsFileWithAuthenticatedCiphertext() {
        val directory = Files.createTempDirectory("vault-encryption-test").toFile()
        val source = "private vault content".toByteArray()
        val encrypted = File(directory, "item.bin")
        val decrypted = File(directory, "restored.bin")
        val crypto = testCipher()

        assertTrue(crypto.encrypt(ByteArrayInputStream(source), encrypted))
        assertTrue(crypto.isEncrypted(encrypted))
        assertTrue(crypto.decrypt(encrypted, decrypted))
        assertArrayEquals(source, decrypted.readBytes())
    }

    @Test
    fun supportsEmptyFilesWithValidGcmAuthenticationTag() {
        val directory = Files.createTempDirectory("vault-empty-test").toFile()
        val encrypted = File(directory, "empty.enc")
        val decrypted = File(directory, "empty.clear")
        val crypto = testCipher()

        assertTrue(crypto.encrypt(ByteArrayInputStream(byteArrayOf()), encrypted))
        assertTrue(crypto.isEncrypted(encrypted))
        assertTrue(crypto.decrypt(encrypted, decrypted))
        assertArrayEquals(byteArrayOf(), decrypted.readBytes())
    }

    @Test
    fun rejectsCiphertextTampering() {
        val directory = Files.createTempDirectory("vault-tamper-test").toFile()
        val encrypted = File(directory, "item.bin")
        val decrypted = File(directory, "restored.bin")
        val crypto = testCipher()

        assertTrue(crypto.encrypt(ByteArrayInputStream("secret".toByteArray()), encrypted))
        decrypted.writeText("keep-existing-data")
        val bytes = encrypted.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
        encrypted.writeBytes(bytes)

        assertFalse(crypto.decrypt(encrypted, decrypted))
        assertTrue(decrypted.exists())
        assertTrue(decrypted.readText() == "keep-existing-data")
    }

    @Test
    fun newVaultItemsRemainPlainForFastAccess() {
        val directory = Files.createTempDirectory("vault-plain-test").toFile()
        val source = "private vault content".toByteArray()
        val item = File(directory, "photo.jpg")
        val restored = File(directory, "restored.jpg")
        val crypto = testCipher()

        assertTrue(crypto.copyUnencrypted(ByteArrayInputStream(source), item))
        assertFalse(crypto.isEncrypted(item))
        assertTrue(crypto.decrypt(item, restored))
        assertArrayEquals(source, restored.readBytes())
        assertTrue(crypto.migrateDirectory(directory))
        assertFalse(crypto.isEncrypted(item))
    }

    @Test
    fun chunkedVideoEncryptionSupportsAuthenticatedRandomAccessAndFullRestore() {
        val directory = Files.createTempDirectory("vault-chunked-test").toFile()
        val source = ByteArray(VaultEncryption.CHUNK_SIZE + 12345) { (it * 31).toByte() }
        val encrypted = File(directory, "video.cvg")
        val restored = File(directory, "restored-video.bin")
        val crypto = testCipher()

        assertTrue(crypto.encryptChunked(ByteArrayInputStream(source), encrypted))
        assertTrue(crypto.isEncrypted(encrypted))
        assertTrue(crypto.isChunked(encrypted))
        val info = crypto.chunkedInfo(encrypted)
        assertTrue(info.chunkCount == 2L)
        assertArrayEquals(source.copyOfRange(VaultEncryption.CHUNK_SIZE, source.size),
            crypto.decryptChunk(encrypted, info, 1L))
        assertTrue(crypto.decrypt(encrypted, restored))
        assertArrayEquals(source, restored.readBytes())
    }

    @Test
    fun chunkedVideoRejectsTamperedChunkWithoutReplacingExistingRestore() {
        val directory = Files.createTempDirectory("vault-chunked-tamper-test").toFile()
        val encrypted = File(directory, "video.cvg")
        val restored = File(directory, "restored.bin")
        val crypto = testCipher()
        assertTrue(crypto.encryptChunked(ByteArrayInputStream(ByteArray(100_000) { it.toByte() }), encrypted))
        restored.writeText("keep-existing-data")

        val bytes = encrypted.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x01).toByte()
        encrypted.writeBytes(bytes)

        assertFalse(crypto.decrypt(encrypted, restored))
        assertTrue(restored.readText() == "keep-existing-data")
    }


    @Test
    fun migratesLegacyEncryptedVideoToChunkedWithoutChangingContent() {
        val directory = Files.createTempDirectory("vault-video-migration-test").toFile()
        val legacy = File(directory, "legacy-video.mp4")
        val restored = File(directory, "restored-video.mp4")
        val original = ByteArray(180_000) { (it * 7).toByte() }
        val crypto = testCipher()

        assertTrue(crypto.encrypt(ByteArrayInputStream(original), legacy))
        assertTrue(!crypto.isChunked(legacy))
        assertTrue(crypto.migrateLegacyVideoToChunked(legacy))
        assertTrue(crypto.isChunked(legacy))
        assertTrue(crypto.decrypt(legacy, restored))
        assertArrayEquals(original, restored.readBytes())
    }

}
