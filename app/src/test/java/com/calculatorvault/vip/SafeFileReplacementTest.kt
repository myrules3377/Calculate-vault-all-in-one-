package com.calculatorvault.vip

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SafeFileReplacementTest {
    @Test fun replacesExistingFileWithCompletedTemporaryFile() {
        val directory = Files.createTempDirectory("safe-replace-test").toFile()
        val destination = File(directory, "vault-item.bin").apply { writeText("old-content") }
        val temporary = File(directory, "vault-item.bin.partial").apply { writeText("new-content") }
        assertTrue(replaceFileSafely(temporary, destination))
        assertFalse(temporary.exists())
        assertArrayEquals("new-content".toByteArray(), destination.readBytes())
    }

    @Test fun missingTemporaryFileDoesNotDeleteExistingData() {
        val directory = Files.createTempDirectory("safe-replace-missing-test").toFile()
        val destination = File(directory, "vault-item.bin").apply { writeText("keep-this") }
        assertFalse(replaceFileSafely(File(directory, "missing.partial"), destination))
        assertArrayEquals("keep-this".toByteArray(), destination.readBytes())
    }

    @Test fun rejectsTemporaryFileFromAnotherDirectory() {
        val directory = Files.createTempDirectory("safe-replace-parent-test").toFile()
        val other = Files.createTempDirectory("safe-replace-other-test").toFile()
        val destination = File(directory, "vault-item.bin").apply { writeText("keep-this") }
        val temporary = File(other, "replacement.partial").apply { writeText("new-content") }
        assertFalse(replaceFileSafely(temporary, destination))
        assertArrayEquals("keep-this".toByteArray(), destination.readBytes())
    }
}
