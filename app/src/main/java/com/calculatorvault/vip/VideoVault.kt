package com.calculatorvault.vip

import android.content.Context
import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.app.Activity
import android.provider.DocumentsContract
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal data class VaultVideo(val file: File)

internal fun isSupportedVideoMimeType(mimeType: String?): Boolean =
    mimeType?.startsWith("video/", ignoreCase = true) == true

internal class VideoVaultRepository(private val context: Context) {
    private val vaultDirectory = File(context.filesDir, "video-vault")
    private val encryption = VaultEncryption(context)

    suspend fun listVideos(): List<VaultVideo> = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists()) return@withContext emptyList()
        if (!encryption.migrateDirectory(vaultDirectory, migratePlaintext = false)) return@withContext emptyList()
        vaultDirectory.listFiles()
            ?.filter {
                it.isFile && it.length() > 0L && !it.name.endsWith(".copying") &&
                    !it.name.endsWith(".replace-backup") && !it.name.endsWith(".encrypting") &&
                    !it.name.endsWith(".decrypting")
            }
            ?.sortedByDescending { it.lastModified() }
            ?.map(::VaultVideo)
            ?: emptyList()
    }

    suspend fun importVideos(uris: List<Uri>): Int = withContext(Dispatchers.IO) {
        if (!vaultDirectory.exists() && !vaultDirectory.mkdirs()) return@withContext 0
        var imported = 0
        uris.forEach { uri ->
            val mime = context.contentResolver.getType(uri)
            if (!isSupportedVideoMimeType(mime)) return@forEach
            val extension = android.webkit.MimeTypeMap.getSingleton()
                .getExtensionFromMimeType(mime)?.lowercase()
                ?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "video"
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

    suspend fun exportVideo(video: VaultVideo, destination: Uri): Boolean = withContext(Dispatchers.IO) {
        if (video.file.parentFile != vaultDirectory || !video.file.isFile) return@withContext false
        val output = try { context.contentResolver.openOutputStream(destination, "w") } catch (_: Exception) { null }
            ?: return@withContext false
        val success = try {
            output.use { stream -> encryption.decryptToOutputStream(video.file, stream) }
        } catch (_: Exception) {
            false
        }
        if (!success) {
            // The SAF destination was created for this export. Remove any incomplete
            // plaintext output so a failed authentication/write never looks successful.
            val resolver = context.contentResolver
            val deleted = runCatching { resolver.delete(destination, null, null) > 0 }.getOrDefault(false)
            if (!deleted) {
                runCatching { DocumentsContract.deleteDocument(resolver, destination) }
            }
        }
        success
    }
    suspend fun deleteVideo(video: VaultVideo): Boolean = withContext(Dispatchers.IO) {
        video.file.parentFile == vaultDirectory && video.file.isFile && VaultRecycleBin(context).moveToTrash("videos", video.file)
    }

    fun isChunked(video: VaultVideo): Boolean =
        video.file.parentFile == vaultDirectory && encryption.isChunked(video.file)

    suspend fun migrateLegacyForPlayback(video: VaultVideo): Boolean = withContext(Dispatchers.IO) {
        // New vault files are plain. Legacy encrypted files are handled by the
        // backward-compatible decrypt-to-cache path instead of re-encryption.
        false
    }

    suspend fun decryptLegacyForPlayback(video: VaultVideo): File? = withContext(Dispatchers.IO) {
        if (video.file.parentFile != vaultDirectory || !video.file.isFile) null
        else encryption.decryptToCache(video.file)
    }
}

@Composable
internal fun VideoVaultContent(onPickerStateChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val repository = remember(context) { VideoVaultRepository(context) }
    val scope = rememberCoroutineScope()
    var videos by remember { mutableStateOf(emptyList<VaultVideo>()) }
    var selected by remember { mutableStateOf<VaultVideo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Videos are copied into private app storage. You can separately approve hiding the originals from Gallery.") }
    var pendingHideUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var confirmHideOriginals by remember { mutableStateOf(false) }
    var activePlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var playbackReady by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var playerError by remember { mutableStateOf(false) }
    var exportTarget by remember { mutableStateOf<VaultVideo?>(null) }
    var exporting by remember { mutableStateOf(false) }
    var showPlayerControls by remember { mutableStateOf(true) }
    var aspectMode by remember { mutableStateOf("FIT") }
    var forcedOrientation by remember { mutableStateOf(false) }
    var playbackPosition by remember { mutableLongStateOf(0L) }
    var playbackDuration by remember { mutableLongStateOf(0L) }

    fun refresh() {
        scope.launch {
            videos = repository.listVideos()
            if (selected != null && videos.none { it.file == selected?.file }) selected = null
        }
    }

    fun playAdjacent(direction: Int) {
        val currentIndex = videos.indexOfFirst { it.file == selected?.file }
        val next = videos.getOrNull(currentIndex + direction)
        if (next != null) {
            activePlayer?.release()
            activePlayer = null
            playbackReady = false
            playerError = false
            selected = next
        }
    }

    val exportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("video/*")
    ) { uri ->
        val target = exportTarget
        exportTarget = null
        if (uri != null && target != null) {
            scope.launch {
                exporting = true
                val success = repository.exportVideo(target, uri)
                message = if (success) "Video saved to the location you selected."
                    else "Video export failed. The destination may be unavailable or the source file may be damaged."
                exporting = false
            }
        }
    }
    val hideOriginalsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        message = if (result.resultCode == Activity.RESULT_OK) {
            "Original gallery items were removed with Android approval. Your private vault copies remain."
        } else {
            "Hide was cancelled. Original videos remain in Gallery; vault copies are still available."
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
                val count = repository.importVideos(uris)
                videos = repository.listVideos()
                message = if (count > 0) "$count video(s) imported into this vault."
                    else "No supported videos were imported. Please try video files."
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
    LaunchedEffect(activePlayer) {
        while (activePlayer != null) {
            val player = activePlayer
            if (player != null) {
                playbackPosition = player.currentPosition.coerceAtLeast(0L)
                playbackDuration = player.duration.takeIf { it > 0L } ?: 0L
            }
            delay(350)
        }
    }
    LaunchedEffect(selected?.file?.absolutePath) {
        findVaultActivity(context)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        forcedOrientation = false
        activePlayer?.release()
        activePlayer = null
        playbackReady = false
        buffering = selected != null
        playerError = false
        val target = selected
        if (target != null) {
            try {
                val player = ExoPlayer.Builder(context).build()
                val mediaItem: MediaItem
                val mediaSource: androidx.media3.exoplayer.source.MediaSource
                if (!repository.isChunked(target)) {
                    repository.migrateLegacyForPlayback(target)
                }
                if (repository.isChunked(target)) {
                    mediaItem = MediaItem.fromUri(Uri.parse("vault://${target.file.name}"))
                    val factory = ProgressiveMediaSource.Factory(
                        VaultChunkedDataSource.Factory(target.file, VaultEncryption(context))
                    )
                    mediaSource = factory.createMediaSource(mediaItem)
                } else {
                    val clearFile = repository.decryptLegacyForPlayback(target)
                        ?: throw IllegalStateException("Legacy video could not be decrypted")
                    mediaItem = MediaItem.fromUri(Uri.fromFile(clearFile))
                    mediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
                        .createMediaSource(mediaItem)
                }
                player.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        buffering = playbackState == Player.STATE_BUFFERING
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        playerError = true
                        buffering = false
                        message = "Playback error: ${error.message ?: "unsupported or damaged video"}"
                    }
                })
                activePlayer = player
                playbackPosition = 0L
                playbackDuration = 0L
                player.setMediaSource(mediaSource)
                player.playWhenReady = true
                player.prepare()
                playbackReady = true
            } catch (error: Exception) {
                activePlayer?.release()
                activePlayer = null
                playerError = true
                buffering = false
                message = "Video could not start: ${error.message ?: "unsupported or damaged file"}"
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            activePlayer?.release()
            activePlayer = null
        }
    }

    if (confirmHideOriginals) {
        AlertDialog(
            onDismissRequest = { confirmHideOriginals = false; pendingHideUris = emptyList() },
            title = { Text("Hide originals from Gallery?") },
            text = { Text("The app has copied every selected video into its private vault. If you continue, Android will show a system approval screen to remove the original gallery items. The vault copies will remain. If you cancel, originals stay in Gallery.") },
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
                TextButton(onClick = { confirmHideOriginals = false; pendingHideUris = emptyList(); message = "Original videos were kept in Gallery." }) { Text("KEEP ORIGINALS") }
            }
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Text("PRIVATE VIDEO LIBRARY", color = Color(0xFFFFD700), fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        Spacer(Modifier.height(7.dp))
        Text("Your videos, in one private place.", color = Color.White, fontSize = 21.sp,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Select videos using Android's photo picker. Imports are copied into private app storage; your original files are kept unchanged.",
            color = Color(0xFF9A9AA8), fontSize = 12.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { onPickerStateChanged(true); picker.launch(arrayOf("video/*")) },
            enabled = !busy && !exporting,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD700), contentColor = Color.Black),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Icon(Icons.Rounded.VideoLibrary, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (busy) "IMPORTING..." else if (exporting) "SAVING..." else "IMPORT VIDEOS", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(10.dp))
        Text(message, color = Color(0xFF00E5FF), fontSize = 11.sp, lineHeight = 16.sp)
        Spacer(Modifier.height(15.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("YOUR VIDEOS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Text("${videos.size} ITEMS", color = Color(0xFF9A9AA8), fontSize = 10.sp)
        }
        Spacer(Modifier.height(10.dp))
        if (videos.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                    .background(Color(0xFF0D0D12))
                    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(22.dp)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Rounded.VideoLibrary, contentDescription = null,
                    tint = Color(0xFFFFD700), modifier = Modifier.size(42.dp))
                Spacer(Modifier.height(10.dp))
                Text("Your video vault is empty", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text("Tap Import Videos to add clips from your device.",
                    color = Color(0xFF9A9AA8), fontSize = 11.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else {
            videos.forEach { video ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 9.dp)
                        .clip(RoundedCornerShape(17.dp)).background(Color(0xFF0D0D12))
                        .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(17.dp))
                        .clickable { selected = video }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(13.dp))
                        .background(Color(0xFF29220B)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play video",
                            tint = Color(0xFFFFD700), modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        Text(video.file.name, color = Color.White, fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(formatVideoSize(video.file.length()), color = Color(0xFF9A9AA8), fontSize = 9.sp)
                    }
                    TextButton(
                        onClick = {
                            exportTarget = video
                            exportPicker.launch("vault_video_" + System.currentTimeMillis() + "." + video.file.extension.ifBlank { "mp4" })
                        },
                        enabled = !exporting
                    ) { Text("SAVE", color = if (exporting) Color.Gray else Color(0xFF00E5FF), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                    IconButton(onClick = {
                        scope.launch {
                            if (selected?.file == video.file) {
                                activePlayer?.release()
                                activePlayer = null
                                playbackReady = false
                                selected = null
                            }
                            if (repository.deleteVideo(video)) {
                                videos = repository.listVideos()
                                message = "Video removed from this vault."
                            } else message = "Could not remove this video."
                        }
                    }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove video",
                            tint = Color(0xFFFFD700))
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Private vault copies are stored unencrypted for faster access. Original gallery files are kept unchanged and may still appear in Gallery.",
            color = Color(0xFF9A9AA8), fontSize = 10.sp, lineHeight = 15.sp)
    }

    selected?.let { video ->
        val currentIndex = videos.indexOfFirst { it.file == video.file }
        Dialog(
            onDismissRequest = {
                activePlayer?.release()
                activePlayer = null
                playbackReady = false
                selected = null
                findVaultActivity(context)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                forcedOrientation = false
            },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            val dialogRootView = androidx.compose.ui.platform.LocalView.current.rootView
            DisposableEffect(dialogRootView) {
                val decor = dialogRootView
                val oldFlags = decor.systemUiVisibility
                decor.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
                onDispose { decor.systemUiVisibility = oldFlags }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                if (activePlayer != null) {
                    AndroidView(
                        factory = { viewContext -> PlayerView(viewContext).apply {
                            useController = false
                            player = activePlayer
                            keepScreenOn = true
                            resizeMode = when (aspectMode) {
                                "FILL" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                "ZOOM" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        } },
                        update = { view ->
                            view.player = activePlayer
                            view.resizeMode = when (aspectMode) {
                                "FILL", "STRETCH" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                "ZOOM" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                            val frame = view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
                            if (frame != null) {
                                frame.setAspectRatio(when (aspectMode) {
                                    "16:9" -> 16f / 9f
                                    "4:3" -> 4f / 3f
                                    else -> 0f
                                })
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if ((activePlayer == null || buffering) && !playerError) {
                    CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color(0xFFFFD700))
                }
                Box(
                    Modifier.fillMaxSize().clickable { showPlayerControls = !showPlayerControls }
                )
                if (showPlayerControls) {
                    Column(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth()
                            .background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = {
                                activePlayer?.release()
                                activePlayer = null
                                playbackReady = false
                                selected = null
                                (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                forcedOrientation = false
                            }) { Text("CLOSE", color = Color(0xFFFFD700), fontWeight = FontWeight.Bold) }
                            TextButton(onClick = {
                                val activity = findVaultActivity(context)
                                if (activity != null) {
                                    forcedOrientation = !forcedOrientation
                                    activity.requestedOrientation = if (forcedOrientation)
                                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                }
                            }) { Text(if (forcedOrientation) "PORTRAIT" else "ROTATE", color = Color(0xFF00E5FF), fontSize = 10.sp) }
                        }
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Color(0x99000000)).padding(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically) {
                            listOf("FIT", "FILL", "ZOOM", "ORIGINAL", "16:9", "4:3").forEach { mode ->
                                TextButton(onClick = { aspectMode = mode }) {
                                    Text(mode, color = if (aspectMode == mode) Color(0xFFFFD700) else Color.White,
                                        fontSize = 9.sp, fontWeight = if (aspectMode == mode) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(formatPlayerTime(playbackPosition), color = Color.White, fontSize = 10.sp)
                            Slider(
                                value = if (playbackDuration > 0L) playbackPosition.toFloat().coerceIn(0f, playbackDuration.toFloat()) else 0f,
                                onValueChange = { playbackPosition = it.toLong() },
                                onValueChangeFinished = { activePlayer?.seekTo(playbackPosition) },
                                valueRange = 0f..(playbackDuration.coerceAtLeast(1L).toFloat()),
                                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                colors = SliderDefaults.colors(thumbColor = Color(0xFFFFD700),
                                    activeTrackColor = Color(0xFFFFD700), inactiveTrackColor = Color(0x66FFFFFF))
                            )
                            Text(formatPlayerTime(playbackDuration), color = Color.White, fontSize = 10.sp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                            TextButton(onClick = {
                                activePlayer?.let { player ->
                                    if (player.isPlaying) player.pause() else player.play()
                                }
                            }) {
                                Text(if (activePlayer?.isPlaying == true) "PAUSE" else "PLAY",
                                    color = Color(0xFFFFD700), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                if (playerError) {
                    Text("This video cannot be played on this device.",
                        color = Color.White, modifier = Modifier.align(Alignment.Center))
                }

            }
        }
    }
}

private fun formatPlayerTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1000L
    return String.format("%d:%02d", totalSeconds / 60L, totalSeconds % 60L)
}

private fun formatVideoSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) String.format("%.2f GB", mb / 1024.0)
    else String.format("%.1f MB", mb)
}

private fun findVaultActivity(context: Context): Activity? {
    var current = context
    while (current is android.content.ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
