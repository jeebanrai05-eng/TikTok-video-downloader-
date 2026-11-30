package com.example.data.model

import com.example.data.engine.ResolutionTier
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class TikWmResponse(
    @param:Json(name = "code") val code: Int? = null,
    @param:Json(name = "msg") val msg: String? = null,
    @param:Json(name = "data") val data: TikWmData? = null
)

@JsonClass(generateAdapter = true)
data class TikWmData(
    @param:Json(name = "id") val id: String? = null,
    @param:Json(name = "title") val title: String? = null,
    @param:Json(name = "cover") val cover: String? = null,
    @param:Json(name = "play") val play: String? = null,
    @param:Json(name = "hdplay") val hdplay: String? = null,
    @param:Json(name = "wmplay") val wmplay: String? = null,
    @param:Json(name = "size") val size: Long? = null,
    @param:Json(name = "hd_size") val hdSize: Long? = null,
    @param:Json(name = "music") val music: String? = null,
    @param:Json(name = "music_info") val musicInfo: TikWmMusicInfo? = null,
    @param:Json(name = "play_count") val playCount: Long? = null,
    @param:Json(name = "digg_count") val diggCount: Long? = null,
    @param:Json(name = "comment_count") val commentCount: Long? = null,
    @param:Json(name = "share_count") val shareCount: Long? = null,
    @param:Json(name = "duration") val duration: Int? = null,
    @param:Json(name = "author") val author: TikWmAuthor? = null,
    @param:Json(name = "images") val images: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class TikWmAuthor(
    @param:Json(name = "id") val id: String? = null,
    @param:Json(name = "unique_id") val uniqueId: String? = null,
    @param:Json(name = "nickname") val nickname: String? = null,
    @param:Json(name = "avatar") val avatar: String? = null
)

@JsonClass(generateAdapter = true)
data class TikWmMusicInfo(
    @param:Json(name = "title") val title: String? = null,
    @param:Json(name = "author") val author: String? = null,
    @param:Json(name = "play") val play: String? = null
)

enum class DownloadQuality(val label: String, val badge: String, val description: String) {
    ULTRA_8K_120FPS("8K 120FPS Ultra (4320p)", "8K 4320p", "Genuine source 8K stream preserving original FPS & bitrate"),
    HDR_ULTRA("4K 120FPS Ultra (2160p)", "4K 120FPS", "Genuine 4K / up to 120FPS & HDR+ source stream without watermark"),
    QHD_2K("2K 120FPS QHD (1440p)", "2K 1440p", "High-density 1440p source stream preserving smooth FPS"),
    HD_STANDARD("1080p Full HD", "1080p FHD", "Clean watermark-free Full HD source stream"),
    NORMAL_720P("720p HD", "720p HD", "Balanced HD quality & fast CDN download"),
    LOW_480P("480p Compact", "480p SD", "Lightweight file size for quick sharing"),
    AUDIO_ONLY("Original Sound", "320 kbps MP3", "Extract clean original TikTok soundtrack"),
    AUDIO_HIGH_SOUND("Original Loud Sound", "Loud +6dB", "Peak-safe boosted original sound without clipping"),
    AUDIO_VFX_SOUND("VFX & Dialogue", "Clean Vocal", "Voiceover and sound-effect ready soundtrack"),
    COVER_IMAGE("HD Cover", "JPG Poster", "Save original full-resolution TikTok cover poster"),
    PHOTO_SLIDE_ULTRA("Photo Slide Ultra", "HD / Original Photo", "Download TikTok photo carousel in full original resolution")
}

data class VideoStreamOption(
    val quality: DownloadQuality,
    val tier: ResolutionTier,
    val label: String,
    val badge: String,
    val description: String,
    val videoUrl: String,
    val separateAudioUrl: String = "",
    val sizeBytes: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val bitrateBps: Long = 0L,
    val codec: String = "",
    val isHdr: Boolean = false,
    val isOriginalSource: Boolean = false,
    val isGenuine8k: Boolean = false,
    val supportsByteRanges: Boolean = false
) {
    val techSpecSummary: String
        get() = buildList {
            if (width > 0 && height > 0) add("${width}×${height}")
            if (fps > 0) add("${fps}FPS")
            if (isHdr) add("HDR")
            if (codec.isNotBlank()) add(codec)
            if (bitrateBps > 0L) add("${(bitrateBps / 1000L)} kbps")
        }.joinToString(" • ")
}

data class VideoMetadata(
    val id: String,
    val title: String,
    val authorNickname: String,
    val authorUsername: String,
    val authorAvatar: String,
    val coverUrl: String,
    val durationSeconds: Int,
    val playCount: Long,
    val likeCount: Long,
    val commentCount: Long,
    val shareCount: Long,
    val ultra8kUrl: String = "",
    val ultra8kSize: Long = 0L,
    val ultraHdrUrl: String = "",
    val ultraHdrSize: Long = 0L,
    val qhd2kUrl: String = "",
    val qhd2kSize: Long = 0L,
    val standardHdUrl: String = "",
    val standardHdSize: Long = 0L,
    val normal720pUrl: String = "",
    val normal720pSize: Long = 0L,
    val low480pUrl: String = "",
    val low480pSize: Long = 0L,
    val audioUrl: String = "",
    val musicTitle: String = "",
    val musicAuthor: String = "",
    val originalTikTokUrl: String,
    val images: List<String> = emptyList(),
    val streamOptions: List<VideoStreamOption> = emptyList(),
    val maxDetectedResolution: String = "Original",
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val sourceFps: Int = 0,
    val sourceCodec: String = "",
    val sourceBitrateBps: Long = 0L,
    val hasGenuine8k: Boolean = false,
    val hasGenuine4k: Boolean = false,
    val hasHdr: Boolean = false,
    val requiresAudioMuxing: Boolean = false
) {
    val isPhotoSlide: Boolean get() = images.isNotEmpty()

    val bestStreamOption: VideoStreamOption?
        get() = streamOptions.firstOrNull { it.isOriginalSource } ?: streamOptions.firstOrNull()

    val bestVideoUrl: String
        get() = bestStreamOption?.videoUrl
            ?: ultra8kUrl.ifBlank { ultraHdrUrl }.ifBlank { qhd2kUrl }.ifBlank { standardHdUrl }.ifBlank { normal720pUrl }.ifBlank { low480pUrl }

    val availableQualities: List<DownloadQuality>
        get() {
            if (isPhotoSlide && streamOptions.isEmpty() && standardHdUrl.isBlank() && ultraHdrUrl.isBlank()) {
                return buildList {
                    add(DownloadQuality.PHOTO_SLIDE_ULTRA)
                    if (audioUrl.isNotBlank()) add(DownloadQuality.AUDIO_ONLY)
                }
            }
            if (streamOptions.isNotEmpty()) {
                val mapped = streamOptions.map { it.quality }.distinct().toMutableList()
                if (isPhotoSlide && !mapped.contains(DownloadQuality.PHOTO_SLIDE_ULTRA)) {
                    mapped.add(0, DownloadQuality.PHOTO_SLIDE_ULTRA)
                }
                return mapped
            }
            val list = mutableListOf<DownloadQuality>()
            if (hasGenuine8k && ultra8kUrl.isNotBlank()) list.add(DownloadQuality.ULTRA_8K_120FPS)
            if (ultraHdrUrl.isNotBlank()) list.add(DownloadQuality.HDR_ULTRA)
            if (qhd2kUrl.isNotBlank()) list.add(DownloadQuality.QHD_2K)
            if (standardHdUrl.isNotBlank()) list.add(DownloadQuality.HD_STANDARD)
            if (normal720pUrl.isNotBlank()) list.add(DownloadQuality.NORMAL_720P)
            if (low480pUrl.isNotBlank()) list.add(DownloadQuality.LOW_480P)
            if (isPhotoSlide) list.add(0, DownloadQuality.PHOTO_SLIDE_ULTRA)
            if (list.isEmpty() && coverUrl.isNotBlank()) list.add(DownloadQuality.COVER_IMAGE)
            return list
        }

    fun resolveOption(quality: DownloadQuality): VideoStreamOption? {
        return streamOptions.firstOrNull { it.quality == quality }
    }
}

sealed interface ExtractionState {
    object Idle : ExtractionState
    data class Analyzing(val step: String, val progressFraction: Float) : ExtractionState
    data class Success(val metadata: VideoMetadata) : ExtractionState
    data class Error(val message: String) : ExtractionState
}

enum class DownloadStatus {
    CONNECTING,
    DOWNLOADING,
    PAUSED,
    RETRYING,
    MERGING,
    COMPLETED,
    FAILED
}

data class ActiveDownload(
    val videoId: String,
    val title: String,
    val quality: DownloadQuality,
    val progress: Float,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Int,
    val localFilePath: String? = null,
    val mediaStoreUri: String? = null,
    val isCompleted: Boolean = false,
    val errorMessage: String? = null,
    val status: DownloadStatus = DownloadStatus.DOWNLOADING,
    val activeConnections: Int = 1,
    val retryCount: Int = 0,
    val statusMessage: String = "Connecting to CDN...",
    val qualitySpecLabel: String = "",
    val fps: Int = 0,
    val codecLabel: String = "",
    val loudSoundApplied: Boolean = true
) {
    val isPaused: Boolean get() = status == DownloadStatus.PAUSED
    val isFailed: Boolean get() = status == DownloadStatus.FAILED || !errorMessage.isNullOrBlank()
}
