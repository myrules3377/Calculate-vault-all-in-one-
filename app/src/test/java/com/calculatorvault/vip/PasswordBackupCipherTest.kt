package com.calculatorvault.vip

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class PasswordBackupCipherTest {
    private val password = "A-strong-backup-passphrase".toCharArray()

    @Test
    fun encryptsAndDecryptsPortableBackupData() {
        val original = ByteArray(32_000) { (it % 251).toByte() }
        val encrypted = ByteArrayOutputStream()
        PasswordBackupCipher.encrypt(ByteArrayInputStream(original), encrypted, password)
        val restored = ByteArrayOutputStream()
        PasswordBackupCipher.decrypt(ByteArrayInputStream(encrypted.toByteArray()), restored, password)
        assertArrayEquals(original, restored.toByteArray())
    }

    @Test
    fun rejectsWrongPasswordAndTamperedData() {
        val encrypted = ByteArrayOutputStream()
        PasswordBackupCipher.encrypt(ByteArrayInputStream("vault backup".toByteArray()), encrypted, password)
        val bytes = encrypted.toByteArray()
        val wrongPasswordOutput = ByteArrayOutputStream()
        assertFalse(runCatching {
            PasswordBackupCipher.decrypt(ByteArrayInputStream(bytes), wrongPasswordOutput, "incorrect-passphrase".toCharArray())
        }.isSuccess)

        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertFalse(runCatching {
            PasswordBackupCipher.decrypt(ByteArrayInputStream(bytes), ByteArrayOutputStream(), password)
        }.isSuccess)
    }

    @Test
    fun rejectsTruncatedAndInvalidContainers() {
        assertFalse(runCatching {
            PasswordBackupCipher.decrypt(ByteArrayInputStream(byteArrayOf(1, 2, 3)), ByteArrayOutputStream(), password)
        }.isSuccess)
        val tooShort = ByteArrayOutputStream()
        PasswordBackupCipher.encrypt(ByteArrayInputStream("x".toByteArray()), tooShort, password)
        assertTrue(tooShort.size() > 32)
        assertFalse(runCatching {
            PasswordBackupCipher.decrypt(ByteArrayInputStream(tooShort.toByteArray().copyOf(12)), ByteArrayOutputStream(), password)
        }.isSuccess)
    }

    @Test
    fun failedFileRestorePreservesExistingDestination() {
        val directory = java.nio.file.Files.createTempDirectory("backup-preserve-test").toFile()
        val source = java.io.File(directory, "backup.cvb")
        val destination = java.io.File(directory, "restored.zip").apply { writeText("keep-existing-data") }
        val encrypted = ByteArrayOutputStream()
        PasswordBackupCipher.encrypt(ByteArrayInputStream("backup-data".toByteArray()), encrypted, password)
        val tampered = encrypted.toByteArray().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        source.writeBytes(tampered)

        assertFalse(PasswordBackupCipher.decryptFile(source, destination, password))
        assertTrue(destination.readText() == "keep-existing-data")
    }

    @Test
    fun rejectsShortPasswords() {
        assertFalse(runCatching {
            PasswordBackupCipher.encrypt(ByteArrayInputStream(byteArrayOf(1)), ByteArrayOutputStream(), "short".toCharArray())
        }.isSuccess)
    }
}
