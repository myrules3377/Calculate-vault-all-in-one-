package com.calculatorvault.vip

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Portable backup: decrypts each device-bound vault file, places it in a ZIP,
 * then encrypts the complete archive with a user password. Restore stages and
 * encrypts every item with this device's Keystore key before committing files.
 */
internal class VaultBackupManager(private val context: Context) {
    private val encryption = VaultEncryption(context)
    private val roots = linkedMapOf(
        "photos" to File(context.filesDir, "photo-vault"),
        "videos" to File(context.filesDir, "video-vault"),
        "documents" to File(context.filesDir, "documents-vault"),
        "audios" to File(context.filesDir, "audio-vault")
    )
    private val restoresDirectory = File(context.filesDir, "restores")

    suspend fun listRestoreFolders(): List<File> = withContext(Dispatchers.IO) {
        restoresDirectory.listFiles()
            ?.filter { it.isDirectory }
            ?.sortedByDescending { it.name }
            ?: emptyList()
    }

    suspend fun exportBackup(destination: Uri, password: CharArray): Result<Int> = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "vault-backup-${UUID.randomUUID()}")
        val zip = File(work, "backup.zip")
        val encrypted = File(work, "backup.cvb")
        var exportedCount = 0
        try {
            require(password.size >= 10) { "Backup password must contain at least 10 characters." }
            require(work.mkdirs()) { "Could not create temporary backup workspace." }
            ZipOutputStream(FileOutputStream(zip)).use { output ->
                output.putNextEntry(ZipEntry("CV_BACKUP_V1"))
                output.write("Calculator Vault VIP portable backup v1".toByteArray(Charsets.UTF_8))
                output.closeEntry()
                roots.forEach { (category, directory) ->
                    if (!directory.exists()) return@forEach
                    require(encryption.migrateDirectory(directory)) { "Could not prepare $category vault." }
                    directory.listFiles()?.filter { it.isFile && encryption.isEncrypted(it) }?.forEach { source ->
                        val clear = File(work, "clear-${UUID.randomUUID()}")
                        try {
                            check(encryption.decrypt(source, clear)) { "Could not read a $category vault item." }
                            val audioExtensions = setOf("mp3", "wav", "m4a", "aac", "ogg", "flac", "opus", "wma")
                            val backupCategory = if (category == "documents" && source.extension.lowercase() in audioExtensions) "audios" else category
                            output.putNextEntry(ZipEntry("$backupCategory/${source.name}"))
                            FileInputStream(clear).use { it.copyTo(output) }
                            output.closeEntry()
                            exportedCount++
                        } finally { clear.delete() }
                    }
                }
            }
            check(PasswordBackupCipher.encryptFile(zip, encrypted, password)) { "Could not encrypt backup archive." }
            context.contentResolver.openOutputStream(destination, "wt")?.use { output ->
                FileInputStream(encrypted).use { it.copyTo(output) }
            } ?: error("Could not open the selected backup destination.")
            Result.success(exportedCount)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            work.deleteRecursively()
        }
    }

    suspend fun restoreBackup(source: Uri, password: CharArray): Result<Int> = withContext(Dispatchers.IO) {
        val work = File(context.cacheDir, "vault-restore-${UUID.randomUUID()}")
        val encrypted = File(work, "backup.cvb")
        val zip = File(work, "backup.zip")
        val staging = File(work, "staged")
        val committed = mutableListOf<File>()
        val staged = linkedMapOf<String, File>()
        try {
            require(password.size >= 10) { "Backup password must contain at least 10 characters." }
            require(work.mkdirs()) { "Could not create temporary restore workspace." }
            context.contentResolver.openInputStream(source)?.use { input ->
                FileOutputStream(encrypted).use { input.copyTo(it) }
            } ?: error("Could not open the selected backup.")
            check(PasswordBackupCipher.decryptFile(encrypted, zip, password)) {
                "Backup password is incorrect or the backup is damaged."
            }
            require(staging.mkdirs()) { "Could not prepare restore staging." }
            var count = 0
            var totalBytes = 0L
            val seen = mutableSetOf<String>()
            ZipInputStream(FileInputStream(zip)).use { input ->
                var entry = input.nextEntry
                var foundManifest = false
                while (entry != null) {
                    if (!entry.isDirectory) {
                        if (entry.name == "CV_BACKUP_V1") {
                            val marker = input.readBytes().toString(Charsets.UTF_8)
                            require(marker == "Calculator Vault VIP portable backup v1") { "Unsupported backup format." }
                            foundManifest = true
                        } else {
                            val parts = entry.name.split('/')
                            require(parts.size == 2 && parts[0] in roots.keys) { "Backup contains an unsafe file path." }
                            val name = parts[1]
                            require(name.isNotBlank() && name != "." && name != ".." &&
                                !name.contains('\\') && !name.contains(':')) { "Backup contains an unsafe filename." }
                            require(seen.add(entry.name)) { "Backup contains duplicate files." }
                            count++
                            require(count <= 500) { "Backup contains too many files." }
                            val stagedFile = File(staging, "${UUID.randomUUID()}.stage")
                            FileOutputStream(stagedFile).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    totalBytes += n
                                    require(totalBytes <= 4L * 1024 * 1024 * 1024) { "Backup is larger than the supported 4 GB restore limit." }
                                    output.write(buffer, 0, n)
                                }
                            }
                            val encryptedStage = File(staging, "${UUID.randomUUID()}.enc")
                            FileInputStream(stagedFile).use { clear ->
                                check(encryption.encrypt(clear, encryptedStage)) { "Could not protect a restored file." }
                            }
                            stagedFile.delete()
                            staged[entry.name] = encryptedStage
                        }
                    }
                    input.closeEntry()
                    entry = input.nextEntry
                }
                require(foundManifest) { "Backup is empty or missing its manifest." }
            }
            // Save each restore into its own dated in-app folder; existing vault items remain untouched.
            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            require(restoresDirectory.exists() || restoresDirectory.mkdirs()) { "Could not create Restore folder." }
            var session = File(restoresDirectory, stamp)
            if (session.exists()) session = File(restoresDirectory, stamp + "_" + UUID.randomUUID().toString().take(8))
            require(session.mkdirs()) { "Could not create dated restore folder." }

            // Commit only after every archive entry has been validated and encrypted.
            staged.forEach { (archivePath, encryptedFile) ->
                val category = archivePath.substringBefore('/')
                val originalName = archivePath.substringAfter('/')
                val directory = File(session, category)
                require(directory.exists() || directory.mkdirs()) { "Could not prepare $category restore folder." }
                val destination = File(directory, originalName.take(100))
                check(encryptedFile.renameTo(destination)) { "Could not save restored item." }
                committed += destination
            }
            Result.success(count)
        } catch (e: Exception) {
            committed.forEach { it.delete() }
            Result.failure(e)
        } finally {
            work.deleteRecursively()
        }
    }
}
