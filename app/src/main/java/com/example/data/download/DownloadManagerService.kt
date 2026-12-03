package com.example.data.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.api.TikTokNetworkClient
import com.example.data.engine.ByteRangeChunk
import com.example.data.engine.UltraVideoEngine
import com.example.data.model.DownloadQuality
import com.example.data.model.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

class DownloadPausedException : CancellationException("Download paused by user")

class DownloadControlHandle {
    val isPaused = AtomicBoolean(false)
    val isCancelled = AtomicBoolean(false)
    private val activeCalls = Collections.synchronizedSet(mutableSetOf<Call>())

    fun registerCall(call: Call) {
        activeCalls.add(call)
        if (isPaused.get() || isCancelled.get()) {
            runCatching { call.cancel() }
        }
    }

    fun unregisterCall(call: Call) {
        activeCalls.remove(call)
    }

    fun pause() {
        isPaused.set(true)
        cancelInFlightCalls()
    }

    fun cancel() {
        isCancelled.set(true)
        cancelInFlightCalls()
    }

    private fun cancelInFlightCalls() {
        synchronized(activeCalls) {
            activeCalls.toList().forEach { call ->
                runCatching { call.cancel() }
            }
        }
    }
}

data class DownloadResult(
    val file: File?,
    val contentUri: Uri? = null,
    val finalPathOrUri: String = "",
    val fileSizeBytes: Long = 0L,
    val storageLocationText: String = ""
)

class DownloadManagerService(private val context: Context) {

    private val client = TikTokNetworkClient.downloadClient

    suspend fun download(
        url: String,
        targetFilename: String,
        quality: DownloadQuality,
        separateAudioUrl: String = "",
        enableParallel: Boolean = true,
        loudSoundBoost: Boolean = true,
        maxConnections: Int = 4,
        ioBufferSizeBytes: Int = 64 * 1024,
        controlHandle: DownloadControlHandle = DownloadControlHandle(),
        onProgress: (
            status: DownloadStatus,
            progress: Float,
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            etaSeconds: Int,
            activeConnections: Int,
            retryCount: Int,
            statusMessage: String
        ) -> Unit
    ): Result<DownloadResult> = withContext(Dispatchers.IO) {
        val resumeKey = sha256Short("$url|$targetFilename")
        val resumeDir = File(context.filesDir, "dl_resume/$resumeKey").apply { mkdirs() }
        val metaFile = File(resumeDir, "transfer.meta")
        val ts = System.currentTimeMillis()
        val assembledTempFile = File(context.cacheDir, "dl_${ts}_$targetFilename")
        val audioTempFile = File(context.cacheDir, "dl_audio_${ts}.m4a")
        val boostedAudioTempFile = File(context.cacheDir, "dl_boost_${ts}.m4a")
        val muxOutputFile = File(context.cacheDir, "mux_${ts}_$targetFilename")

        try {
            val isImage = quality == DownloadQuality.COVER_IMAGE ||
                quality == DownloadQuality.PHOTO_SLIDE_ULTRA ||
                targetFilename.endsWith(".jpg", ignoreCase = true) ||
                targetFilename.endsWith(".jpeg", ignoreCase = true) ||
                targetFilename.endsWith(".png", ignoreCase = true) ||
                targetFilename.endsWith(".webp", ignoreCase = true)

            val isAudio = quality == DownloadQuality.AUDIO_ONLY ||
                quality == DownloadQuality.AUDIO_HIGH_SOUND ||
                quality == DownloadQuality.AUDIO_VFX_SOUND ||
                targetFilename.endsWith(".mp3", ignoreCase = true) ||
                targetFilename.endsWith(".m4a", ignoreCase = true) ||
                targetFilename.endsWith(".wav", ignoreCase = true)

            val mimeType = when {
                isAudio -> "audio/mpeg"
                isImage -> "image/jpeg"
                else -> "video/mp4"
            }

            val relativeFolder = when {
                isAudio -> "Music/TikSave"
                isImage -> "Pictures/TikSave"
                else -> "Movies/TikSave"
            }

            onProgress(
                DownloadStatus.CONNECTING,
                0f,
                0L,
                0L,
                0L,
                0,
                1,
                0,
                "Probing TikTok CDN stream & byte-range capabilities..."
            )

            // Check cached probe metadata for instant resume
            var cachedTotalBytes = -1L
            var cachedParallel = false
            if (metaFile.exists()) {
                val parts = runCatching { metaFile.readText().split("|") }.getOrNull()
                if (parts != null && parts.size >= 2) {
                    cachedTotalBytes = parts[0].toLongOrNull() ?: -1L
                    cachedParallel = parts[1].toBooleanStrictOrNull() ?: false
                }
            }

            val probe = if (cachedTotalBytes > 0L) {
                com.example.data.engine.StreamProbeResult(
                    contentLength = cachedTotalBytes,
                    supportsByteRanges = cachedParallel
                )
            } else {
                UltraVideoEngine.probeStream(url, inspectVideoDimensions = false)
            }

            if (controlHandle.isPaused.get()) return@withContext Result.failure(DownloadPausedException())
            if (controlHandle.isCancelled.get() || !coroutineContext.isActive) {
                cleanupResumeDir(resumeDir)
                return@withContext Result.failure(CancellationException("Download cancelled"))
            }

            val totalBytes = probe.contentLength
            val useParallel = enableParallel && !isImage && probe.supportsByteRanges && totalBytes >= 1_500_000L
            if (totalBytes > 0L && !metaFile.exists()) {
                runCatching { metaFile.writeText("$totalBytes|$useParallel") }
            }

            val maxAttempts = 3
            var attempt = 0
            var downloadSucceeded = false
            var lastFailure: Throwable? = null

            while (attempt < maxAttempts && !downloadSucceeded) {
                if (controlHandle.isPaused.get()) return@withContext Result.failure(DownloadPausedException())
                if (controlHandle.isCancelled.get() || !coroutineContext.isActive) {
                    cleanupResumeDir(resumeDir)
                    return@withContext Result.failure(CancellationException("Download cancelled"))
                }

                try {
                    val safeMaxConn = maxConnections.coerceIn(1, 6)
                    if (attempt > 0) {
                        onProgress(
                            DownloadStatus.RETRYING,
                            0f,
                            computeResumedBytes(resumeDir),
                            totalBytes.coerceAtLeast(0L),
                            0L,
                            0,
                            if (useParallel) safeMaxConn else 1,
                            attempt,
                            "Connection interrupted • Auto-retry $attempt/$maxAttempts..."
                        )
                        delay(800L * attempt)
                    }

                    if (useParallel) {
                        val ranges = UltraVideoEngine.computeChunkRanges(totalBytes, maxConnections = safeMaxConn)
                        downloadParallelChunks(
                            url = url,
                            ranges = ranges,
                            totalBytes = totalBytes,
                            resumeDir = resumeDir,
                            outputFile = assembledTempFile,
                            retryCount = attempt,
                            ioBufferSizeBytes = ioBufferSizeBytes,
                            controlHandle = controlHandle,
                            onProgress = onProgress
                        )
                    } else {
                        downloadSingleResumableStream(
                            url = url,
                            expectedTotalBytes = totalBytes,
                            resumeFile = File(resumeDir, "single.part"),
                            outputFile = assembledTempFile,
                            retryCount = attempt,
                            attemptIndex = attempt,
                            ioBufferSizeBytes = ioBufferSizeBytes,
                            controlHandle = controlHandle,
                            onProgress = onProgress
                        )
                    }
                    downloadSucceeded = true
                } catch (p: DownloadPausedException) {
                    throw p
                } catch (c: CancellationException) {
                    if (controlHandle.isPaused.get()) throw DownloadPausedException()
                    throw c
                } catch (e: Exception) {
                    if (controlHandle.isPaused.get()) throw DownloadPausedException()
                    if (controlHandle.isCancelled.get()) throw CancellationException("Download cancelled")
                    lastFailure = e
                    attempt++
                }
            }

            if (!downloadSucceeded) {
                throw (lastFailure ?: IllegalStateException("Download failed after retries"))
            }

            if (controlHandle.isPaused.get()) return@withContext Result.failure(DownloadPausedException())
            if (controlHandle.isCancelled.get() || !coroutineContext.isActive) {
                cleanupResumeDir(resumeDir)
                if (assembledTempFile.exists()) assembledTempFile.delete()
                return@withContext Result.failure(CancellationException("Download cancelled"))
            }

            val rawSize = assembledTempFile.length()
            if (rawSize <= 0L) {
                if (assembledTempFile.exists()) assembledTempFile.delete()
                return@withContext Result.failure(Exception("Downloaded stream was empty. Please re-fetch the link."))
            }

            // Separate video + audio stream merging + Original Loud Sound DSP while preserving 4K/120FPS video losslessly
            var finalReadyFile = assembledTempFile
            val needsSeparateAudio = !isAudio && !isImage && separateAudioUrl.isNotBlank() &&
                !UltraVideoEngine.hasAudioTrack(assembledTempFile)
            val shouldBoostVideoAudio = !isAudio && !isImage && loudSoundBoost
            val shouldBoostAudioOnly = isAudio && (loudSoundBoost || quality == DownloadQuality.AUDIO_HIGH_SOUND)

            if (needsSeparateAudio || shouldBoostVideoAudio) {
                onProgress(
                    DownloadStatus.MERGING,
                    0.93f,
                    rawSize,
                    rawSize,
                    0L,
                    0,
                    1,
                    attempt,
                    if (shouldBoostVideoAudio) {
                        "Enhancing Original Loud Sound (+5.5dB) & preserving video FPS..."
                    } else {
                        "Merging original audio track (Lossless MediaMuxer)..."
                    }
                )

                var sepAudioFile: File? = null
                if (needsSeparateAudio) {
                    val audioFetched = runCatching {
                        downloadDirectToFile(separateAudioUrl, audioTempFile, controlHandle)
                    }.isSuccess
                    if (audioFetched && audioTempFile.exists() && audioTempFile.length() > 0L) {
                        sepAudioFile = audioTempFile
                    }
                }

                val codecAbortCheck = {
                    controlHandle.isCancelled.get() || controlHandle.isPaused.get() || !coroutineContext.isActive
                }

                val muxResult = UltraVideoEngine.enhanceAudioAndMux(
                    videoFile = assembledTempFile,
                    separateAudioFile = sepAudioFile,
                    outputFile = muxOutputFile,
                    loudSoundBoost = shouldBoostVideoAudio,
                    linearGain = 1.88f,
                    tempBoostedAudioFile = boostedAudioTempFile,
                    isCancelled = codecAbortCheck
                ) { muxFrac ->
                    val label = if (shouldBoostVideoAudio) {
                        "Boosting Original Loud Sound & lossless muxing (${(muxFrac * 100).toInt()}%)..."
                    } else {
                        "Lossless MediaMuxer preserving FPS & codec (${(muxFrac * 100).toInt()}%)..."
                    }
                    onProgress(
                        DownloadStatus.MERGING,
                        (0.93f + muxFrac * 0.06f).coerceIn(0.93f, 0.99f),
                        rawSize,
                        rawSize,
                        0L,
                        0,
                        1,
                        attempt,
                        label
                    )
                }
                if (muxResult.isSuccess && muxOutputFile.exists() && muxOutputFile.length() > 0L) {
                    finalReadyFile = muxOutputFile
                }
            } else if (shouldBoostAudioOnly) {
                onProgress(
                    DownloadStatus.MERGING,
                    0.94f,
                    rawSize,
                    rawSize,
                    0L,
                    0,
                    1,
                    attempt,
                    "Applying Peak-Safe Original Loud Sound boost..."
                )
                val gain = if (quality == DownloadQuality.AUDIO_HIGH_SOUND) 2.0f else 1.88f
                val codecAbortCheck = {
                    controlHandle.isCancelled.get() || controlHandle.isPaused.get() || !coroutineContext.isActive
                }
                val boostOnly = UltraVideoEngine.transcodeBoostedAudioToM4a(
                    sourceAudioFile = assembledTempFile,
                    outputM4aFile = boostedAudioTempFile,
                    linearGain = gain,
                    isCancelled = codecAbortCheck
                ) { frac ->
                    onProgress(
                        DownloadStatus.MERGING,
                        (0.94f + frac * 0.05f).coerceIn(0.94f, 0.99f),
                        rawSize,
                        rawSize,
                        0L,
                        0,
                        1,
                        attempt,
                        "Boosting Original Loud Sound (${(frac * 100).toInt()}%)..."
                    )
                }
                if (boostOnly.isSuccess && boostedAudioTempFile.exists() && boostedAudioTempFile.length() > 0L) {
                    finalReadyFile = boostedAudioTempFile
                }
            }

            val isBoostedAudioContainer = isAudio && finalReadyFile == boostedAudioTempFile
            val actualMimeType = if (isBoostedAudioContainer) "audio/mp4" else mimeType
            val actualFilename = if (isBoostedAudioContainer && targetFilename.endsWith(".mp3", ignoreCase = true)) {
                targetFilename.dropLast(4) + ".m4a"
            } else {
                targetFilename
            }

            val finalBytes = finalReadyFile.length()
            var mediaUri: Uri? = null
            var savedFile: File? = null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Storage Optimization: Save ONCE directly into MediaStore without keeping a duplicate private file copy
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, actualFilename)
                    put(MediaStore.MediaColumns.MIME_TYPE, actualMimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativeFolder)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }

                val collectionUri = when {
                    isAudio -> MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    isImage -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    else -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                }

                val insertedUri = context.contentResolver.insert(collectionUri, values)
                if (insertedUri != null) {
                    context.contentResolver.openOutputStream(insertedUri)?.use { outStream ->
                        finalReadyFile.inputStream().use { inStream ->
                            inStream.copyTo(outStream)
                        }
                        outStream.flush()
                    }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(insertedUri, values, null, null)
                    mediaUri = insertedUri
                } else {
                    // Fallback only if MediaStore insert fails
                    val fallbackDir = File(context.getExternalFilesDir(null), relativeFolder).apply { mkdirs() }
                    val fallbackFile = File(fallbackDir, actualFilename)
                    finalReadyFile.copyTo(fallbackFile, overwrite = true)
                    savedFile = fallbackFile
                }
            } else {
                val publicType = when {
                    isAudio -> Environment.DIRECTORY_MUSIC
                    isImage -> Environment.DIRECTORY_PICTURES
                    else -> Environment.DIRECTORY_MOVIES
                }
                val publicDir = File(Environment.getExternalStoragePublicDirectory(publicType), "TikSave").apply {
                    mkdirs()
                }
                val publicFile = File(publicDir, actualFilename)
                finalReadyFile.copyTo(publicFile, overwrite = true)
                savedFile = publicFile

                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(publicFile.absolutePath),
                    arrayOf(actualMimeType)
                ) { _, uri -> mediaUri = uri }

                @Suppress("DEPRECATION")
                val scanIntent = Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE).apply {
                    data = Uri.fromFile(publicFile)
                }
                context.sendBroadcast(scanIntent)
            }

            // Cleanup temporary & resume files immediately (storage optimization)
            cleanupResumeDir(resumeDir)
            if (assembledTempFile.exists()) assembledTempFile.delete()
            if (audioTempFile.exists()) audioTempFile.delete()
            if (boostedAudioTempFile.exists()) boostedAudioTempFile.delete()
            if (muxOutputFile.exists()) muxOutputFile.delete()

            val finalPathOrUri = savedFile?.absolutePath ?: mediaUri?.toString().orEmpty()
            val displayLocation = when {
                isAudio -> "Music/TikSave"
                isImage -> "Pictures/TikSave (Gallery)"
                else -> "Movies/TikSave (Gallery)"
            }

            onProgress(
                DownloadStatus.COMPLETED,
                1f,
                finalBytes,
                finalBytes,
                0L,
                0,
                if (useParallel) maxConnections.coerceIn(1, 6) else 1,
                attempt,
                "Saved to $displayLocation"
            )

            Result.success(
                DownloadResult(
                    file = savedFile,
                    contentUri = mediaUri,
                    finalPathOrUri = finalPathOrUri,
                    fileSizeBytes = finalBytes,
                    storageLocationText = "Saved to $displayLocation"
                )
            )
        } catch (p: DownloadPausedException) {
            if (assembledTempFile.exists()) assembledTempFile.delete()
            if (audioTempFile.exists()) audioTempFile.delete()
            if (boostedAudioTempFile.exists()) boostedAudioTempFile.delete()
            if (muxOutputFile.exists()) muxOutputFile.delete()
            Result.failure(p)
        } catch (c: CancellationException) {
            if (controlHandle.isPaused.get()) {
                Result.failure(DownloadPausedException())
            } else {
                cleanupResumeDir(resumeDir)
                if (assembledTempFile.exists()) assembledTempFile.delete()
                if (audioTempFile.exists()) audioTempFile.delete()
                if (boostedAudioTempFile.exists()) boostedAudioTempFile.delete()
                if (muxOutputFile.exists()) muxOutputFile.delete()
                Result.failure(c)
            }
        } catch (e: Exception) {
            if (assembledTempFile.exists()) assembledTempFile.delete()
            if (audioTempFile.exists()) audioTempFile.delete()
            if (boostedAudioTempFile.exists()) boostedAudioTempFile.delete()
            if (muxOutputFile.exists()) muxOutputFile.delete()
            Result.failure(e)
        }
    }

    private suspend fun downloadParallelChunks(
        url: String,
        ranges: List<ByteRangeChunk>,
        totalBytes: Long,
        resumeDir: File,
        outputFile: File,
        retryCount: Int,
        ioBufferSizeBytes: Int,
        controlHandle: DownloadControlHandle,
        onProgress: (
            status: DownloadStatus,
            progress: Float,
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            etaSeconds: Int,
            activeConnections: Int,
            retryCount: Int,
            statusMessage: String
        ) -> Unit
    ) = coroutineScope {
        val totalDownloaded = AtomicLong(0L)
        val chunkFiles = ranges.map { chunk ->
            val partFile = File(resumeDir, "part_${chunk.index}.bin")
            if (partFile.exists()) {
                val clamped = partFile.length().coerceAtMost(chunk.lengthBytes)
                totalDownloaded.addAndGet(clamped)
            }
            partFile
        }

        val lastSpeedTime = AtomicLong(System.currentTimeMillis())
        val bytesWindow = AtomicLong(0L)
        val threadCount = ranges.size
        val safeBufferSize = ioBufferSizeBytes.coerceIn(16 * 1024, 128 * 1024)

        val jobs = ranges.mapIndexed { idx, chunk ->
            async(Dispatchers.IO) {
                val partFile = chunkFiles[idx]
                val existing = if (partFile.exists()) partFile.length() else 0L
                val remainingStart = chunk.startByte + existing
                if (remainingStart > chunk.endByte) {
                    return@async
                }

                val request = buildCdnRequest(
                    url = url,
                    attempt = idx % 2,
                    rangeHeader = "bytes=$remainingStart-${chunk.endByte}"
                )
                val call = client.newCall(request)
                controlHandle.registerCall(call)
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful && response.code != 206) {
                            throw IllegalStateException("Chunk ${chunk.index} HTTP ${response.code}")
                        }
                        val body = response.body ?: throw IllegalStateException("Empty chunk body")
                        val appendMode = existing > 0L && response.code == 206
                        if (!appendMode && existing > 0L) {
                            totalDownloaded.addAndGet(-existing)
                            partFile.delete()
                        }

                        FileOutputStream(partFile, appendMode).use { out ->
                            val buffer = ByteArray(safeBufferSize)
                            body.byteStream().use { input ->
                                while (isActive && !controlHandle.isPaused.get() && !controlHandle.isCancelled.get()) {
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    out.write(buffer, 0, read)
                                    val totalNow = totalDownloaded.addAndGet(read.toLong())
                                    val windowNow = bytesWindow.addAndGet(read.toLong())

                                    val now = System.currentTimeMillis()
                                    val last = lastSpeedTime.get()
                                    val elapsed = now - last
                                    if (elapsed >= 160L && lastSpeedTime.compareAndSet(last, now)) {
                                        val deltaBytes = bytesWindow.getAndSet(0L).coerceAtLeast(windowNow)
                                        val speed = (deltaBytes * 1000L) / elapsed.coerceAtLeast(1L)
                                        val fraction = (totalNow.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                                        val eta = if (speed > 0L && totalBytes > totalNow) {
                                            ((totalBytes - totalNow) / speed).toInt()
                                        } else 0
                                        onProgress(
                                            DownloadStatus.DOWNLOADING,
                                            fraction,
                                            totalNow,
                                            totalBytes,
                                            speed,
                                            eta,
                                            threadCount,
                                            retryCount,
                                            "Downloading via ${threadCount}x Parallel Turbo CDN..."
                                        )
                                    }
                                }
                                out.flush()
                            }
                        }
                    }
                } finally {
                    controlHandle.unregisterCall(call)
                }

                if (controlHandle.isPaused.get()) throw DownloadPausedException()
                if (controlHandle.isCancelled.get()) throw CancellationException("Cancelled")
            }
        }

        jobs.awaitAll()

        if (controlHandle.isPaused.get()) throw DownloadPausedException()
        if (controlHandle.isCancelled.get()) throw CancellationException("Cancelled")

        // Assemble sequential chunks cleanly into final MP4 buffer
        if (outputFile.exists()) outputFile.delete()
        RandomAccessFile(outputFile, "rw").use { raf ->
            val buf = ByteArray(128 * 1024)
            for (partFile in chunkFiles) {
                partFile.inputStream().use { input ->
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        raf.write(buf, 0, read)
                    }
                }
            }
        }
    }

    private suspend fun downloadSingleResumableStream(
        url: String,
        expectedTotalBytes: Long,
        resumeFile: File,
        outputFile: File,
        retryCount: Int,
        attemptIndex: Int,
        ioBufferSizeBytes: Int,
        controlHandle: DownloadControlHandle,
        onProgress: (
            status: DownloadStatus,
            progress: Float,
            downloadedBytes: Long,
            totalBytes: Long,
            speedBytesPerSec: Long,
            etaSeconds: Int,
            activeConnections: Int,
            retryCount: Int,
            statusMessage: String
        ) -> Unit
    ) {
        val existingBytes = if (resumeFile.exists()) resumeFile.length() else 0L
        val rangeHeader = if (existingBytes > 0L) "bytes=$existingBytes-" else null

        var response = executeWithFallbacks(url, attemptIndex, rangeHeader, controlHandle)
        if (!response.isSuccessful && response.code != 206) {
            val code = response.code
            val msg = response.message.ifBlank { "Unable to fetch stream" }
            response.close()
            throw IllegalStateException("Stream error ($code): $msg")
        }

        var downloadedBytes = existingBytes
        var totalBytes = expectedTotalBytes
        var appendMode = existingBytes > 0L && response.code == 206
        if (!appendMode && existingBytes > 0L) {
            downloadedBytes = 0L
            resumeFile.delete()
        }

        response.use { okResp ->
            val body = okResp.body ?: throw IllegalStateException("Empty response body from TikTok CDN")
            val bodyLen = body.contentLength()
            if (bodyLen > 0L) {
                totalBytes = if (appendMode) existingBytes + bodyLen else bodyLen
            }
            var lastSpeedCheckTime = System.currentTimeMillis()
            var bytesSinceLastCheck = 0L
            val buffer = ByteArray(ioBufferSizeBytes.coerceIn(16 * 1024, 128 * 1024))

            body.byteStream().use { inputStream: InputStream ->
                FileOutputStream(resumeFile, appendMode).use { outputStream ->
                    var read: Int
                    while (coroutineContext.isActive && !controlHandle.isPaused.get() && !controlHandle.isCancelled.get()) {
                        read = inputStream.read(buffer)
                        if (read == -1) break
                        outputStream.write(buffer, 0, read)
                        downloadedBytes += read
                        bytesSinceLastCheck += read

                        val currentTime = System.currentTimeMillis()
                        val elapsed = currentTime - lastSpeedCheckTime
                        if (elapsed >= 160L) {
                            val currentSpeed = (bytesSinceLastCheck * 1000L) / elapsed.coerceAtLeast(1L)
                            lastSpeedCheckTime = currentTime
                            bytesSinceLastCheck = 0L

                            val progressFraction = if (totalBytes > 0L) {
                                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.99f)
                            } else {
                                0.5f
                            }
                            val etaSeconds = if (currentSpeed > 0L && totalBytes > downloadedBytes) {
                                ((totalBytes - downloadedBytes) / currentSpeed).toInt()
                            } else 0

                            onProgress(
                                DownloadStatus.DOWNLOADING,
                                progressFraction,
                                downloadedBytes,
                                totalBytes.coerceAtLeast(downloadedBytes),
                                currentSpeed,
                                etaSeconds,
                                1,
                                retryCount,
                                if (appendMode) "Resuming stream from ${existingBytes / 1024} KB..." else "Streaming watermark-free source..."
                            )
                        }
                    }
                    outputStream.flush()
                }
            }
        }

        if (controlHandle.isPaused.get()) throw DownloadPausedException()
        if (controlHandle.isCancelled.get() || !coroutineContext.isActive) {
            throw CancellationException("Download cancelled")
        }

        resumeFile.copyTo(outputFile, overwrite = true)
    }

    private fun downloadDirectToFile(url: String, outFile: File, controlHandle: DownloadControlHandle) {
        val call = client.newCall(buildCdnRequest(url, 0, null))
        controlHandle.registerCall(call)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw IllegalStateException("Audio track HTTP ${resp.code}")
                val body = resp.body ?: throw IllegalStateException("Empty audio body")
                FileOutputStream(outFile).use { out ->
                    body.byteStream().copyTo(out)
                    out.flush()
                }
            }
        } finally {
            controlHandle.unregisterCall(call)
        }
    }

    private fun executeWithFallbacks(
        url: String,
        preferredAttempt: Int,
        rangeHeader: String?,
        controlHandle: DownloadControlHandle
    ): Response {
        val attempts = listOf(preferredAttempt % 3, (preferredAttempt + 1) % 3, (preferredAttempt + 2) % 3)
        var lastResponse: Response? = null
        for (idx in attempts) {
            if (controlHandle.isPaused.get()) throw DownloadPausedException()
            val call = client.newCall(buildCdnRequest(url, idx, rangeHeader))
            controlHandle.registerCall(call)
            try {
                val resp = call.execute()
                if (resp.isSuccessful || resp.code == 206) {
                    return resp
                }
                lastResponse?.close()
                lastResponse = resp
            } finally {
                controlHandle.unregisterCall(call)
            }
        }
        return lastResponse ?: throw IllegalStateException("Failed to reach CDN")
    }

    private fun buildCdnRequest(url: String, attempt: Int, rangeHeader: String?): Request {
        val lowerUrl = url.lowercase()
        val isTikTokCdn = lowerUrl.contains("tiktok.com") ||
            lowerUrl.contains("tikwm.com") ||
            lowerUrl.contains("tiktokcdn") ||
            lowerUrl.contains("byteoversea") ||
            lowerUrl.contains("ibytedtos")

        val builder = Request.Builder().url(url)
        when (attempt) {
            0 -> {
                builder.header("User-Agent", TikTokNetworkClient.DESKTOP_USER_AGENT)
                if (isTikTokCdn) {
                    builder.header("Referer", "https://www.tiktok.com/")
                    builder.header("Origin", "https://www.tiktok.com")
                }
            }
            1 -> {
                builder.header("User-Agent", TikTokNetworkClient.MOBILE_USER_AGENT)
                if (isTikTokCdn) {
                    builder.header("Referer", "https://www.tiktok.com/")
                }
            }
            else -> {
                builder.header("User-Agent", "ExoPlayer/2.19.1 (Linux;Android 14) AndroidXMedia3/1.2.0")
            }
        }
        if (!rangeHeader.isNullOrBlank()) {
            builder.header("Range", rangeHeader)
        }
        builder.header("Accept", "*/*")
        builder.header("Connection", "keep-alive")
        return builder.build()
    }

    private fun computeResumedBytes(resumeDir: File): Long {
        if (!resumeDir.exists()) return 0L
        return resumeDir.listFiles()?.filter { it.name.endsWith(".part") || it.name.endsWith(".bin") }
            ?.sumOf { it.length() } ?: 0L
    }

    private fun cleanupResumeDir(resumeDir: File) {
        runCatching {
            if (resumeDir.exists()) resumeDir.deleteRecursively()
        }
    }

    private fun sha256Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(10).joinToString("") { "%02x".format(it) }
    }
}
