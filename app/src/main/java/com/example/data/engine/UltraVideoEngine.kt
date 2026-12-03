package com.example.data.engine

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import com.example.data.api.TikTokNetworkClient
import com.example.data.model.VideoMetadata
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PerformanceMode(val label: String, val badge: String) {
    AUTO("Auto Smart", "AUTO"),
    LITE("Lite (All-Device)", "LITE"),
    BALANCED("Balanced", "BALANCED"),
    ULTRA("Ultra Flagship", "ULTRA")
}

enum class EffectiveRenderTier {
    LITE,
    BALANCED,
    ULTRA
}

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
    val maxCodecSummary: String,
    val totalRamMb: Long = 4096L,
    val cpuCores: Int = 4,
    val isLowRamDevice: Boolean = false,
    val recommendedPerformanceMode: PerformanceMode = PerformanceMode.BALANCED,
    val effectiveTier: EffectiveRenderTier = EffectiveRenderTier.BALANCED,
    val deviceTierLabel: String = "Balanced"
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
     * Extracts genuine FPS from numeric metadata or TikTok CDN gear tokens (e.g., 120fps / 60fps).
     */
    fun parseFpsHint(fpsValue: Int, gearName: String = ""): Int {
        if (fpsValue > 0) return fpsValue
        val lower = gearName.lowercase()
        return when {
            lower.contains("120fps") || lower.contains("fps120") || lower.contains("_120") -> 120
            lower.contains("90fps") || lower.contains("fps90") || lower.contains("_90") -> 90
            lower.contains("60fps") || lower.contains("fps60") || lower.contains("_60") -> 60
            lower.contains("50fps") || lower.contains("fps50") -> 50
            lower.contains("30fps") || lower.contains("fps30") -> 30
            else -> 0
        }
    }

    /**
     * Peak-safe soft-knee audio loudness amplifier (~+5.5 dB default).
     * Boosts quiet/normal original sound linearly while smoothly compressing peaks
     * below digital full-scale (|out| <= 0.98 * Short.MAX_VALUE) to prevent clipping/distortion.
     */
    fun applySoftPeakLoudness(
        samples: ShortArray,
        count: Int = samples.size,
        linearGain: Float = 1.88f
    ) {
        val safeCount = count.coerceIn(0, samples.size)
        val knee = 0.75f
        val headroom = 0.23f // knee + headroom = 0.98 max normalized output

        for (i in 0 until safeCount) {
            val normalized = samples[i] / 32768f
            val boosted = normalized * linearGain
            val mag = abs(boosted)
            val shaped = if (mag <= knee) {
                boosted
            } else {
                val excess = (mag - knee) / headroom
                val compressed = knee + headroom * (excess / (1f + excess))
                if (boosted >= 0f) compressed else -compressed
            }
            val outSample = (shaped * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            samples[i] = outSample.toShort()
        }
    }

    fun resolveEffectiveTier(mode: PerformanceMode, caps: DeviceHardwareCapabilities): EffectiveRenderTier {
        return when (mode) {
            PerformanceMode.AUTO -> caps.effectiveTier
            PerformanceMode.LITE -> EffectiveRenderTier.LITE
            PerformanceMode.BALANCED -> EffectiveRenderTier.BALANCED
            PerformanceMode.ULTRA -> EffectiveRenderTier.ULTRA
        }
    }

    fun recommendedConnectionsFor(tier: EffectiveRenderTier, turboEnabled: Boolean): Int {
        if (!turboEnabled) return 1
        return when (tier) {
            EffectiveRenderTier.LITE -> 2
            EffectiveRenderTier.BALANCED -> 3
            EffectiveRenderTier.ULTRA -> 4
        }
    }

    /**
     * Picks an in-app preview URL guaranteed not to lock up hardware decoders on low-end / 1080p-max devices
     * (e.g., Redmi 13C / Helio G85 when a creator posts 4K / 8K / AV1 streams).
     * Downloaded files always remain selectable at full original quality.
     */
    fun selectSafePreviewUrl(metadata: VideoMetadata, caps: DeviceHardwareCapabilities): Pair<String, Boolean> {
        val options = metadata.streamOptions
        if (options.isEmpty()) {
            val fallback = if (!caps.supports4kHwDecode) {
                metadata.standardHdUrl.ifBlank { metadata.normal720pUrl }.ifBlank { metadata.bestVideoUrl }
            } else {
                metadata.bestVideoUrl
            }
            val adapted = !caps.supports4kHwDecode &&
                (metadata.hasGenuine4k || metadata.hasGenuine8k) &&
                fallback.isNotBlank() &&
                fallback != metadata.bestVideoUrl
            return fallback to adapted
        }

        val maxAllowedHeight = when {
            caps.supports8kHwDecode -> 4320
            caps.supports4kHwDecode -> 2160
            else -> 1080
        }

        val safeOption = options
            .filter { opt ->
                val h = max(opt.height, opt.tier.heightPx)
                val codec = opt.codec.uppercase()
                val av1Unsafe = !caps.supportsAv1Hw && codec.contains("AV1")
                val highFpsUnsafe = !caps.supports4kHwDecode && opt.fps >= 90 && h > 1080
                h <= maxAllowedHeight && !av1Unsafe && !highFpsUnsafe
            }
            .maxByOrNull { it.tier.priorityRank }

        if (safeOption != null) {
            val bestHeight = max(metadata.sourceHeight, metadata.bestStreamOption?.tier?.heightPx ?: 0)
            val bestIsAv1 = !caps.supportsAv1Hw && metadata.sourceCodec.uppercase().contains("AV1")
            val wasAdapted = (bestHeight > maxAllowedHeight || bestIsAv1) &&
                safeOption.videoUrl != metadata.bestVideoUrl
            return safeOption.videoUrl to wasAdapted
        }

        val lowestSafe = options.minByOrNull { it.tier.priorityRank }?.videoUrl
            ?: metadata.normal720pUrl.ifBlank { metadata.standardHdUrl }.ifBlank { metadata.bestVideoUrl }
        val wasSteppedDown = !caps.supports4kHwDecode && lowestSafe != metadata.bestVideoUrl
        return lowestSafe to wasSteppedDown
    }

    /**
     * Inspects device MediaCodecList + RAM + CPU hardware capabilities (API 24+).
     */
    fun probeDeviceCapabilities(): DeviceHardwareCapabilities = probeDeviceCapabilities(null)

    fun probeDeviceCapabilities(context: Context?): DeviceHardwareCapabilities {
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

            val cores = Runtime.getRuntime().availableProcessors().coerceIn(2, 16)
            var totalRamMb = 4096L
            var isLowRam = false
            if (context != null) {
                runCatching {
                    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                    if (am != null) {
                        isLowRam = am.isLowRamDevice
                        val memInfo = ActivityManager.MemoryInfo()
                        am.getMemoryInfo(memInfo)
                        if (memInfo.totalMem > 0L) {
                            totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(512L)
                        }
                    }
                }
            }

            // Classify Redmi 13C (4GB RAM / 1080p max HW decode / Mali-G52) & budget devices cleanly into LITE
            val isBudgetHardware = isLowRam ||
                totalRamMb <= 4600L ||
                (!max4k && totalRamMb <= 6500L) ||
                cores <= 4

            val tier = when {
                isBudgetHardware -> EffectiveRenderTier.LITE
                max4k && totalRamMb >= 7400L && cores >= 8 -> EffectiveRenderTier.ULTRA
                else -> EffectiveRenderTier.BALANCED
            }

            val recMode = when (tier) {
                EffectiveRenderTier.LITE -> PerformanceMode.LITE
                EffectiveRenderTier.BALANCED -> PerformanceMode.BALANCED
                EffectiveRenderTier.ULTRA -> PerformanceMode.ULTRA
            }

            val threads = when (tier) {
                EffectiveRenderTier.LITE -> 2
                EffectiveRenderTier.BALANCED -> 3
                EffectiveRenderTier.ULTRA -> 4
            }

            val tierLabel = when (tier) {
                EffectiveRenderTier.LITE -> "Lite Safe"
                EffectiveRenderTier.BALANCED -> "Balanced"
                EffectiveRenderTier.ULTRA -> "Ultra HW"
            }

            val ramGbStr = String.format(java.util.Locale.US, "%.1f GB", totalRamMb / 1024f)
            val summary = buildList {
                if (max8k) add("8K HW") else if (max4k) add("4K HW") else add("1080p HW")
                if (hevcHw) add("HEVC")
                if (av1Hw) add("AV1")
                if (hdr10) add("HDR10")
                add(ramGbStr)
                if (tier == EffectiveRenderTier.LITE) add("Lite Safe")
            }.joinToString(" • ")

            DeviceHardwareCapabilities(
                supportsHevcHw = hevcHw,
                supportsAv1Hw = av1Hw,
                supportsH264Hw = h264Hw,
                supports8kHwDecode = max8k,
                supports4kHwDecode = max4k,
                supportsHdr10 = hdr10,
                recommendedParallelConnections = threads,
                maxCodecSummary = summary,
                totalRamMb = totalRamMb,
                cpuCores = cores,
                isLowRamDevice = isLowRam,
                recommendedPerformanceMode = recMode,
                effectiveTier = tier,
                deviceTierLabel = tierLabel
            )
        } catch (_: Throwable) {
            DeviceHardwareCapabilities(
                supportsHevcHw = true,
                supportsAv1Hw = false,
                supportsH264Hw = true,
                supports8kHwDecode = false,
                supports4kHwDecode = false,
                supportsHdr10 = false,
                recommendedParallelConnections = 2,
                maxCodecSummary = "1080p HW • Safe Mode",
                totalRamMb = 4096L,
                cpuCores = 4,
                isLowRamDevice = false,
                recommendedPerformanceMode = PerformanceMode.LITE,
                effectiveTier = EffectiveRenderTier.LITE,
                deviceTierLabel = "Lite Safe"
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
        var codec = ""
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

            if (fps == 0 || codec.isBlank()) {
                val extractor = MediaExtractor()
                try {
                    val headers = mutableMapOf(
                        "User-Agent" to TikTokNetworkClient.DESKTOP_USER_AGENT,
                        "Referer" to "https://www.tiktok.com/"
                    )
                    TikTokNetworkClient.cookieHeaderFor(url)?.let { headers["Cookie"] = it }
                    extractor.setDataSource(url, headers)
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("video/")) {
                            if (fps == 0 && fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                                val f = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrNull()
                                    ?: runCatching { fmt.getFloat(MediaFormat.KEY_FRAME_RATE).roundToInt() }.getOrNull()
                                    ?: 0
                                if (f > 1) fps = f
                            }
                            if (codec.isBlank()) {
                                codec = normalizeCodecLabel(mime)
                            }
                            break
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { extractor.release() }
                }
            }
        }

        return StreamProbeResult(
            contentLength = contentLength,
            supportsByteRanges = supportsRanges,
            width = width,
            height = height,
            fps = fps,
            bitrateBps = bitrate,
            codec = codec,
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
     * Produces a boosted-loudness AAC M4A file from any decodable audio source using MediaCodec +
     * peak-safe soft-knee amplification (zero clipping, API 24+ compatible).
     * Includes wall-clock stall watchdogs & cooperative cancellation so budget OMX/C2 codecs never freeze.
     */
    fun transcodeBoostedAudioToM4a(
        sourceAudioFile: File,
        outputM4aFile: File,
        linearGain: Float = 1.88f,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): Result<File> {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null

        return try {
            extractor.setDataSource(sourceAudioFile.absolutePath)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                return Result.failure(IllegalStateException("No audio track found to boost"))
            }

            extractor.selectTrack(audioTrackIndex)
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)!!
            val sampleRate = runCatching { inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44100).coerceIn(8000, 96000)
            val channelCount = runCatching { inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2).coerceIn(1, 2)
            val durationUs = runCatching { inputFormat.getLong(MediaFormat.KEY_DURATION) }.getOrDefault(0L)

            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val targetAacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 262_144)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(targetAacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            if (outputM4aFile.exists()) outputM4aFile.delete()
            muxer = MediaMuxer(outputM4aFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrack = -1
            var muxerStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            var lastMuxedPtsUs = -1L

            // Reusable scratch buffers to eliminate per-frame heap churn & GC freezes on low-end devices
            var scratchBytes = ByteArray(16 * 1024)
            var scratchSamples = ShortArray(8 * 1024)

            val startWallMs = System.currentTimeMillis()
            var lastProgressWallMs = startWallMs

            fun drainEncoder(endOfStream: Boolean) {
                var encAttempts = 0
                val maxAttempts = if (endOfStream) 60 else 30
                while (encAttempts < maxAttempts && !isCancelled()) {
                    encAttempts++
                    val outIdx = encoder.dequeueOutputBuffer(encInfo, if (endOfStream) 4000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                            if (System.currentTimeMillis() - lastProgressWallMs > 8_000L) break
                        }
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrack = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                                lastProgressWallMs = System.currentTimeMillis()
                            }
                        }
                        outIdx >= 0 -> {
                            lastProgressWallMs = System.currentTimeMillis()
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                encInfo.size = 0
                            }
                            if (outBuf != null && encInfo.size > 0 && muxerStarted) {
                                outBuf.position(encInfo.offset)
                                outBuf.limit(encInfo.offset + encInfo.size)
                                if (encInfo.presentationTimeUs <= lastMuxedPtsUs) {
                                    encInfo.presentationTimeUs = lastMuxedPtsUs + 1L
                                }
                                lastMuxedPtsUs = encInfo.presentationTimeUs
                                muxer.writeSampleData(muxerTrack, outBuf, encInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                break
                            }
                        }
                    }
                }
            }

            while (!encoderDone) {
                if (isCancelled()) {
                    return Result.failure(IllegalStateException("Audio boost cancelled"))
                }
                val now = System.currentTimeMillis()
                if (now - lastProgressWallMs > 8_000L || now - startWallMs > 35_000L) {
                    return Result.failure(IllegalStateException("Audio codec watchdog timeout; falling back to lossless audio"))
                }

                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(2000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                            lastProgressWallMs = System.currentTimeMillis()
                        }
                    }
                }

                if (!decoderDone) {
                    val decOutIdx = decoder.dequeueOutputBuffer(decInfo, 2000L)
                    if (decOutIdx >= 0) {
                        lastProgressWallMs = System.currentTimeMillis()
                        val pcmBuf = decoder.getOutputBuffer(decOutIdx)
                        val isDecEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                        if (pcmBuf != null && decInfo.size > 0) {
                            pcmBuf.position(decInfo.offset)
                            pcmBuf.limit(decInfo.offset + decInfo.size)
                            val byteCount = decInfo.size
                            if (scratchBytes.size < byteCount) {
                                scratchBytes = ByteArray(byteCount)
                            }
                            pcmBuf.get(scratchBytes, 0, byteCount)

                            // Convert little-endian 16-bit PCM bytes -> Shorts, apply peak-safe boost -> back to bytes
                            val sampleCount = byteCount / 2
                            if (scratchSamples.size < sampleCount) {
                                scratchSamples = ShortArray(sampleCount)
                            }
                            ByteBuffer.wrap(scratchBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)
                                .asShortBuffer().get(scratchSamples, 0, sampleCount)
                            applySoftPeakLoudness(scratchSamples, sampleCount, linearGain)
                            ByteBuffer.wrap(scratchBytes, 0, byteCount).order(ByteOrder.LITTLE_ENDIAN)
                                .asShortBuffer().put(scratchSamples, 0, sampleCount)

                            var offset = 0
                            while (offset < byteCount && !isCancelled()) {
                                if (System.currentTimeMillis() - lastProgressWallMs > 8_000L) {
                                    decoder.releaseOutputBuffer(decOutIdx, false)
                                    return Result.failure(IllegalStateException("Encoder input stall timeout"))
                                }
                                val encInIdx = encoder.dequeueInputBuffer(4000L)
                                if (encInIdx >= 0) {
                                    val encInBuf = encoder.getInputBuffer(encInIdx) ?: break
                                    encInBuf.clear()
                                    val chunk = min(encInBuf.remaining(), byteCount - offset)
                                    encInBuf.put(scratchBytes, offset, chunk)
                                    val chunkPts = decInfo.presentationTimeUs + ((offset / (2L * channelCount)) * 1_000_000L / sampleRate)
                                    encoder.queueInputBuffer(encInIdx, 0, chunk, chunkPts, 0)
                                    offset += chunk
                                    lastProgressWallMs = System.currentTimeMillis()
                                } else {
                                    drainEncoder(false)
                                }
                            }
                            if (durationUs > 0L) {
                                onProgress((decInfo.presentationTimeUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f))
                            }
                        }

                        decoder.releaseOutputBuffer(decOutIdx, false)
                        if (isDecEos) {
                            decoderDone = true
                            val eosIdx = encoder.dequeueInputBuffer(4000L)
                            if (eosIdx >= 0) {
                                encoder.queueInputBuffer(eosIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                        }
                    }
                }

                drainEncoder(decoderDone)
            }

            if (muxerStarted) {
                muxer.stop()
            } else {
                return Result.failure(IllegalStateException("Muxer did not start"))
            }
            onProgress(1f)
            Result.success(outputM4aFile)
        } catch (e: Throwable) {
            runCatching { if (outputM4aFile.exists()) outputM4aFile.delete() }
            Result.failure(e)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Merges video and optional separate audio, applying Peak-Safe Original Loud Sound boost
     * to the audio track while preserving the 4K/8K 120FPS/HDR video track 100% losslessly.
     */
    fun enhanceAudioAndMux(
        videoFile: File,
        separateAudioFile: File? = null,
        outputFile: File,
        loudSoundBoost: Boolean = true,
        linearGain: Float = 1.88f,
        tempBoostedAudioFile: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (Float) -> Unit = {}
    ): Result<File> {
        val audioSource = if (separateAudioFile != null && separateAudioFile.exists() && separateAudioFile.length() > 0L) {
            separateAudioFile
        } else {
            videoFile
        }

        if (loudSoundBoost && hasAudioTrack(audioSource)) {
            val boostResult = transcodeBoostedAudioToM4a(
                sourceAudioFile = audioSource,
                outputM4aFile = tempBoostedAudioFile,
                linearGain = linearGain,
                isCancelled = isCancelled,
                onProgress = { frac -> onProgress(frac * 0.65f) }
            )
            if (boostResult.isSuccess && tempBoostedAudioFile.exists() && tempBoostedAudioFile.length() > 0L) {
                val muxRes = mergeVideoAndAudio(
                    videoFile = videoFile,
                    audioFile = tempBoostedAudioFile,
                    outputFile = outputFile,
                    onProgress = { frac -> onProgress(0.65f + frac * 0.35f) }
                )
                if (muxRes.isSuccess) return muxRes
            }
        }

        // Fallback: lossless merge if separateAudioFile provided, otherwise lossless videoFile pass-through
        return if (separateAudioFile != null && separateAudioFile.exists() && separateAudioFile.length() > 0L) {
            mergeVideoAndAudio(videoFile, separateAudioFile, outputFile, onProgress)
        } else {
            videoFile.copyTo(outputFile, overwrite = true)
            onProgress(1f)
            Result.success(outputFile)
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
