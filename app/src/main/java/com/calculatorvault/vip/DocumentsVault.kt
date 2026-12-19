package com.calculatorvault.vip

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal data class VaultDocument(val file: File)

internal fun isSupportedDocumentMimeType(mimeType: String?): Boolean =
    !mimeType.isNullOrBlank() && (mimeType.startsWith("application/") ||
        mimeType.startsWith("text/") || mimeType.startsWith("image/") ||
        mimeType.startsWith("audio/") || mimeType.startsWith("video/"))

internal class DocumentsVaultRepository(private val context: Context) {
    private val vaultDirectory = File(context.filesDir, "documents-vault")
    private val encryption = VaultEncryption(context)

    suspend fun listDocuments(): List<VaultDocument> = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists()) return@withContext emptyList()
        if (!encryption.migrateDirectory(vaultDirectory, migratePlaintext = false)) return@withContext emptyList()
        vaultDirectory.listFiles()
            ?.filter {
                it.isFile && it.length() > 0L && !it.name.endsWith(".copying") &&
                    !it.name.endsWith(".replace-backup") && !it.name.endsWith(".encrypting") &&
                    !it.name.endsWith(".decrypting")
            }
            ?.sortedByDescending { it.lastModified() }
            ?.map(::VaultDocument) ?: emptyList()
    }

    suspend fun importDocuments(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists() && !vaultDirectory.mkdirs()) return@withContext 0
        var imported = 0
        uris.forEach { uri ->
            val mime = context.contentResolver.getType(uri)
            if (!isSupportedDocumentMimeType(mime)) return@forEach
            val originalName = queryDocumentName(context, uri)
            val safeName = originalName.substringAfterLast('/').substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._ -]"), "_").take(100).ifBlank { "document" }
            val extension = safeName.substringAfterLast('.', "")
                .lowercase().takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "file"
            val destination = File(vaultDirectory, "${UUID.randomUUID()}_${safeName.removeSuffix(".$extension")}.$extension")
            try {
                val input = context.contentResolver.openInputStream(uri) ?: return@forEach
                input.use { source ->
                    if (encryption.copyUnencrypted(source, destination)) imported++ else destination.delete()
                }
            } catch (_: Exception) {
                destination.delete()
            }
        }
        imported
    }

    suspend fun decryptDocument(document: VaultDocument): File? = withContext(Dispatchers.IO) {
        if (document.file.parentFile != vaultDirectory || !document.file.isFile) null
        else encryption.decryptToCache(document.file)
    }

    fun saveEditedDocument(document: VaultDocument, editedFile: File): Boolean {
        if (document.file.parentFile != vaultDirectory || !document.file.isFile || !editedFile.isFile) return false
        if (runCatching { document.file.canonicalFile == editedFile.canonicalFile }.getOrDefault(false)) return true
        val temp = File(vaultDirectory, document.file.name + ".edit-copying")
        return try {
            editedFile.copyTo(temp, overwrite = true)
            replaceFileSafely(temp, document.file)
        } catch (_: Exception) {
            temp.delete()
            false
        }
    }

    suspend fun deleteDocument(document: VaultDocument): Boolean = withContext(Dispatchers.IO) {
        document.file.parentFile == vaultDirectory && document.file.isFile && VaultRecycleBin(context).moveToTrash(if (document.file.extension.lowercase() in setOf("mp3", "wav", "m4a", "aac", "ogg", "flac", "opus", "wma")) "audios" else "documents", document.file)
    }
}

internal fun documentMimeType(fileName: String): String {
    return when (fileName.substringAfterLast(".", "").lowercase()) {
        "pdf" -> "application/pdf"
        "doc" -> "application/msword"
        "docx", "dotx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "docm" -> "application/vnd.ms-word.document.macroEnabled.12"
        "xls" -> "application/vnd.ms-excel"
        "xlsx", "xlsm" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "ppt" -> "application/vnd.ms-powerpoint"
        "pptx", "ppsx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
        "rtf" -> "application/rtf"
        "odt" -> "application/vnd.oasis.opendocument.text"
        "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
        "odp" -> "application/vnd.oasis.opendocument.presentation"
        "txt", "log" -> "text/plain"
        "md", "markdown" -> "text/markdown"
        "csv" -> "text/csv"
        "tsv" -> "text/tab-separated-values"
        "html", "htm" -> "text/html"
        "xml" -> "application/xml"
        "json" -> "application/json"
        "epub" -> "application/epub+zip"
        "mobi", "azw", "azw3" -> "application/x-mobipocket-ebook"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "tar" -> "application/x-tar"
        "gz" -> "application/gzip"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "svg" -> "image/svg+xml"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg" -> "audio/ogg"
        "flac" -> "audio/flac"
        "opus" -> "audio/opus"
        "wma" -> "audio/x-ms-wma"
        "mp4" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "webm" -> "video/webm"
        else -> "application/octet-stream"
    }
}

private fun queryDocumentName(context: Context, uri: Uri): String {
    return try {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
            }.orEmpty()
    } catch (_: Exception) { "" }
}

@Composable
internal fun DocumentsVaultContent(onPickerStateChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val repository = remember(context) { DocumentsVaultRepository(context) }
    val scope = rememberCoroutineScope()
    var documents by remember { mutableStateOf(emptyList<VaultDocument>()) }
    var busy by remember { mutableStateOf(false) }
    var openingName by remember { mutableStateOf<String?>(null) }
    var viewerFile by remember { mutableStateOf<File?>(null) }
    var viewerDocument by remember { mutableStateOf<VaultDocument?>(null) }
    var message by remember { mutableStateOf("Imported copies are kept in this app's private storage.") }

    fun refresh() { scope.launch { documents = repository.listDocuments() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        onPickerStateChanged(false)
        if (uris.isNotEmpty()) scope.launch {
            busy = true
            val count = repository.importDocuments(uris)
            documents = repository.listDocuments()
            message = if (count > 0) "$count file(s) imported into your vault."
                else "No supported files were imported. Try selecting another document."
            busy = false
        }
    }

    LaunchedEffect(repository) { refresh() }

    openingName?.let { name ->
        Dialog(onDismissRequest = { /* Keep the secure open operation running. */ }) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF0D0D12)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = Color(0xFFFFD700))
                Spacer(Modifier.height(14.dp))
                Text("Preparing file", color = Color.White, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(name, color = Color(0xFF9A9AA8), fontSize = 11.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                Text("The viewer will open as soon as the secure copy is ready.",
                    color = Color(0xFF00E5FF), fontSize = 10.sp)
            }
        }
    }

    viewerFile?.let { file ->
        val activeDocument = viewerDocument
        VaultDocumentViewer(
            file = file,
            onClose = { viewerFile = null; viewerDocument = null },
            onSave = { edited -> activeDocument != null && repository.saveEditedDocument(activeDocument, edited) },
            onMessage = { message = it }
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Text("PRIVATE DOCUMENT LIBRARY", color = Color(0xFFFFD700), fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(7.dp))
        Text("Your important files, organized.", color = Color.White, fontSize = 21.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Built-in viewer: PDF, Word (DOCX), TXT, CSV, JSON, XML, HTML and Markdown. Other formats remain safely stored in the vault.",
            color = Color(0xFF9A9AA8), fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { onPickerStateChanged(true); picker.launch(arrayOf("*/*")) },
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700), contentColor = Color.Black),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (busy) "IMPORTING..." else "IMPORT DOCUMENTS", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(message, color = Color(0xFF00E5FF), fontSize = 11.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("YOUR DOCUMENTS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("${documents.size} ITEMS", color = Color(0xFF9A9AA8), fontSize = 10.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (documents.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Color(0xFF0D0D12))
                    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(22.dp)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.Description, null, tint = Color(0xFFFFD700), modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(10.dp))
                Text("Your documents vault is empty", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Tap Import Documents to add files from your device.",
                    color = Color(0xFF9A9AA8), fontSize = 11.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else {
            documents.forEach { document ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 9.dp).clip(RoundedCornerShape(17.dp))
                        .background(Color(0xFF0D0D12)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(17.dp))
                        .clickable {
                        val displayName = document.file.name.substringAfter('_', document.file.name)
                        openingName = displayName
                        scope.launch {
                            try {
                                val readyFile = repository.decryptDocument(document)
                                if (readyFile == null) {
                                    message = "Could not prepare this document. The file may be damaged."
                                } else {
                                    viewerDocument = document
                                    viewerFile = readyFile
                                }
                            } catch (e: Exception) {
                                message = "Could not open file: ${e.message ?: "unknown error"}"
                            } finally {
                                openingName = null
                            }
                        }
                    }
                    .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Description, null, tint = Color(0xFFFFD700), modifier = Modifier.size(34.dp))
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(document.file.name.substringAfter('_', document.file.name), color = Color.White,
                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(formatDocumentSize(document.file.length()), color = Color(0xFF9A9AA8), fontSize = 9.sp)
                        Text("TAP TO OPEN", color = Color(0xFF00E5FF), fontSize = 8.sp)
                    }
                    IconButton(onClick = {
                        scope.launch {
                            if (repository.deleteDocument(document)) {
                                documents = repository.listDocuments()
                                message = "Document removed from this vault."
                            } else message = "Could not remove this document."
                        }
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, "Remove document", tint = Color(0xFFFFD700))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Documents are stored without individual file encryption in this app's private storage for faster access. Original files are not deleted; clearing app data or uninstalling removes these copies.",
            color = Color(0xFF9A9AA8), fontSize = 10.sp, lineHeight = 15.sp)
    }
}

private fun formatDocumentSize(bytes: Long): String {
    val kb = bytes / 1024.0
    return if (kb >= 1024.0) String.format("%.1f MB", kb / 1024.0) else String.format("%.1f KB", kb)
}
