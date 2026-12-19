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
    fun migratesLegacyPlaintextFilesWithoutChangingTheirContents() {
        val directory = Files.createTempDirectory("vault-migration-test").toFile()
        val legacy = File(directory, "legacy-photo.jpg")
        val original = "legacy private file".toByteArray()
        legacy.writeBytes(original)
        val restored = File(directory, "restored.bin")
        val crypto = testCipher()

        assertTrue(crypto.migrateDirectory(directory))
        assertTrue(crypto.isEncrypted(legacy))
        assertTrue(crypto.decrypt(legacy, restored))
        assertArrayEquals(original, restored.readBytes())
    }
}
