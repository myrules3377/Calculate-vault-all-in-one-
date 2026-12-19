package com.calculatorvault.vip

import android.content.Context
import android.net.Uri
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal data class VaultDocument(val file: File)

internal fun isSupportedDocumentMimeType(mimeType: String?): Boolean =
    !mimeType.isNullOrBlank() && mimeType != "application/octet-stream" &&
        (mimeType.startsWith("application/") || mimeType.startsWith("text/") || mimeType.startsWith("image/"))

internal class DocumentsVaultRepository(private val context: Context) {
    private val vaultDirectory = File(context.filesDir, "documents-vault")
    private val encryption = VaultEncryption(context)

    suspend fun listDocuments(): List<VaultDocument> = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists()) return@withContext emptyList()
        if (!encryption.migrateDirectory(vaultDirectory)) return@withContext emptyList()
        vaultDirectory.listFiles()
            ?.filter { it.isFile && it.length() > 0L && encryption.isEncrypted(it) }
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
                    if (encryption.encrypt(source, destination)) imported++ else destination.delete()
                }
            } catch (_: Exception) {
                destination.delete()
            }
        }
        imported
    }

    suspend fun deleteDocument(document: VaultDocument): Boolean = withContext(Dispatchers.IO) {
        document.file.parentFile == vaultDirectory && encryption.isEncrypted(document.file) && document.file.delete()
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
internal fun DocumentsVaultContent() {
    val context = LocalContext.current
    val repository = remember(context) { DocumentsVaultRepository(context) }
    val scope = rememberCoroutineScope()
    var documents by remember { mutableStateOf(emptyList<VaultDocument>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Imported copies are kept in this app's private storage.") }

    fun refresh() { scope.launch { documents = repository.listDocuments() } }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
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

    Column(Modifier.fillMaxWidth()) {
        Text("PRIVATE DOCUMENT LIBRARY", color = Color(0xFFFFD700), fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(7.dp))
        Text("Your important files, organized.", color = Color.White, fontSize = 21.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Choose files using Android's system document picker. No broad storage permission is requested.",
            color = Color(0xFF9A9AA8), fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { picker.launch(arrayOf("*/*")) },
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
        Text("Documents are encrypted with AES-256-GCM. The key is protected by Android Keystore. Original files are not deleted; clearing app data or uninstalling removes these encrypted copies.",
            color = Color(0xFF9A9AA8), fontSize = 10.sp, lineHeight = 15.sp)
    }
}

private fun formatDocumentSize(bytes: Long): String {
    val kb = bytes / 1024.0
    return if (kb >= 1024.0) String.format("%.1f MB", kb / 1024.0) else String.format("%.1f KB", kb)
}
