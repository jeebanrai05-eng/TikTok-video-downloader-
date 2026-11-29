package com.example.data.engine

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import com.example.data.api.TikTokNetworkClient
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Resolution classification based strictly on genuine source dimensions / stream descriptors.
 * Never claims 8K or 4K unless genuinely present in the media source.
 */
enum class ResolutionTier(
    val heightPx: Int,
    val displayTitle: String,
    val shortBadge: String,
    val priorityRank: Int
) {
    UHD_8K_4320P(4320, "8K Ultra HD (4320p)", "8K 4320p", 6),
    UHD_4K_2160P(2160, "4K Ultra HD (2160p)", "4K 2160p", 5),
    QHD_2K_1440P(1440, "2K QHD (1440p)", "2K 1440p", 4),
    FHD_1080P(1080, "1080p Full HD", "1080p FHD", 3),
    HD_720P(720, "720p HD", "720p HD", 2),
    SD_480P(480, "480p Compact", "480p SD", 1),
    ORIGINAL_SOURCE(0, "Original Master Quality", "Original", 3)
}

data class DeviceHardwareCapabilities(
    val supportsHevcHw: Boolean,
    val supportsAv1Hw: Boolean,
    val supportsH264Hw: Boolean,
    val supports8kHwDecode: Boolean,
    val supports4kHwDecode: Boolean,
    val supportsHdr10: Boolean,
    val recommendedParallelConnections: Int,
    val maxCodecSummary: String
)

data class ByteRangeChunk(
    val index: Int,
    val startByte: Long,
    val endByte: Long
) {
    val lengthBytes: Long get() = (endByte - startByte) + 1L
}

data class StreamProbeResult(
    val contentLength: Long = -1L,
    val supportsByteRanges: Boolean = false,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val bitrateBps: Long = 0L,
    val codec: String = "",
    val isHdr: Boolean = false,
    val hasAudioTrack: Boolean = true
)

object UltraVideoEngine {

    private val HARDWARE_CODEC_EXCLUDES = listOf("omx.google.", "c2.android.", "ffmpeg", "sw.")

    /**
     * Classifies a video stream strictly from genuine pixel dimensions or explicit gear tags.
     * Never inflates 1080p or unknown streams into 8K.
     */
    fun classifyResolution(
        width: Int = 0,
        height: Int = 0,
        gearName: String = "",
        qualityType: Int = 0
    ): ResolutionTier {
        val shortSide = if (width > 0 && height > 0) min(width, height) else max(width, height)
        val longSide = max(width, height)

        if (shortSide > 0) {
            return when {
                shortSide >= 4320 || longSide >= 7680 -> ResolutionTier.UHD_8K_4320P
                shortSide >= 2160 || longSide >= 3840 -> ResolutionTier.UHD_4K_2160P
                shortSide >= 1440 || longSide >= 2560 -> ResolutionTier.QHD_2K_1440P
                shortSide >= 1000 || longSide >= 1900 -> ResolutionTier.FHD_1080P
                shortSide >= 680 || longSide >= 1200 -> ResolutionTier.HD_720P
                else -> ResolutionTier.SD_480P
            }
        }

        val gear = gearName.lowercase()
        return when {
            gear.contains("4320") || gear.contains("8k") -> ResolutionTier.UHD_8K_4320P
            gear.contains("2160") || gear.contains("4k") -> ResolutionTier.UHD_4K_2160P
            gear.contains("1440") || gear.contains("2k") -> ResolutionTier.QHD_2K_1440P
            gear.contains("1080") || qualityType >= 10 -> ResolutionTier.FHD_1080P
            gear.contains("720") || qualityType in 5..9 -> ResolutionTier.HD_720P
            gear.contains("480") || gear.contains("540") || gear.contains("360") -> ResolutionTier.SD_480P
            else -> ResolutionTier.ORIGINAL_SOURCE
        }
    }

    /**
     * Computes balanced HTTP Range chunks for parallel accelerated downloads.
     */
    fun computeChunkRanges(totalBytes: Long, maxConnections: Int = 4): List<ByteRangeChunk> {
        if (totalBytes <= 0L) return emptyList()
        val desiredConnections = when {
            totalBytes < 1_500_000L -> 1
            totalBytes < 8_000_000L -> min(2, maxConnections)
            totalBytes < 24_000_000L -> min(3, maxConnections)
            else -> maxConnections.coerceIn(1, 6)
        }.coerceAtLeast(1)

        if (desiredConnections == 1) {
            return listOf(ByteRangeChunk(0, 0L, totalBytes - 1L))
        }

        val chunkSize = totalBytes / desiredConnections
        val ranges = mutableListOf<ByteRangeChunk>()
        var offset = 0L
        for (i in 0 until desiredConnections) {
            val end = if (i == desiredConnections - 1) totalBytes - 1L else (offset + chunkSize - 1L)
            ranges.add(ByteRangeChunk(index = i, startByte = offset, endByte = end))
            offset = end + 1L
        }
        return ranges
    }

    fun normalizeCodecLabel(rawCodec: String?): String {
        val lower = rawCodec?.lowercase().orEmpty()
        return when {
            lower.contains("h265") || lower.contains("hevc") || lower.contains("bytevc1") -> "HEVC"
            lower.contains("av1") || lower.contains("av01") -> "AV1"
            lower.contains("vp9") -> "VP9"
            lower.contains("h264") || lower.contains("avc") -> "H.264"
            else -> rawCodec?.uppercase()?.take(8).orEmpty().ifBlank { "MP4" }
        }
    }

    /**
     * Inspects device MediaCodecList hardware capabilities (API 24+).
     */
    fun probeDeviceCapabilities(): DeviceHardwareCapabilities {
        return try {
            val codecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
            var hevcHw = false
            var av1Hw = false
            var h264Hw = false
            var max4k = false
            var max8k = false
            var hdr10 = false

            for (info in codecs) {
                if (info.isEncoder) continue
                val name = info.name.lowercase()
                val isSoftware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isSoftwareOnly
                } else {
                    HARDWARE_CODEC_EXCLUDES.any { name.startsWith(it) }
                }

                for (type in info.supportedTypes) {
                    val mime = type.lowercase()
                    if (!mime.startsWith("video/")) continue
                    val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull() ?: continue
                    val vCaps = caps.videoCapabilities

                    if (!isSoftware) {
                        when (mime) {
                            MediaFormat.MIMETYPE_VIDEO_HEVC -> hevcHw = true
                            "video/av01" -> av1Hw = true
                            MediaFormat.MIMETYPE_VIDEO_AVC -> h264Hw = true
                        }
                    }

                    if (vCaps != null) {
                        val supported4k = vCaps.isSizeSupported(3840, 2160) || vCaps.isSizeSupported(2160, 3840)
                        val supported8k = vCaps.isSizeSupported(7680, 4320) || vCaps.isSizeSupported(4320, 7680)
                        if (supported4k && !isSoftware) max4k = true
                        if (supported8k && !isSoftware) max8k = true
                    }

                    val profiles = caps.profileLevels ?: emptyArray()
                    for (pl in profiles) {
                        if (mime == MediaFormat.MIMETYPE_VIDEO_HEVC && (
                                    pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 ||
                                            pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
                                            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                                                    pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus)
                                    )
                        ) {
                            hdr10 = true
                        } else if (mime == "video/av01" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                            pl.profile == MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10
                        ) {
                            hdr10 = true
                        }
                    }
                }
            }

            val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
            val threads = if (cores >= 6) 4 else 3
            val summary = buildList {
                if (max8k) add("8K HW") else if (max4k) add("4K HW") else add("1080p HW")
                if (hevcHw) add("HEVC")
                if (av1Hw) add("AV1")
                if (hdr10) add("HDR10")
            }.joinToString(" • ")

            DeviceHardwareCapabilities(
                supportsHevcHw = hevcHw,
                supportsAv1Hw = av1Hw,
                supportsH264Hw = h264Hw,
                supports8kHwDecode = max8k,
                supports4kHwDecode = max4k,
                supportsHdr10 = hdr10,
                recommendedParallelConnections = threads,
                maxCodecSummary = summary
            )
        } catch (_: Throwable) {
            DeviceHardwareCapabilities(
                supportsHevcHw = true,
                supportsAv1Hw = false,
                supportsH264Hw = true,
                supports8kHwDecode = false,
                supports4kHwDecode = true,
                supportsHdr10 = false,
                recommendedParallelConnections = 3,
                maxCodecSummary = "HW Accelerated"
            )
        }
    }

    /**
     * Probes stream HTTP headers (Content-Length & Accept-Ranges) plus optional media metadata.
     */
    fun probeStream(url: String, inspectVideoDimensions: Boolean = false): StreamProbeResult {
        if (url.isBlank() || !url.startsWith("http")) return StreamProbeResult()

        var contentLength = -1L
        var supportsRanges = false
        try {
            val headReq = Request.Builder()
                .url(url)
                .head()
                .header("User-Agent", TikTokNetworkClient.DESKTOP_USER_AGENT)
                .header("Referer", "https://www.tiktok.com/")
                .build()
            TikTokNetworkClient.fastApiClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val acceptRanges = resp.header("Accept-Ranges").orEmpty()
                    supportsRanges = acceptRanges.contains("bytes", ignoreCase = true)
                }
            }
            if (contentLength <= 0L || !supportsRanges) {
                val rangeReq = Request.Builder()
                    .url(url)
                    .get()
                    .header("User-Agent", TikTokNetworkClient.DESKTOP_USER_AGENT)
                    .header("Referer", "https://www.tiktok.com/")
                    .header("Range", "bytes=0-0")
                    .build()
                TikTokNetworkClient.fastApiClient.newCall(rangeReq).execute().use { resp ->
                    if (resp.code == 206) {
                        supportsRanges = true
                        val cr = resp.header("Content-Range").orEmpty()
                        val total = cr.substringAfterLast("/", "").trim().toLongOrNull()
                        if (total != null && total > 0L) {
                            contentLength = total
                        }
                    } else if (resp.isSuccessful && contentLength <= 0L) {
                        contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    }
                }
            }
        } catch (_: Exception) {
        }

        var width = 0
        var height = 0
        var fps = 0
        var bitrate = 0L
        var isHdr = false
        var hasAudio = true

        if (inspectVideoDimensions) {
            val retriever = MediaMetadataRetriever()
            try {
                val headers = mutableMapOf(
                    "User-Agent" to TikTokNetworkClient.DESKTOP_USER_AGENT,
                    "Referer" to "https://www.tiktok.com/"
                )
                TikTokNetworkClient.cookieHeaderFor(url)?.let { headers["Cookie"] = it }
                retriever.setDataSource(url, headers)
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                val hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                if (hasAudioMeta != null) {
                    hasAudio = hasAudioMeta.equals("yes", ignoreCase = true) || hasAudioMeta == "1"
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    val fpsFloat = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                    if (fpsFloat != null && fpsFloat > 1f) {
                        fps = fpsFloat.toInt()
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val colorTransfer = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COLOR_TRANSFER)?.toIntOrNull()
                    // MediaFormat.COLOR_TRANSFER_ST2084 (6) or COLOR_TRANSFER_HLG (7)
                    if (colorTransfer == 6 || colorTransfer == 7) {
                        isHdr = true
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { retriever.release() }
            }
        }

        return StreamProbeResult(
            contentLength = contentLength,
            supportsByteRanges = supportsRanges,
            width = width,
            height = height,
            fps = fps,
            bitrateBps = bitrate,
            isHdr = isHdr,
            hasAudioTrack = hasAudio
        )
    }

    /**
     * Checks whether a local MP4 file already contains an audio track using MediaExtractor.
     */
    fun hasAudioTrack(mediaFile: File): Boolean {
        if (!mediaFile.exists() || mediaFile.length() <= 0L) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(mediaFile.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    return true
                }
            }
            false
        } catch (_: Throwable) {
            true // Assume audio present if probe cannot inspect container
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Lossless remux / merge of best video track and audio track using Android MediaExtractor + MediaMuxer.
     * Preserves original resolution, FPS, bitrate, codec, HDR color metadata, and original audio quality
     * without re-encoding loss.
     */
    fun mergeVideoAndAudio(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        onProgress: (Float) -> Unit = {}
    ): Result<File> {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null

        return try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            var videoTrackIndex = -1
            var videoFormat: MediaFormat? = null
            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrackIndex = i
                    videoFormat = fmt
                    break
                }
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until audioExtractor.trackCount) {
                val fmt = audioExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }

            if (videoTrackIndex < 0 || videoFormat == null) {
                return Result.failure(IllegalStateException("No video track found to mux"))
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                videoFile.copyTo(outputFile, overwrite = true)
                return Result.success(outputFile)
            }

            // MediaMuxer MP4 container supports AAC/MP4A-LATM/Opus/etc.; fallback cleanly if incompatible raw MP3
            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
            if (audioMime.contains("mpeg") && !audioMime.contains("mp4a")) {
                // MP4 container cannot mux raw MPEG Layer-3 cleanly on all API levels via MediaMuxer; keep video stream safe
                if (hasAudioTrack(videoFile)) {
                    videoFile.copyTo(outputFile, overwrite = true)
                    return Result.success(outputFile)
                }
            }

            if (outputFile.exists()) outputFile.delete()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            videoExtractor.selectTrack(videoTrackIndex)
            audioExtractor.selectTrack(audioTrackIndex)

            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)

            val durationUs = runCatching { videoFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)
            val bufferSize = runCatching {
                max(videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE), 1024 * 1024)
            }.getOrDefault(1024 * 1024)
            val buffer = ByteBuffer.allocate(bufferSize)
            val bufferInfo = android.media.MediaCodec.BufferInfo()

            muxer.start()

            // Copy video samples losslessly
            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = videoExtractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break
                bufferInfo.presentationTimeUs = videoExtractor.sampleTime
                bufferInfo.flags = videoExtractor.sampleFlags
                muxer.writeSampleData(outVideoTrack, buffer, bufferInfo)
                if (durationUs > 0L) {
                    val frac = (bufferInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
                    onProgress(frac * 0.65f)
                }
                videoExtractor.advance()
            }

            // Copy audio samples losslessly (clamped to video duration if slightly longer)
            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = audioExtractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break
                val pts = audioExtractor.sampleTime
                if (durationUs > 0L && pts > durationUs + 250_000L) break
                bufferInfo.presentationTimeUs = pts
                bufferInfo.flags = audioExtractor.sampleFlags
                muxer.writeSampleData(outAudioTrack, buffer, bufferInfo)
                if (durationUs > 0L) {
                    val frac = (pts.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
                    onProgress(0.65f + frac * 0.35f)
                }
                audioExtractor.advance()
            }

            muxer.stop()
            onProgress(1f)
            Result.success(outputFile)
        } catch (e: Throwable) {
            runCatching { if (outputFile.exists()) outputFile.delete() }
            Result.failure(e)
        } finally {
            runCatching { muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
        }
    }

    /**
     * Cleans orphaned temporary stream chunks and incomplete cache files without reducing saved quality.
     */
    fun optimizeStorage(context: Context): Long {
        var freedBytes = 0L
        val now = System.currentTimeMillis()
        val staleThresholdMs = 2L * 60L * 60L * 1000L // 2 hours

        context.cacheDir.listFiles()?.forEach { file ->
            if (file.name != "TikSave-Update.apk") {
                val isTempStream = file.name.startsWith("dl_") ||
                        file.name.startsWith("mux_") ||
                        file.name.endsWith(".part") ||
                        file.name.contains(".part_")
                if (isTempStream || (now - file.lastModified() > staleThresholdMs)) {
                    freedBytes += fileSize(file)
                    file.deleteRecursively()
                }
            }
        }

        val resumeDir = File(context.filesDir, "dl_resume")
        if (resumeDir.exists()) {
            resumeDir.listFiles()?.forEach { file ->
                if (now - file.lastModified() > 24L * 60L * 60L * 1000L) {
                    freedBytes += fileSize(file)
                    file.deleteRecursively()
                }
            }
        }
        return freedBytes
    }

    private fun fileSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { fileSize(it) } ?: 0L
    }
}
