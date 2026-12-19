package com.calculatorvault.vip

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.UUID

internal data class VaultPhoto(val file: File)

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
    private val previewSlots = Semaphore(2)

    suspend fun listPhotos(): List<VaultPhoto> = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists()) return@withContext emptyList()
        if (!encryption.migrateDirectory(vaultDirectory)) return@withContext emptyList()
        vaultDirectory.listFiles()
            ?.filter { it.isFile && it.length() > 0L && encryption.isEncrypted(it) }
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
                    if (encryption.encrypt(source, destination)) imported++ else destination.delete()
                }
            } catch (_: Exception) {
                destination.delete()
            }
        }
        imported
    }

    suspend fun deletePhoto(photo: VaultPhoto): Boolean = withContext(Dispatchers.IO) {
        photo.file.parentFile == vaultDirectory && encryption.isEncrypted(photo.file) && photo.file.delete()
    }

    suspend fun loadPreview(photo: VaultPhoto, fullSize: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        previewSlots.withPermit {
            val clearFile = encryption.decryptToCache(photo.file) ?: return@withPermit null
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(clearFile.absolutePath, bounds)
                val maxDimension = if (fullSize) 2560 else 640
                val options = BitmapFactory.Options().apply {
                    inSampleSize = calculatePhotoSampleSize(bounds.outWidth, bounds.outHeight, maxDimension)
                    inPreferredConfig = if (fullSize) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
                    inScaled = false
                }
                BitmapFactory.decodeFile(clearFile.absolutePath, options)
            } finally {
                clearFile.delete()
            }
        }
    }

}

@Composable
internal fun PhotoVaultContent() {
    val context = LocalContext.current
    val repository = remember(context) { PhotoVaultRepository(context) }
    val scope = rememberCoroutineScope()
    var photos by remember { mutableStateOf(emptyList<VaultPhoto>()) }
    var busy by remember { mutableStateOf(false) }
    var openedPhoto by remember { mutableStateOf<VaultPhoto?>(null) }
    val thumbnails = remember { mutableStateMapOf<String, Bitmap>() }
    var message by remember { mutableStateOf("Photos are stored in this app's private files area.") }

    fun refresh() {
        scope.launch { photos = repository.listPhotos() }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busy = true
                val count = repository.importPhotos(uris)
                photos = repository.listPhotos()
                message = if (count > 0) "$count photo(s) imported into this vault."
                    else "No supported photos were imported. Please try image files."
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
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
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
                        onOpen = { openedPhoto = photo },
                        onThumbnailLoaded = { bitmap ->
                            if (bitmap != null) thumbnails[photo.file.absolutePath] = bitmap
                        },
                        onDelete = {
                            scope.launch {
                                if (repository.deletePhoto(photo)) {
                                    photos = repository.listPhotos()
                                    thumbnails.remove(photo.file.absolutePath)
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
        Text("Photos are encrypted with AES-256-GCM. The key is protected by Android Keystore. Uninstalling the app can delete these copies.",
            color = Color(0xFF9A9AA8), fontSize = 10.sp, lineHeight = 15.sp)
    }
    openedPhoto?.let { photo ->
        val preview = thumbnails[photo.file.absolutePath]
        val fullBitmap by produceState<Bitmap?>(initialValue = null, key1 = photo.file.absolutePath) {
            value = try { repository.loadPreview(photo, fullSize = true) } catch (_: Exception) { null }
        }
        Dialog(onDismissRequest = { openedPhoto = null }) {
            Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                val visibleBitmap = fullBitmap ?: preview
                if (visibleBitmap != null) {
                    Image(visibleBitmap.asImageBitmap(), contentDescription = "Opened private photo",
                        modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
                if (fullBitmap == null) {
                    CircularProgressIndicator(color = Color(0xFFFFD700), modifier = Modifier.align(Alignment.Center))
                }
                TextButton(onClick = { openedPhoto = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)) {
                    Text("CLOSE", color = Color(0xFFFFD700), fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun PhotoVaultTile(photo: VaultPhoto, repository: PhotoVaultRepository, onOpen: () -> Unit, onThumbnailLoaded: (Bitmap?) -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = photo.file.absolutePath) {
        value = try { repository.loadPreview(photo) } catch (_: Exception) { null }
        onThumbnailLoaded(value)
    }
    Column(
        modifier.clip(RoundedCornerShape(17.dp)).background(Color(0xFF0D0D12))
            .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(17.dp))
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(Color(0xFF171720)).clickable(onClick = onOpen),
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
