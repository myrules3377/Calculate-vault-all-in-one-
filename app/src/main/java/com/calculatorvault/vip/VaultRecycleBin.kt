package com.calculatorvault.vip

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal data class RecycleEntry(
    val folder: String,
    val category: String,
    val file: File,
    val deletedAt: Long,
    val originalName: String
)

internal data class RecycleFolder(
    val name: String,
    val entries: List<RecycleEntry>
)

internal class VaultRecycleBin(private val context: Context) {
    private val root = File(context.filesDir, "recycle-bin")
    private val destinations = mapOf(
        "photos" to File(context.filesDir, "photo-vault"),
        "videos" to File(context.filesDir, "video-vault"),
        "documents" to File(context.filesDir, "documents-vault"),
        "audios" to File(context.filesDir, "documents-vault")
    )

    suspend fun moveToTrash(category: String, source: File): Boolean = withContext(Dispatchers.IO) {
        val destinationRoot = destinations[category] ?: return@withContext false
        if (source.parentFile != destinationRoot || !source.isFile) return@withContext false
        if (!root.exists() && !root.mkdirs()) return@withContext false
        val folderName = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val categoryFolder = File(File(root, folderName), category)
        if (!categoryFolder.exists() && !categoryFolder.mkdirs()) return@withContext false
        val stamp = System.currentTimeMillis()
        val target = File(categoryFolder, "${stamp}__${UUID.randomUUID()}__${source.name}")
        source.renameTo(target)
    }

    suspend fun listFolders(): List<RecycleFolder> = withContext(Dispatchers.IO) {
        root.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.name }?.map { folder ->
            RecycleFolder(folder.name, collectEntries(folder))
        } ?: emptyList()
    }

    private fun collectEntries(folder: File): List<RecycleEntry> =
        folder.listFiles()?.filter { it.isDirectory }?.flatMap { categoryDir ->
            val category = categoryDir.name
            categoryDir.listFiles()?.filter { it.isFile }?.mapNotNull { file ->
                val first = file.name.substringBefore("__")
                val deletedAt = first.toLongOrNull() ?: file.lastModified()
                val afterId = file.name.substringAfter("__", "")
                val original = afterId.substringAfter("__", afterId).ifBlank { file.name }
                if (category !in destinations) null else RecycleEntry(folder.name, category, file, deletedAt, original)
            } ?: emptyList()
        } ?: emptyList()

    suspend fun restore(entries: List<RecycleEntry>): Int = withContext(Dispatchers.IO) {
        var restored = 0
        entries.forEach { entry ->
            val destinationRoot = destinations[entry.category] ?: return@forEach
            if (!entry.file.isFile || !entry.file.canonicalPath.startsWith(root.canonicalPath + File.separator)) return@forEach
            if (!destinationRoot.exists() && !destinationRoot.mkdirs()) return@forEach
            var target = File(destinationRoot, entry.originalName)
            if (target.exists()) target = File(destinationRoot, "restored_${UUID.randomUUID()}_${entry.originalName}")
            if (entry.file.renameTo(target)) {
                restored++
                entry.file.parentFile?.let { if (it.listFiles().isNullOrEmpty()) it.delete() }
                entry.file.parentFile?.parentFile?.let { if (it.listFiles().isNullOrEmpty()) it.delete() }
            }
        }
        restored
    }

    suspend fun moveToNewFolder(entries: List<RecycleEntry>, requestedName: String): Boolean = withContext(Dispatchers.IO) {
        val safeName = requestedName.trim().replace(Regex("[^A-Za-z0-9 _-]"), "").take(40)
        if (safeName.isBlank()) return@withContext false
        val folder = File(root, safeName)
        if (folder.exists() || (!folder.exists() && !folder.mkdirs())) return@withContext false
        var moved = 0
        entries.forEach { entry ->
            val targetDir = File(folder, entry.category)
            if (!targetDir.exists() && !targetDir.mkdirs()) return@forEach
            val target = File(targetDir, entry.file.name)
            if (entry.file.renameTo(target)) moved++
        }
        moved == entries.size && moved > 0
    }

    suspend fun deletePermanently(entries: List<RecycleEntry>): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        entries.forEach { entry ->
            if (entry.file.isFile && entry.file.canonicalPath.startsWith(root.canonicalPath + File.separator) && entry.file.delete()) deleted++
        }
        deleted
    }
}

@Composable
internal fun RecycleBinContent() {
    val context = LocalContext.current
    val manager = remember(context) { VaultRecycleBin(context) }
    val scope = rememberCoroutineScope()
    var folders by remember { mutableStateOf(emptyList<RecycleFolder>()) }
    var activeFolder by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showNewFolder by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Deleted vault items will appear here, grouped by date.") }
    val gold = Color(0xFFFFD700)
    val cyan = Color(0xFF00E5FF)
    val card = Color(0xFF0D0D12)

    fun refresh() {
        scope.launch {
            folders = manager.listFolders()
            val valid = folders.flatMap { it.entries }.map { it.file.absolutePath }.toSet()
            selected = selected.intersect(valid)
            if (activeFolder != null && folders.none { it.name == activeFolder }) activeFolder = null
        }
    }
    LaunchedEffect(manager) { refresh() }

    val current = folders.firstOrNull { it.name == activeFolder }
    val visibleEntries = current?.entries.orEmpty()
    val chosen = visibleEntries.filter { it.file.absolutePath in selected }

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (activeFolder != null) {
                IconButton(onClick = { activeFolder = null; selected = emptySet() }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = gold)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(if (activeFolder == null) "RECYCLE BIN" else "FOLDER: $activeFolder",
                    color = gold, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Only copies stored inside this vault are managed here.", color = Color.LightGray, fontSize = 10.sp)
            }
            IconButton(onClick = { if (activeFolder != null && chosen.isNotEmpty()) showNewFolder = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "Move selected to folder", tint = cyan)
            }
        }
        Text(message, color = cyan, fontSize = 10.sp)
        if (activeFolder == null) {
            if (folders.isEmpty()) {
                Text("Recycle Bin is empty.", color = Color.LightGray, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
            } else folders.forEach { folder ->
                val entries = folder.entries
                val counts = entries.groupingBy { it.category }.eachCount()
                    .entries.joinToString(" • ") { "${it.key}: ${it.value}" }
                Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(15.dp))
                    .background(card).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(15.dp))
                    .clickable { activeFolder = folder.name; selected = emptySet() }.padding(13.dp)) {
                    Text(folder.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("${entries.size} files  •  $counts", color = cyan, fontSize = 10.sp)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${visibleEntries.size} FILES", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                TextButton(onClick = {
                    selected = if (selected.size == visibleEntries.size) emptySet()
                    else visibleEntries.map { it.file.absolutePath }.toSet()
                }) { Text(if (selected.size == visibleEntries.size && visibleEntries.isNotEmpty()) "CLEAR ALL" else "SELECT ALL", color = cyan) }
            }
            visibleEntries.forEach { entry ->
                val key = entry.file.absolutePath
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp))
                    .background(card).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = key in selected, onCheckedChange = { checked ->
                        selected = if (checked) selected + key else selected - key
                    }, colors = CheckboxDefaults.colors(checkedColor = gold))
                    Column(Modifier.weight(1f)) {
                        Text(entry.originalName, color = Color.White, fontSize = 10.sp, maxLines = 1)
                        Text("${entry.category} • ${java.text.DateFormat.getDateTimeInstance().format(Date(entry.deletedAt))}",
                            color = Color.LightGray, fontSize = 9.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        val count = manager.restore(chosen)
                        message = "$count item(s) restored to their vaults."
                        selected = emptySet()
                        refresh()
                    }
                }, enabled = chosen.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Restore, null); Text("RESTORE")
                }
                OutlinedButton(onClick = { confirmDelete = true }, enabled = chosen.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.DeleteForever, null); Text("DELETE")
                }
            }
            Button(onClick = { showNewFolder = true }, enabled = chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = gold, contentColor = Color.Black)) {
                Icon(Icons.Rounded.Add, null); Text("MOVE SELECTED TO NEW FOLDER")
            }
        }
    }

    if (showNewFolder) {
        AlertDialog(
            onDismissRequest = { showNewFolder = false },
            title = { Text("Create folder") },
            text = { OutlinedTextField(value = newFolderName, onValueChange = { newFolderName = it },
                label = { Text("Folder name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val ok = manager.moveToNewFolder(chosen, newFolderName)
                        message = if (ok) "Selected files moved to $newFolderName." else "Could not create or fill that folder."
                        showNewFolder = false
                        newFolderName = ""
                        selected = emptySet()
                        refresh()
                    }
                }) { Text("CREATE") }
            },
            dismissButton = { TextButton(onClick = { showNewFolder = false }) { Text("CANCEL") } }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete selected files permanently?") },
            text = { Text("This deletes only the encrypted copies inside this app. Original gallery or external-storage files are not deleted.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val count = manager.deletePermanently(chosen)
                        message = "$count app-vault item(s) permanently deleted."
                        selected = emptySet()
                        confirmDelete = false
                        refresh()
                    }
                }) { Text("DELETE PERMANENTLY", color = Color(0xFFCF6679)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("CANCEL") } }
        )
    }
}
