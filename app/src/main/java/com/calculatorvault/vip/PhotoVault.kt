package com.calculatorvault.vip

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import android.net.Uri
import android.app.Activity
import android.content.IntentSender
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.LruCache
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Photo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.io.File
import java.util.UUID

internal data class VaultPhoto(val file: File)

internal fun buildHideOriginalsRequest(context: Context, sourceUris: List<Uri>): Pair<IntentSender?, Int> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || sourceUris.isEmpty()) return null to sourceUris.size
    val mediaUris = sourceUris.mapNotNull { uri ->
        runCatching {
            if (uri.authority == MediaStore.AUTHORITY) uri
            else DocumentsContract.getMediaUri(context, uri)
        }.getOrNull()
    }.distinct()
    if (mediaUris.isEmpty() || mediaUris.size != sourceUris.distinct().size) return null to (sourceUris.size - mediaUris.size)
    return runCatching {
        MediaStore.createDeleteRequest(context.contentResolver, mediaUris).intentSender to 0
    }.getOrElse { null to sourceUris.size }
}


internal fun isSupportedPhotoMimeType(mimeType: String?): Boolean =
    mimeType?.startsWith("image/", ignoreCase = true) == true

/** Selects a power-of-two sample to keep decoded previews within a safe dimension. */
internal fun calculatePhotoSampleSize(width: Int, height: Int, maxDimension: Int): Int {
    if (width <= 0 || height <= 0 || maxDimension <= 0) return 1
    var sample = 1
    while (width / sample > maxDimension || height / sample > maxDimension) {
        if (sample > Int.MAX_VALUE / 2) break
        sample *= 2
    }
    return sample
}

internal class PhotoVaultRepository(private val context: Context) {
    private val vaultDirectory = File(context.filesDir, "photo-vault")
    private val encryption = VaultEncryption(context)
    private val previewLocks = ConcurrentHashMap<String, Mutex>()
    // Keep small decoded previews in memory so reopening/scrolling does not decode
    // the same photo repeatedly.
    private val decodedPreviews = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(4 * 1024, 24 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    suspend fun listPhotos(): List<VaultPhoto> = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists()) return@withContext emptyList()
        if (!encryption.migrateDirectory(vaultDirectory, migratePlaintext = false)) return@withContext emptyList()
        vaultDirectory.listFiles()
            ?.filter {
                it.isFile && it.length() > 0L && !it.name.endsWith(".copying") &&
                    !it.name.endsWith(".replace-backup") && !it.name.endsWith(".encrypting") &&
                    !it.name.endsWith(".decrypting")
            }
            ?.sortedByDescending { it.lastModified() }
            ?.map(::VaultPhoto)
            ?: emptyList()
    }

    suspend fun importPhotos(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists() && !vaultDirectory.mkdirs()) return@withContext 0
        var imported = 0
        uris.forEach { uri ->
            val mime = context.contentResolver.getType(uri)
            if (!isSupportedPhotoMimeType(mime)) return@forEach
            val extension = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
                ?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "img"
            val destination = File(vaultDirectory, "${UUID.randomUUID()}.$extension")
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

    suspend fun deletePhoto(photo: VaultPhoto): Boolean = withContext(Dispatchers.IO) {
        photo.file.parentFile == vaultDirectory && photo.file.isFile && VaultRecycleBin(context).moveToTrash("photos", photo.file)
    }

    suspend fun loadPreview(photo: VaultPhoto, fullSize: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        if (photo.file.parentFile != vaultDirectory || !photo.file.isFile) return@withContext null
        val maxDimension = if (fullSize) 2560 else 640
        val cacheKey = "${photo.file.absolutePath}:${photo.file.length()}:${photo.file.lastModified()}:$maxDimension"
        decodedPreviews.get(cacheKey)?.let { return@withContext it }
        val lock = previewLocks.getOrPut(photo.file.absolutePath) { Mutex() }
        lock.withLock {
            decodedPreviews.get(cacheKey)?.let { return@withLock it }
            val clearFile = encryption.decryptToCache(photo.file) ?: return@withLock null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(clearFile.absolutePath, bounds)
            val sample = calculatePhotoSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = if (fullSize) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
                inScaled = false
            }
            var bitmap = BitmapFactory.decodeFile(clearFile.absolutePath, options)
            // ImageDecoder handles modern formats (including HEIF/AVIF where supported)
            // when BitmapFactory cannot decode them on newer Android versions.
            if (bitmap == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                bitmap = runCatching {
                    val source = ImageDecoder.createSource(clearFile)
                    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                        val width = info.size.width
                        val height = info.size.height
                        val scale = maxOf(1, kotlin.math.ceil(maxOf(width, height).toDouble() / maxDimension).toInt())
                        decoder.setTargetSize((width / scale).coerceAtLeast(1), (height / scale).coerceAtLeast(1))
                        decoder.isMutableRequired = false
                    }
                }.getOrNull()
            }
            if (bitmap != null) decodedPreviews.put(cacheKey, bitmap)
            bitmap
        }
    }

}

@Composable
internal fun PhotoVaultContent(onPickerStateChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val repository = remember(context) { PhotoVaultRepository(context) }
    val scope = rememberCoroutineScope()
    var photos by remember { mutableStateOf(emptyList<VaultPhoto>()) }
    var busy by remember { mutableStateOf(false) }
    var openedPhoto by remember { mutableStateOf<VaultPhoto?>(null) }
    var openedPreview by remember { mutableStateOf<Bitmap?>(null) }
    var message by remember { mutableStateOf("Photos are copied into private app storage. You can separately approve hiding the originals from Gallery.") }
    var pendingHideUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var confirmHideOriginals by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch { photos = repository.listPhotos() }
    }

    val hideOriginalsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        message = if (result.resultCode == Activity.RESULT_OK) {
            "Original gallery items were removed with Android approval. Your private vault copies remain."
        } else {
            "Hide was cancelled. Original photos remain in Gallery; vault copies are still available."
        }
        pendingHideUris = emptyList()
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        onPickerStateChanged(false)
        if (uris.isNotEmpty()) {
            scope.launch {
                busy = true
                val count = repository.importPhotos(uris)
                photos = repository.listPhotos()
                message = if (count > 0) "$count photo(s) imported into this vault."
                    else "No supported photos were imported. Please try image files."
                if (count == uris.size) {
                    pendingHideUris = uris
                    confirmHideOriginals = true
                } else if (count > 0) {
                    message += " Originals were not hidden because some imports failed."
                }
                busy = false
            }
        }
    }

    LaunchedEffect(repository) { refresh() }

    Column(Modifier.fillMaxWidth()) {
        Text("PRIVATE PHOTO LIBRARY", color = Color(0xFFFFD700), fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(7.dp))
        Text("Bring your photos together.", color = Color.White, fontSize = 21.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Choose images with Android's system photo picker. No broad media permission is requested.",
            color = Color(0xFF9A9AA8), fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { onPickerStateChanged(true); picker.launch(arrayOf("image/*")) },
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700), contentColor = Color.Black),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (busy) "IMPORTING..." else "IMPORT PHOTOS", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(message, color = Color(0xFF00E5FF), fontSize = 11.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("YOUR PHOTOS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("${photos.size} ITEMS", color = Color(0xFF9A9AA8), fontSize = 10.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (photos.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF0D0D12)).border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(22.dp))
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.Photo, contentDescription = null, tint = Color(0xFFFFD700), modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(10.dp))
                Text("Your photo vault is empty", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Tap Import Photos to add images from your device.",
                    color = Color(0xFF9A9AA8), fontSize = 11.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxWidth().height(520.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(photos, key = { it.file.absolutePath }) { photo ->
                    PhotoVaultTile(
                        photo, repository,
                        onOpen = { bitmap ->
                            openedPhoto = photo
                            openedPreview = bitmap
                        },
                        onDelete = {
                            scope.launch {
                                if (repository.deletePhoto(photo)) {
                                    photos = repository.listPhotos()
                                    message = "Photo removed from this vault."
                                } else message = "Could not remove this photo."
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Photos are stored unencrypted in this app's private storage. Anyone with access to the unlocked app or a compromised/rooted device may access them. Uninstalling the app can delete these copies.",
            color = Color(0xFF9A9AA8), fontSize = 10.sp, lineHeight = 15.sp)
    }
    if (confirmHideOriginals) {
        AlertDialog(
            onDismissRequest = { confirmHideOriginals = false; pendingHideUris = emptyList() },
            title = { Text("Hide originals from Gallery?") },
            text = { Text("The app has copied every selected photo into its private vault. If you continue, Android will show a system approval screen to remove the original gallery items. The vault copies will remain. If you cancel, originals stay in Gallery.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmHideOriginals = false
                    val request = buildHideOriginalsRequest(context, pendingHideUris)
                    val sender = request.first
                    if (sender == null) {
                        message = "Android could not provide a Gallery-hide approval for these selected files. Originals were kept unchanged."
                        pendingHideUris = emptyList()
                    } else {
                        hideOriginalsLauncher.launch(IntentSenderRequest.Builder(sender).build())
                    }
                }) { Text("CONTINUE TO ANDROID APPROVAL", color = Color(0xFFFFD700)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmHideOriginals = false; pendingHideUris = emptyList(); message = "Original photos were kept in Gallery." }) { Text("KEEP ORIGINALS") }
            }
        )
    }

    openedPhoto?.let { photo ->
        // Show the already-decoded grid thumbnail immediately. Load a sharper image
        // in the background and replace it only when decoding has actually succeeded.
        var visibleBitmap by remember(photo.file.absolutePath) { mutableStateOf(openedPreview) }
        var loadingInitial by remember(photo.file.absolutePath) { mutableStateOf(visibleBitmap == null) }
        var imageFailed by remember(photo.file.absolutePath) { mutableStateOf(false) }

        LaunchedEffect(photo.file.absolutePath) {
            if (visibleBitmap == null) {
                val quickPreview = runCatching { repository.loadPreview(photo, fullSize = false) }.getOrNull()
                if (quickPreview != null) visibleBitmap = quickPreview
            }
            loadingInitial = false

            // Full-resolution enhancement is non-blocking: it must never hide the
            // preview or keep a spinner over a photo that is already visible.
            val highResolution = runCatching {
                repository.loadPreview(photo, fullSize = true)
            }.getOrNull()
            if (highResolution != null) {
                visibleBitmap = highResolution
            } else if (visibleBitmap == null) {
                imageFailed = true
            }
        }

        Dialog(onDismissRequest = { openedPhoto = null; openedPreview = null }) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                val bitmap = visibleBitmap
                if (bitmap != null) {
                    Image(bitmap.asImageBitmap(), contentDescription = "Opened private photo",
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else if (loadingInitial) {
                    CircularProgressIndicator(color = Color(0xFFFFD700), modifier = Modifier.align(Alignment.Center))
                } else if (imageFailed) {
                    Text("Photo could not be decoded. The file may be damaged or use an unsupported format.",
                        color = Color.White, modifier = Modifier.align(Alignment.Center).padding(24.dp))
                }
                TextButton(onClick = { openedPhoto = null; openedPreview = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                    Text("CLOSE", color = Color(0xFFFFD700), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PhotoVaultTile(photo: VaultPhoto, repository: PhotoVaultRepository, onOpen: (Bitmap?) -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = photo.file.absolutePath) {
        value = try { repository.loadPreview(photo) } catch (_: Exception) { null }
    }
    Column(
        modifier.clip(RoundedCornerShape(17.dp)).background(Color(0xFF0D0D12))
            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(17.dp))
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(0xFF171720)).clickable { onOpen(bitmap) },
            contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(bitmap!!.asImageBitmap(), contentDescription = "Private photo",
                    modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.Photo, contentDescription = null, tint = Color(0xFFFFD700),
                    modifier = Modifier.size(36.dp))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 9.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(photo.file.name.take(12), color = Color.White, fontSize = 9.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove photo",
                    tint = Color(0xFFFFD700), modifier = Modifier.size(17.dp))
            }
        }
    }
}
