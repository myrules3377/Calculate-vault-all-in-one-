package com.calculatorvault.vip

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.io.File

/**
 * Authenticates and decrypts only the AES-GCM chunk requested by Media3.
 * This enables seeking and playback without creating a plaintext copy of a large video.
 */
internal class VaultChunkedDataSource(
    private val encryptedFile: File,
    private val encryption: VaultEncryption
) : DataSource {
    private var info: VaultEncryption.ChunkedInfo? = null
    private var openedUri: Uri? = null
    private var position = 0L
    private var bytesRemaining = 0L
    private var cachedIndex = -1L
    private var cachedChunk: ByteArray? = null
    private var closed = true

    override fun addTransferListener(transferListener: TransferListener) = Unit

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        try {
            require(encryptedFile.isFile && encryption.isChunked(encryptedFile)) {
                "Encrypted video is unavailable or uses an unsupported format"
            }
            val metadata = encryption.chunkedInfo(encryptedFile)
            require(dataSpec.position in 0..metadata.plainLength) { "Invalid playback position" }
            info = metadata
            openedUri = dataSpec.uri
            position = dataSpec.position
            bytesRemaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                metadata.plainLength - position
            } else {
                minOf(dataSpec.length, metadata.plainLength - position)
            }
            closed = false
            return bytesRemaining
        } catch (error: Exception) {
            throw IOException("Could not open encrypted video", error)
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (closed) throw IOException("Data source is closed")
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val metadata = info ?: throw IOException("Missing encrypted video metadata")
        try {
            val chunkIndex = position / metadata.chunkSize
            if (cachedIndex != chunkIndex) {
                cachedChunk = encryption.decryptChunk(encryptedFile, metadata, chunkIndex)
                cachedIndex = chunkIndex
            }
            val chunk = cachedChunk ?: throw IOException("Video chunk unavailable")
            val inChunk = (position % metadata.chunkSize).toInt()
            val count = minOf(length, chunk.size - inChunk, bytesRemaining.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            if (count <= 0) return C.RESULT_END_OF_INPUT
            System.arraycopy(chunk, inChunk, buffer, offset, count)
            position += count
            bytesRemaining -= count
            return count
        } catch (error: Exception) {
            throw IOException("Encrypted video authentication failed", error)
        }
    }

    override fun getUri(): Uri? = openedUri

    override fun close() {
        closed = true
        info = null
        openedUri = null
        cachedChunk = null
        cachedIndex = -1L
    }

    internal class Factory(
        private val encryptedFile: File,
        private val encryption: VaultEncryption
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            VaultChunkedDataSource(encryptedFile, encryption)
    }
}
