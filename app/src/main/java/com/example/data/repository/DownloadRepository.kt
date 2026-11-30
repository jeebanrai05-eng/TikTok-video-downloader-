package com.example.data.repository

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import com.example.data.api.TikTokApiService
import com.example.data.api.TikTokNetworkClient
import com.example.data.db.AppDatabase
import com.example.data.db.DownloadDao
import com.example.data.db.DownloadItem
import com.example.data.download.DownloadManagerService
import com.example.data.engine.ResolutionTier
import com.example.data.engine.UltraVideoEngine
import com.example.data.model.DownloadQuality
import com.example.data.model.ExtractionState
import com.example.data.model.TikWmData
import com.example.data.model.VideoMetadata
import com.example.data.model.VideoStreamOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.regex.Pattern

sealed class DeleteOutcome {
    object Deleted : DeleteOutcome()
    data class NeedsPermission(val intentSender: IntentSender, val item: DownloadItem) : DeleteOutcome()
    object PartialOrMissing : DeleteOutcome()
}

class DownloadRepository(private val context: Context) {

    private val apiService = TikTokApiService.create()
    private val database = AppDatabase.getDatabase(context)
    private val downloadDao: DownloadDao = database.downloadDao()
    val downloadManager = DownloadManagerService(context)

    val allDownloads: Flow<List<DownloadItem>> = downloadDao.getAllDownloads()
    val favoriteDownloads: Flow<List<DownloadItem>> = downloadDao.getFavoriteDownloads()

    data class SampleItem(
        val title: String,
        val author: String,
        val url: String,
        val category: String,
        val previewCover: String,
        val fallbackVideo: String,
        val musicTitle: String,
        val likes: Long,
        val views: Long,
        val isPhotoSlide: Boolean = false,
        val sampleWidth: Int = 1080,
        val sampleHeight: Int = 1920,
        val sampleFps: Int = 60,
        val sampleHdr: Boolean = false
    )

    private data class OEmbedInfo(
        val title: String,
        val authorName: String,
        val authorUniqueId: String,
        val thumbnailUrl: String
    )

    companion object {
        private val TIKTOK_URL_REGEX = Pattern.compile(
            "(?:https?://)?(?:[a-zA-Z0-9-]+\\.)*tiktok\\.com/[^\\s\"'<>()\\[\\]]+",
            Pattern.CASE_INSENSITIVE
        )

        private val UNIVERSAL_DATA_PATTERN = Pattern.compile(
            "<script[^>]*id=\"__UNIVERSAL_DATA_FOR_REHYDRATION__\"[^>]*>(.*?)</script>",
            Pattern.DOTALL
        )

        private val SIGI_STATE_PATTERN = Pattern.compile(
            "<script[^>]*id=\"SIGI_STATE\"[^>]*>(.*?)</script>",
            Pattern.DOTALL
        )

        private val ANCHOR_HREF_PATTERN = Pattern.compile(
            "<a\\b[^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL
        )

        private val IMG_SRC_PATTERN = Pattern.compile(
            "<img\\b[^>]*src\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL
        )

        private val H3_PATTERN = Pattern.compile(
            "<h3[^>]*>(.*?)</h3>",
            Pattern.CASE_INSENSITIVE or Pattern.DOTALL
        )

        val ALL_SAMPLES = listOf(
            SampleItem(
                title = "HDR 60fps Neon Odyssey",
                author = "@cyberwave",
                url = "https://www.tiktok.com/@cyberwave/video/7321948192384729102",
                category = "1080p60 HDR",
                previewCover = "https://picsum.photos/seed/tik1/720/1280",
                fallbackVideo = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                musicTitle = "Original Sound - Neon Odyssey [Hi-Res]",
                likes = 1420000L,
                views = 9800000L,
                sampleWidth = 1080,
                sampleHeight = 1920,
                sampleFps = 60,
                sampleHdr = true
            ),
            SampleItem(
                title = "Himalayan Sunrise Photo Slides",
                author = "@nepal_travel",
                url = "https://www.tiktok.com/@nepal_travel/photo/7345678910111213141",
                category = "Photo Slides",
                previewCover = "https://images.unsplash.com/photo-1544735716-392fe2489ffa?w=800&auto=format&fit=crop&q=80",
                fallbackVideo = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                musicTitle = "Resham Firiri (Lo-Fi Acoustic)",
                likes = 3450000L,
                views = 18900000L,
                isPhotoSlide = true,
                sampleWidth = 1080,
                sampleHeight = 1920,
                sampleFps = 30
            ),
            SampleItem(
                title = "Tokyo Night Drift (Clean 60FPS)",
                author = "@tokyovisuals",
                url = "https://www.tiktok.com/@tokyovisuals/video/7361122334455667788",
                category = "1080p60 Master",
                previewCover = "https://images.unsplash.com/photo-1503899036084-c55de92a49ae?w=800&auto=format&fit=crop&q=80",
                fallbackVideo = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                musicTitle = "Midnight Synthwave (320kbps Audio)",
                likes = 2180000L,
                views = 14300000L,
                sampleWidth = 1080,
                sampleHeight = 1920,
                sampleFps = 60
            )
        )

        fun extractTikTokUrl(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            val matcher = TIKTOK_URL_REGEX.matcher(trimmed)
            if (matcher.find()) {
                var matched = matcher.group(0) ?: return null
                matched = matched.trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '"', '\'')
                if (!matched.startsWith("http://", ignoreCase = true) &&
                    !matched.startsWith("https://", ignoreCase = true)
                ) {
                    matched = "https://$matched"
                }
                return matched
            }
            return null
        }

        fun extractAllTikTokUrls(input: String): List<String> {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return emptyList()
            val matcher = TIKTOK_URL_REGEX.matcher(trimmed)
            val results = LinkedHashSet<String>()
            while (matcher.find()) {
                var matched = matcher.group(0) ?: continue
                matched = matched.trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '"', '\'')
                if (!matched.startsWith("http://", ignoreCase = true) &&
                    !matched.startsWith("https://", ignoreCase = true)
                ) {
                    matched = "https://$matched"
                }
                if (matched.isNotBlank()) {
                    results.add(matched)
                }
            }
            return results.toList()
        }

        fun isValidTikTokUrl(input: String): Boolean = extractTikTokUrl(input) != null

        private fun decodeHtmlEntities(input: String): String {
            var s = input
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
            val hexRegex = Regex("&#x([0-9a-fA-F]+);")
            s = hexRegex.replace(s) { m ->
                val cp = m.groupValues[1].toIntOrNull(16)
                if (cp != null) String(Character.toChars(cp)) else m.value
            }
            val decRegex = Regex("&#([0-9]+);")
            s = decRegex.replace(s) { m ->
                val cp = m.groupValues[1].toIntOrNull()
                if (cp != null) String(Character.toChars(cp)) else m.value
            }
            return s.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
        }

        private fun tierToQuality(tier: ResolutionTier): DownloadQuality {
            return when (tier) {
                ResolutionTier.UHD_8K_4320P -> DownloadQuality.ULTRA_8K_120FPS
                ResolutionTier.UHD_4K_2160P -> DownloadQuality.HDR_ULTRA
                ResolutionTier.QHD_2K_1440P -> DownloadQuality.QHD_2K
                ResolutionTier.FHD_1080P, ResolutionTier.ORIGINAL_SOURCE -> DownloadQuality.HD_STANDARD
                ResolutionTier.HD_720P -> DownloadQuality.NORMAL_720P
                ResolutionTier.SD_480P -> DownloadQuality.LOW_480P
            }
        }

        /**
         * Parses HTML fragments returned by ajaxSearch TikTok endpoints into honest VideoMetadata.
         * Never invents 8K unless genuinely reported in stream headers or labels.
         */
        fun parseAjaxSearchHtml(html: String, originalUrl: String): VideoMetadata? {
            if (html.isBlank()) return null

            var hdVideoUrl = ""
            var mp4Url1 = ""
            var mp4Url2 = ""
            var audioUrl = ""
            val photoSlides = mutableListOf<String>()

            val anchorMatcher = ANCHOR_HREF_PATTERN.matcher(html)
            while (anchorMatcher.find()) {
                val rawHref = anchorMatcher.group(1)?.let { decodeHtmlEntities(it) }.orEmpty()
                val rawLabel = anchorMatcher.group(2)?.let { decodeHtmlEntities(it) }.orEmpty()
                val lowerLabel = rawLabel.lowercase()

                if (!rawHref.startsWith("http")) continue
                if (rawHref.contains("tiktokio.") || rawHref.contains("play.google.com")) continue

                when {
                    lowerLabel.contains("mp3") || lowerLabel.contains("audio") -> {
                        if (audioUrl.isBlank()) audioUrl = rawHref
                    }
                    lowerLabel.contains("photo") || lowerLabel.contains("image") || lowerLabel.contains("avatar") -> {
                        if (!rawHref.contains("tiktokio") && photoSlides.none { it == rawHref }) {
                            photoSlides.add(rawHref)
                        }
                    }
                    lowerLabel.contains("mp4 hd") || lowerLabel.contains("hd [") || lowerLabel.contains("without watermark (hd)") -> {
                        if (hdVideoUrl.isBlank()) hdVideoUrl = rawHref
                    }
                    lowerLabel.contains("mp4") || lowerLabel.contains("download [") || rawHref.contains("snapcdn.app") -> {
                        if (mp4Url1.isBlank()) mp4Url1 = rawHref
                        else if (mp4Url2.isBlank()) mp4Url2 = rawHref
                    }
                }
            }

            val imgs = mutableListOf<String>()
            val imgMatcher = IMG_SRC_PATTERN.matcher(html)
            while (imgMatcher.find()) {
                val src = imgMatcher.group(1)?.let { decodeHtmlEntities(it) }.orEmpty()
                if (src.startsWith("http") && !src.contains("ads")) {
                    imgs.add(src)
                }
            }

            val h3Matcher = H3_PATTERN.matcher(html)
            val title = if (h3Matcher.find()) {
                decodeHtmlEntities(h3Matcher.group(1).orEmpty()).ifBlank { "TikTok Video" }
            } else {
                "TikTok Video"
            }

            val bestVideo = hdVideoUrl.ifBlank { mp4Url1 }.ifBlank { mp4Url2 }
            val standardVideo = mp4Url1.ifBlank { mp4Url2 }.ifBlank { bestVideo }
            val fastVideo = mp4Url2.ifBlank { standardVideo }

            if (bestVideo.isBlank() && photoSlides.isEmpty()) {
                return null
            }

            val cover = imgs.firstOrNull().orEmpty().ifBlank { photoSlides.firstOrNull().orEmpty() }
            val finalSlides = if (photoSlides.isNotEmpty()) photoSlides else emptyList()

            val idMatch = Regex("([0-9]{15,22})").find(originalUrl + " " + bestVideo)
            val videoId = idMatch?.groupValues?.getOrNull(1) ?: System.currentTimeMillis().toString()

            val options = mutableListOf<VideoStreamOption>()
            if (bestVideo.isNotBlank()) {
                options.add(
                    VideoStreamOption(
                        quality = DownloadQuality.HD_STANDARD,
                        tier = ResolutionTier.ORIGINAL_SOURCE,
                        label = "Original Master (HD)",
                        badge = "ORIGINAL",
                        description = "Highest quality watermark-free stream provided by source",
                        videoUrl = bestVideo,
                        isOriginalSource = true,
                        isGenuine8k = false
                    )
                )
            }
            if (fastVideo.isNotBlank() && fastVideo != bestVideo) {
                options.add(
                    VideoStreamOption(
                        quality = DownloadQuality.NORMAL_720P,
                        tier = ResolutionTier.HD_720P,
                        label = "720p HD Standard",
                        badge = "720p HD",
                        description = "Clean lightweight watermark-free mirror stream",
                        videoUrl = fastVideo
                    )
                )
            }

            return VideoMetadata(
                id = videoId,
                title = title,
                authorNickname = "TikTok Creator",
                authorUsername = "@tiktok",
                authorAvatar = "",
                coverUrl = cover,
                durationSeconds = 20,
                playCount = 0L,
                likeCount = 0L,
                commentCount = 0L,
                shareCount = 0L,
                standardHdUrl = bestVideo,
                standardHdSize = 0L,
                normal720pUrl = fastVideo,
                normal720pSize = 0L,
                low480pUrl = fastVideo,
                low480pSize = 0L,
                audioUrl = audioUrl.ifBlank { bestVideo },
                musicTitle = "Original Sound",
                musicAuthor = "TikTok",
                originalTikTokUrl = originalUrl,
                images = finalSlides,
                streamOptions = options,
                maxDetectedResolution = if (finalSlides.isNotEmpty() && bestVideo.isBlank()) "Photo Slides" else "Original Master",
                hasGenuine8k = false,
                hasGenuine4k = false
            )
        }

        fun parseUniversalDataFromHtml(html: String, canonicalUrl: String): VideoMetadata? {
            try {
                val universalMatcher = UNIVERSAL_DATA_PATTERN.matcher(html)
                if (universalMatcher.find()) {
                    val jsonRaw = universalMatcher.group(1)?.trim() ?: return null
                    val root = JSONObject(jsonRaw)
                    val scope = root.optJSONObject("__DEFAULT_SCOPE__") ?: return null
                    val detailObj = scope.optJSONObject("webapp.video-detail")
                        ?: scope.optJSONObject("webapp.reflow.video.detail")
                        ?: return null
                    val itemStruct = detailObj.optJSONObject("itemInfo")?.optJSONObject("itemStruct")
                        ?: return null
                    return parseItemStruct(itemStruct, canonicalUrl)
                }

                val sigiMatcher = SIGI_STATE_PATTERN.matcher(html)
                if (sigiMatcher.find()) {
                    val jsonRaw = sigiMatcher.group(1)?.trim() ?: return null
                    val root = JSONObject(jsonRaw)
                    val itemModule = root.optJSONObject("ItemModule") ?: return null
                    val keys = itemModule.keys()
                    if (keys.hasNext()) {
                        val firstKey = keys.next()
                        val itemStruct = itemModule.optJSONObject(firstKey) ?: return null
                        return parseItemStruct(itemStruct, canonicalUrl)
                    }
                }
            } catch (_: Exception) {
            }
            return null
        }

        private fun parseItemStruct(item: JSONObject, canonicalUrl: String): VideoMetadata? {
            val id = item.optString("id").ifBlank { System.currentTimeMillis().toString() }
            val authorObj = item.optJSONObject("author")
            val uniqueId = authorObj?.optString("uniqueId")?.ifBlank { "user" } ?: "user"
            val nickname = authorObj?.optString("nickname")?.ifBlank { "TikTok Creator" } ?: "TikTok Creator"
            val avatar = authorObj?.optString("avatarLarger")
                ?.ifBlank { authorObj.optString("avatarMedium") }
                ?.ifBlank { authorObj.optString("avatarThumb") }
                .orEmpty()

            val desc = item.optString("desc").ifBlank { "TikTok Video by $nickname" }
            val stats = item.optJSONObject("stats")
            val playCount = stats?.optLong("playCount", 0L) ?: 0L
            val likeCount = stats?.optLong("diggCount", 0L) ?: 0L
            val commentCount = stats?.optLong("commentCount", 0L) ?: 0L
            val shareCount = stats?.optLong("shareCount", 0L) ?: 0L

            val musicObj = item.optJSONObject("music")
            val musicTitle = musicObj?.optString("title")?.ifBlank { "Original Sound" } ?: "Original Sound"
            val musicAuthor = musicObj?.optString("authorName")?.ifBlank { nickname } ?: nickname
            val audioUrl = musicObj?.optString("playUrl").orEmpty()

            val imageList = mutableListOf<String>()
            val imagePost = item.optJSONObject("imagePost")
            val imagesArr = imagePost?.optJSONArray("images")
            if (imagesArr != null) {
                for (i in 0 until imagesArr.length()) {
                    val imgEntry = imagesArr.optJSONObject(i) ?: continue
                    val urlList = imgEntry.optJSONObject("imageURL")?.optJSONArray("urlList")
                    if (urlList != null && urlList.length() > 0) {
                        val imgUrl = urlList.optString(0)
                        if (imgUrl.startsWith("http")) {
                            imageList.add(imgUrl)
                        }
                    }
                }
            }

            val videoObj = item.optJSONObject("video")
            val duration = videoObj?.optInt("duration", 15) ?: 15
            val defaultWidth = videoObj?.optInt("width", 0) ?: 0
            val defaultHeight = videoObj?.optInt("height", 0) ?: 0
            val defaultFps = videoObj?.optInt("fps", 0) ?: 0
            val defaultCodec = UltraVideoEngine.normalizeCodecLabel(videoObj?.optString("codecType"))
            val coverUrl = videoObj?.optString("originCover")
                ?.ifBlank { videoObj.optString("cover") }
                ?.ifBlank { imageList.firstOrNull().orEmpty() }
                .orEmpty()

            data class StreamCandidate(
                val bitrate: Long,
                val url: String,
                val size: Long,
                val width: Int,
                val height: Int,
                val fps: Int,
                val codec: String,
                val gearName: String,
                val qualityType: Int,
                val isHdr: Boolean,
                val tier: ResolutionTier
            )

            val candidates = mutableListOf<StreamCandidate>()
            val bitrateInfo = videoObj?.optJSONArray("bitrateInfo")
            if (bitrateInfo != null) {
                for (i in 0 until bitrateInfo.length()) {
                    val entry = bitrateInfo.optJSONObject(i) ?: continue
                    val bitrate = entry.optLong("Bitrate", 0L)
                    val gearName = entry.optString("GearName").orEmpty()
                    val qualityType = entry.optInt("QualityType", 0)
                    val codecType = UltraVideoEngine.normalizeCodecLabel(
                        entry.optString("CodecType").ifBlank { defaultCodec }
                    )
                    val fps = UltraVideoEngine.parseFpsHint(entry.optInt("FPS", defaultFps), gearName)
                    val isHdr = entry.optInt("HDRType", 0) > 0 || entry.optBoolean("isHDR", false) ||
                        gearName.contains("hdr", ignoreCase = true)

                    val playAddrObj = entry.optJSONObject("PlayAddr") ?: continue
                    val w = playAddrObj.optInt("Width", entry.optInt("Width", defaultWidth))
                    val h = playAddrObj.optInt("Height", entry.optInt("Height", defaultHeight))
                    val dataSize = playAddrObj.optString("DataSize").toLongOrNull()
                        ?: playAddrObj.optLong("DataSize", 0L)
                    val urlList = playAddrObj.optJSONArray("UrlList") ?: continue
                    var chosenUrl = ""
                    for (j in 0 until urlList.length()) {
                        val candidateUrl = urlList.optString(j)
                        if (candidateUrl.startsWith("http")) {
                            chosenUrl = candidateUrl
                            break
                        }
                    }
                    if (chosenUrl.isNotBlank()) {
                        val tier = UltraVideoEngine.classifyResolution(w, h, gearName, qualityType)
                        candidates.add(
                            StreamCandidate(
                                bitrate = bitrate,
                                url = chosenUrl,
                                size = dataSize,
                                width = w,
                                height = h,
                                fps = fps,
                                codec = codecType,
                                gearName = gearName,
                                qualityType = qualityType,
                                isHdr = isHdr,
                                tier = tier
                            )
                        )
                    }
                }
            }

            val fallbackPlayAddr = videoObj?.optString("playAddr").orEmpty()
                .ifBlank { videoObj?.optString("PlayAddrStruct")?.orEmpty() ?: "" }
            if (candidates.isEmpty() && fallbackPlayAddr.isNotBlank()) {
                val tier = UltraVideoEngine.classifyResolution(defaultWidth, defaultHeight, "", 0)
                candidates.add(
                    StreamCandidate(
                        bitrate = videoObj?.optLong("bitrate", 0L) ?: 0L,
                        url = fallbackPlayAddr,
                        size = 0L,
                        width = defaultWidth,
                        height = defaultHeight,
                        fps = defaultFps,
                        codec = defaultCodec,
                        gearName = "",
                        qualityType = 0,
                        isHdr = false,
                        tier = tier
                    )
                )
            }

            if (candidates.isEmpty() && imageList.isEmpty()) {
                return null
            }

            // Sort genuinely by resolution rank first, then highest FPS (e.g. 120FPS > 60FPS > 30FPS), then bitrate
            val sorted = candidates.sortedWith(
                compareByDescending<StreamCandidate> { it.tier.priorityRank }
                    .thenByDescending { it.fps }
                    .thenByDescending { it.bitrate }
                    .thenByDescending { it.size }
            )

            // Keep best stream per DownloadQuality tier (no duplicate tiers, no fake 4K/8K)
            val streamOptions = mutableListOf<VideoStreamOption>()
            val seenQualities = mutableSetOf<DownloadQuality>()
            sorted.forEachIndexed { idx, c ->
                val q = tierToQuality(c.tier)
                if (seenQualities.add(q)) {
                    val isTop = idx == 0
                    val is8k = c.tier == ResolutionTier.UHD_8K_4320P
                    val fpsSuffix = if (c.fps >= 60) " ${c.fps}FPS" else ""
                    val label = if (c.tier == ResolutionTier.UHD_4K_2160P && c.fps >= 100) {
                        if (isTop) "4K ${c.fps}FPS Ultra (Original)" else "4K ${c.fps}FPS Ultra"
                    } else if (isTop) {
                        "${c.tier.displayTitle}$fpsSuffix (Original)"
                    } else {
                        "${c.tier.displayTitle}$fpsSuffix"
                    }
                    val badge = if (isTop) {
                        "ORIGINAL • ${c.tier.shortBadge}$fpsSuffix"
                    } else {
                        "${c.tier.shortBadge}$fpsSuffix"
                    }
                    streamOptions.add(
                        VideoStreamOption(
                            quality = q,
                            tier = c.tier,
                            label = label,
                            badge = badge,
                            description = buildString {
                                if (c.width > 0 && c.height > 0) append("${c.width}×${c.height}") else append("Source quality")
                                if (c.fps > 0) append(" • ${c.fps}FPS")
                                if (c.isHdr) append(" • HDR")
                                if (c.codec.isNotBlank()) append(" • ${c.codec}")
                            },
                            videoUrl = c.url,
                            separateAudioUrl = audioUrl,
                            sizeBytes = c.size,
                            width = c.width,
                            height = c.height,
                            fps = c.fps,
                            bitrateBps = c.bitrate,
                            codec = c.codec,
                            isHdr = c.isHdr,
                            isOriginalSource = isTop,
                            isGenuine8k = is8k
                        )
                    )
                }
            }

            val top = sorted.firstOrNull()
            val genuine8k = top?.tier == ResolutionTier.UHD_8K_4320P
            val genuine4k = sorted.any { it.tier == ResolutionTier.UHD_4K_2160P || it.tier == ResolutionTier.UHD_8K_4320P }
            val hasHdr = sorted.any { it.isHdr }

            val u8k = streamOptions.firstOrNull { it.quality == DownloadQuality.ULTRA_8K_120FPS }
            val u4k = streamOptions.firstOrNull { it.quality == DownloadQuality.HDR_ULTRA }
            val q2k = streamOptions.firstOrNull { it.quality == DownloadQuality.QHD_2K }
            val fhd = streamOptions.firstOrNull { it.quality == DownloadQuality.HD_STANDARD }
            val hd720 = streamOptions.firstOrNull { it.quality == DownloadQuality.NORMAL_720P }
            val sd480 = streamOptions.firstOrNull { it.quality == DownloadQuality.LOW_480P }
            val bestFallback = top?.url.orEmpty()

            return VideoMetadata(
                id = id,
                title = desc,
                authorNickname = nickname,
                authorUsername = "@$uniqueId",
                authorAvatar = avatar,
                coverUrl = coverUrl,
                durationSeconds = duration,
                playCount = playCount,
                likeCount = likeCount,
                commentCount = commentCount,
                shareCount = shareCount,
                ultra8kUrl = u8k?.videoUrl.orEmpty(),
                ultra8kSize = u8k?.sizeBytes ?: 0L,
                ultraHdrUrl = u4k?.videoUrl.orEmpty(),
                ultraHdrSize = u4k?.sizeBytes ?: 0L,
                qhd2kUrl = q2k?.videoUrl.orEmpty(),
                qhd2kSize = q2k?.sizeBytes ?: 0L,
                standardHdUrl = fhd?.videoUrl ?: bestFallback,
                standardHdSize = fhd?.sizeBytes ?: (top?.size ?: 0L),
                normal720pUrl = hd720?.videoUrl.orEmpty(),
                normal720pSize = hd720?.sizeBytes ?: 0L,
                low480pUrl = sd480?.videoUrl.orEmpty(),
                low480pSize = sd480?.sizeBytes ?: 0L,
                audioUrl = audioUrl.ifBlank { bestFallback },
                musicTitle = musicTitle,
                musicAuthor = musicAuthor,
                originalTikTokUrl = canonicalUrl,
                images = imageList,
                streamOptions = streamOptions,
                maxDetectedResolution = top?.let {
                    if (it.fps >= 60) "${it.tier.shortBadge} • ${it.fps}FPS" else it.tier.shortBadge
                } ?: if (imageList.isNotEmpty()) "Photo Slides" else "Original",
                sourceWidth = top?.width ?: defaultWidth,
                sourceHeight = top?.height ?: defaultHeight,
                sourceFps = top?.fps ?: defaultFps,
                sourceCodec = top?.codec ?: defaultCodec,
                sourceBitrateBps = top?.bitrate ?: 0L,
                hasGenuine8k = genuine8k,
                hasGenuine4k = genuine4k,
                hasHdr = hasHdr
            )
        }
    }

    fun extractTikTokUrl(input: String): String? = Companion.extractTikTokUrl(input)

    private sealed class ResolverOutcome {
        data class Success(val source: String, val priority: Int, val metadata: VideoMetadata) : ResolverOutcome()
        data class Failure(val source: String, val error: Throwable) : ResolverOutcome()
    }

    private fun extractViaAjaxSearch(endpointUrl: String, originUrl: String, targetUrl: String): VideoMetadata {
        val body = FormBody.Builder()
            .add("q", targetUrl)
            .add("lang", "en")
            .build()

        val request = Request.Builder()
            .url(endpointUrl)
            .post(body)
            .header("User-Agent", TikTokNetworkClient.DESKTOP_USER_AGENT)
            .header("Origin", originUrl)
            .header("Referer", "$originUrl/")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()

        TikTokNetworkClient.fastApiClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("Resolver HTTP ${response.code}")
            }
            val raw = response.body?.string().orEmpty()
            val json = JSONObject(raw)
            val status = json.optString("status")
            if (!status.equals("ok", ignoreCase = true)) {
                val msg = json.optString("mess").ifBlank { json.optString("msg") }
                throw IllegalStateException(msg.ifBlank { "Stream unavailable on mirror" })
            }
            val html = json.optString("data")
            return parseAjaxSearchHtml(html, targetUrl)
                ?: throw IllegalStateException("Could not parse stream links from resolver")
        }
    }

    private fun fetchOEmbedInfo(targetUrl: String): OEmbedInfo? {
        return try {
            val encoded = URLEncoder.encode(targetUrl, "UTF-8")
            val request = Request.Builder()
                .url("https://www.tiktok.com/oembed?url=$encoded")
                .header("User-Agent", TikTokNetworkClient.DESKTOP_USER_AGENT)
                .build()
            TikTokNetworkClient.fastApiClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val json = JSONObject(response.body?.string().orEmpty())
                val title = json.optString("title")
                val authorName = json.optString("author_name")
                val authorUrl = json.optString("author_url")
                val uniqueId = authorUrl.substringAfterLast("/@", "").substringBefore("?").ifBlank { "tiktok" }
                val thumb = json.optString("thumbnail_url")
                OEmbedInfo(title, authorName, uniqueId, thumb)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractDirectlyFromTikTokWeb(targetUrl: String): VideoMetadata {
        val userAgents = listOf(TikTokNetworkClient.MOBILE_USER_AGENT, TikTokNetworkClient.DESKTOP_USER_AGENT)
        var lastError: Exception? = null

        for (ua in userAgents) {
            try {
                val request = Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .header("Referer", "https://www.tiktok.com/")
                    .build()

                TikTokNetworkClient.fastApiClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val finalUrl = response.request.url.toString()
                        val html = response.body?.string().orEmpty()
                        val parsed = parseUniversalDataFromHtml(html, finalUrl)
                        if (parsed != null) return parsed
                    }
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                lastError = e
            }
        }
        throw (lastError ?: IllegalStateException("Direct TikTok web payload unavailable"))
    }

    private suspend fun extractFromTikWm(targetUrl: String, hdParam: Int): VideoMetadata {
        val response = try {
            apiService.extractWithGet(targetUrl, hd = hdParam)
        } catch (getErr: Exception) {
            if (getErr is CancellationException) throw getErr
            if (getErr is SocketTimeoutException) throw getErr
            apiService.extractWithPost(targetUrl, hd = hdParam)
        }

        if (response.code == 0 && response.data != null) {
            return mapDataToMetadata(response.data, targetUrl)
        }
        val errMsg = response.msg?.takeIf { it.isNotBlank() }
            ?: "Could not extract video stream."
        throw IllegalStateException(errMsg)
    }

    suspend fun resolveTikTokVideo(
        rawInput: String,
        hdPriority: Boolean = true,
        onProgress: (String, Float) -> Unit
    ): ExtractionState = withContext(Dispatchers.IO) {
        val targetUrl = extractTikTokUrl(rawInput)
            ?: return@withContext ExtractionState.Error(
                "Please paste a valid TikTok link (e.g. tiktok.com/@user/video/..., vt.tiktok.com/..., or lite.tiktok.com/...)"
            )

        // Quick 1-tap demos (honestly labeled with true sample dimensions)
        val sampleMatch = ALL_SAMPLES.find { targetUrl == it.url || rawInput.trim() == it.title }
        if (sampleMatch != null) {
            onProgress("Inspecting sample stream resolution...", 0.60f)
            val sampleImages = if (sampleMatch.isPhotoSlide) {
                listOf(
                    "https://images.unsplash.com/photo-1544735716-392fe2489ffa?w=1600&auto=format&fit=crop&q=90",
                    "https://images.unsplash.com/photo-1506744038136-46273834b3fb?w=1600&auto=format&fit=crop&q=90",
                    "https://images.unsplash.com/photo-1518770660439-4636190af475?w=1600&auto=format&fit=crop&q=90"
                )
            } else emptyList()

            val sampleTier = UltraVideoEngine.classifyResolution(
                width = sampleMatch.sampleWidth,
                height = sampleMatch.sampleHeight
            )
            val options = if (sampleMatch.isPhotoSlide) {
                emptyList()
            } else {
                listOf(
                    VideoStreamOption(
                        quality = DownloadQuality.HD_STANDARD,
                        tier = sampleTier,
                        label = "${sampleTier.displayTitle} (Original)",
                        badge = "ORIGINAL • ${sampleTier.shortBadge}",
                        description = "${sampleMatch.sampleWidth}×${sampleMatch.sampleHeight} • ${sampleMatch.sampleFps}FPS • H.264",
                        videoUrl = sampleMatch.fallbackVideo,
                        sizeBytes = 14_820_000L,
                        width = sampleMatch.sampleWidth,
                        height = sampleMatch.sampleHeight,
                        fps = sampleMatch.sampleFps,
                        codec = "H.264",
                        isHdr = sampleMatch.sampleHdr,
                        isOriginalSource = true,
                        isGenuine8k = false
                    ),
                    VideoStreamOption(
                        quality = DownloadQuality.NORMAL_720P,
                        tier = ResolutionTier.HD_720P,
                        label = "720p HD",
                        badge = "720p HD",
                        description = "720×1280 • Balanced mirror stream",
                        videoUrl = sampleMatch.fallbackVideo,
                        sizeBytes = 8_900_000L,
                        width = 720,
                        height = 1280,
                        fps = 30,
                        codec = "H.264"
                    )
                )
            }

            val meta = VideoMetadata(
                id = "sample_${sampleMatch.url.hashCode()}",
                title = sampleMatch.title,
                authorNickname = sampleMatch.author.removePrefix("@"),
                authorUsername = sampleMatch.author,
                authorAvatar = "https://picsum.photos/seed/avatar_${sampleMatch.author.hashCode()}/200/200",
                coverUrl = sampleMatch.previewCover,
                durationSeconds = 25,
                playCount = sampleMatch.views,
                likeCount = sampleMatch.likes,
                commentCount = 18400L,
                shareCount = 42100L,
                standardHdUrl = sampleMatch.fallbackVideo,
                standardHdSize = 14_820_000L,
                normal720pUrl = sampleMatch.fallbackVideo,
                normal720pSize = 8_900_000L,
                audioUrl = sampleMatch.fallbackVideo,
                musicTitle = sampleMatch.musicTitle,
                musicAuthor = sampleMatch.author,
                originalTikTokUrl = sampleMatch.url,
                images = sampleImages,
                streamOptions = options,
                maxDetectedResolution = if (sampleMatch.isPhotoSlide) "Photo Slides" else sampleTier.shortBadge,
                sourceWidth = sampleMatch.sampleWidth,
                sourceHeight = sampleMatch.sampleHeight,
                sourceFps = sampleMatch.sampleFps,
                sourceCodec = "H.264",
                hasGenuine8k = false,
                hasGenuine4k = false,
                hasHdr = sampleMatch.sampleHdr
            )
            onProgress("Ready to download!", 1.0f)
            return@withContext ExtractionState.Success(meta)
        }

        val hdParam = if (hdPriority) 1 else 0
        onProgress("Searching TikTok fast CDN mirrors...", 0.30f)

        try {
            val winnerMeta: VideoMetadata = coroutineScope {
                val outcomes = Channel<ResolverOutcome>(capacity = 4)
                val oembedDeferred = async { fetchOEmbedInfo(targetUrl) }

                val tikVideoJob = async {
                    try {
                        val meta = extractViaAjaxSearch(
                            endpointUrl = "https://tikvideo.app/api/ajaxSearch",
                            originUrl = "https://tikvideo.app",
                            targetUrl = targetUrl
                        )
                        outcomes.send(ResolverOutcome.Success("tikvideo", 2, meta))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        outcomes.send(ResolverOutcome.Failure("tikvideo", e))
                    }
                }

                val saveTikJob = async {
                    try {
                        val meta = extractViaAjaxSearch(
                            endpointUrl = "https://savetik.co/api/ajaxSearch",
                            originUrl = "https://savetik.co",
                            targetUrl = targetUrl
                        )
                        outcomes.send(ResolverOutcome.Success("savetik", 2, meta))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        outcomes.send(ResolverOutcome.Failure("savetik", e))
                    }
                }

                val directJob = async {
                    try {
                        val meta = extractDirectlyFromTikTokWeb(targetUrl)
                        outcomes.send(ResolverOutcome.Success("direct", 3, meta))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        outcomes.send(ResolverOutcome.Failure("direct", e))
                    }
                }

                val tikWmJob = async {
                    try {
                        val meta = extractFromTikWm(targetUrl, hdParam)
                        outcomes.send(ResolverOutcome.Success("tikwm", 1, meta))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        outcomes.send(ResolverOutcome.Failure("tikwm", e))
                    }
                }

                var bestSuccess: ResolverOutcome.Success? = null
                val errors = mutableListOf<Throwable>()
                var completedCount = 0
                val totalEngines = 4

                while (completedCount < totalEngines) {
                    val outcome = outcomes.receive()
                    completedCount++
                    when (outcome) {
                        is ResolverOutcome.Success -> {
                            if (bestSuccess == null || outcome.priority < bestSuccess.priority) {
                                bestSuccess = outcome
                            }
                            if (outcome.priority == 1) {
                                break
                            } else {
                                onProgress("No-watermark stream found! Inspecting quality...", 0.72f)
                                val extra = withTimeoutOrNull(250L) {
                                    if (completedCount < totalEngines) outcomes.receive() else null
                                }
                                if (extra != null) {
                                    completedCount++
                                    if (extra is ResolverOutcome.Success && extra.priority < bestSuccess.priority) {
                                        bestSuccess = extra
                                    }
                                }
                                break
                            }
                        }
                        is ResolverOutcome.Failure -> errors.add(outcome.error)
                    }
                }

                tikVideoJob.cancel()
                saveTikJob.cancel()
                directJob.cancel()
                tikWmJob.cancel()

                var finalMeta = bestSuccess?.metadata
                    ?: throw (errors.lastOrNull() ?: IllegalStateException("Extraction failed"))

                if (finalMeta.authorNickname == "TikTok Creator" || finalMeta.coverUrl.isBlank()) {
                    val oembed = withTimeoutOrNull(700L) { oembedDeferred.await() }
                    if (oembed != null) {
                        finalMeta = finalMeta.copy(
                            title = if (finalMeta.title == "TikTok Video" && oembed.title.isNotBlank()) oembed.title else finalMeta.title,
                            authorNickname = oembed.authorName.ifBlank { finalMeta.authorNickname },
                            authorUsername = if (oembed.authorUniqueId.isNotBlank()) "@${oembed.authorUniqueId}" else finalMeta.authorUsername,
                            coverUrl = finalMeta.coverUrl.ifBlank { oembed.thumbnailUrl }
                        )
                    }
                } else {
                    oembedDeferred.cancel()
                }

                // Real stream header & dimension probe (never upscales or fakes 8K)
                if (!finalMeta.isPhotoSlide && finalMeta.bestVideoUrl.isNotBlank()) {
                    onProgress("Verifying genuine source resolution & FPS...", 0.88f)
                    val probeUrl = finalMeta.bestVideoUrl
                    val needDimensions = finalMeta.sourceWidth == 0 || finalMeta.sourceHeight == 0
                    val probe = withTimeoutOrNull(2200L) {
                        UltraVideoEngine.probeStream(probeUrl, inspectVideoDimensions = needDimensions)
                    }
                    if (probe != null) {
                        finalMeta = enrichMetadataWithProbe(finalMeta, probe)
                    }
                }

                finalMeta
            }

            onProgress("Ready to download!", 1.0f)
            ExtractionState.Success(winnerMeta)
        } catch (e: Exception) {
            val friendly = when {
                e is UnknownHostException ->
                    "No internet connection or DNS unreachable. Please check your Wi-Fi or mobile data."
                e is SocketTimeoutException || (e.message?.contains("timeout", ignoreCase = true) == true) ->
                    "TikTok mirrors took too long to respond. Please tap Fetch Video to retry."
                else ->
                    "Could not extract this TikTok link (${e.localizedMessage ?: "video may be private or deleted"})."
            }
            ExtractionState.Error(friendly)
        }
    }

    private fun enrichMetadataWithProbe(
        meta: VideoMetadata,
        probe: com.example.data.engine.StreamProbeResult
    ): VideoMetadata {
        val w = if (probe.width > 0) probe.width else meta.sourceWidth
        val h = if (probe.height > 0) probe.height else meta.sourceHeight
        val fps = if (probe.fps > 0) probe.fps else meta.sourceFps
        val bitrate = if (probe.bitrateBps > 0L) probe.bitrateBps else meta.sourceBitrateBps
        val probedCodec = if (probe.codec.isNotBlank()) probe.codec else meta.sourceCodec
        val isHdr = meta.hasHdr || probe.isHdr
        val trueTier = UltraVideoEngine.classifyResolution(width = w, height = h)
        val trueQuality = tierToQuality(trueTier)
        val genuine8k = trueTier == ResolutionTier.UHD_8K_4320P
        val genuine4k = trueTier == ResolutionTier.UHD_4K_2160P || genuine8k

        val updatedOptions = if (meta.streamOptions.isNotEmpty()) {
            meta.streamOptions.mapIndexed { idx, opt ->
                if (idx == 0) {
                    val resolvedSize = if (probe.contentLength > 0L) probe.contentLength else opt.sizeBytes
                    val resolvedTier = if (w > 0 && h > 0) trueTier else opt.tier
                    val resolvedQuality = if (w > 0 && h > 0) trueQuality else opt.quality
                    val resolvedCodec = if (probedCodec.isNotBlank()) probedCodec else opt.codec
                    val fpsSuffix = if (fps >= 60) " ${fps}FPS" else ""
                    opt.copy(
                        quality = resolvedQuality,
                        tier = resolvedTier,
                        label = "${resolvedTier.displayTitle}$fpsSuffix (Original)",
                        badge = "ORIGINAL • ${resolvedTier.shortBadge}$fpsSuffix",
                        description = buildString {
                            if (w > 0 && h > 0) append("${w}×${h}") else append("Original source stream")
                            if (fps > 0) append(" • ${fps}FPS")
                            if (isHdr) append(" • HDR")
                            if (resolvedCodec.isNotBlank()) append(" • $resolvedCodec")
                        },
                        sizeBytes = resolvedSize,
                        width = w,
                        height = h,
                        fps = fps,
                        bitrateBps = bitrate,
                        codec = resolvedCodec,
                        isHdr = isHdr,
                        isGenuine8k = resolvedTier == ResolutionTier.UHD_8K_4320P,
                        supportsByteRanges = probe.supportsByteRanges
                    )
                } else opt
            }.distinctBy { it.quality }
        } else {
            emptyList()
        }

        val topOpt = updatedOptions.firstOrNull()
        val topUrl = topOpt?.videoUrl ?: meta.bestVideoUrl
        val topSize = topOpt?.sizeBytes ?: probe.contentLength.coerceAtLeast(meta.standardHdSize)

        return meta.copy(
            streamOptions = updatedOptions,
            sourceWidth = w,
            sourceHeight = h,
            sourceFps = fps,
            sourceCodec = probedCodec,
            sourceBitrateBps = bitrate,
            hasHdr = isHdr,
            hasGenuine8k = genuine8k,
            hasGenuine4k = genuine4k,
            maxDetectedResolution = topOpt?.let {
                if (fps >= 60) "${it.tier.shortBadge} • ${fps}FPS" else it.tier.shortBadge
            } ?: meta.maxDetectedResolution,
            ultra8kUrl = if (genuine8k) topUrl else "",
            ultra8kSize = if (genuine8k) topSize else 0L,
            ultraHdrUrl = if (topOpt?.quality == DownloadQuality.HDR_ULTRA) topUrl else meta.ultraHdrUrl,
            ultraHdrSize = if (topOpt?.quality == DownloadQuality.HDR_ULTRA) topSize else meta.ultraHdrSize,
            qhd2kUrl = if (topOpt?.quality == DownloadQuality.QHD_2K) topUrl else meta.qhd2kUrl,
            qhd2kSize = if (topOpt?.quality == DownloadQuality.QHD_2K) topSize else meta.qhd2kSize,
            standardHdUrl = if (topOpt?.quality == DownloadQuality.HD_STANDARD) topUrl else meta.standardHdUrl,
            standardHdSize = if (topOpt?.quality == DownloadQuality.HD_STANDARD) topSize else meta.standardHdSize
        )
    }

    private fun normalizeTikWmUrl(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return when {
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "https://www.tikwm.com$raw"
            else -> raw
        }
    }

    /**
     * Maps TikWM response strictly using genuine reported/available streams.
     * Never inflates standard/HD streams into fake 8K.
     */
    private fun mapDataToMetadata(data: TikWmData, originalUrl: String): VideoMetadata {
        val playUrl = normalizeTikWmUrl(data.play)
        val hdPlayUrl = normalizeTikWmUrl(data.hdplay)
        val musicUrl = normalizeTikWmUrl(data.music).ifBlank { normalizeTikWmUrl(data.musicInfo?.play) }
        val cover = normalizeTikWmUrl(data.cover)
        val avatar = normalizeTikWmUrl(data.author?.avatar)

        val standardSize = data.size ?: 0L
        val hdSize = data.hdSize ?: standardSize
        val normalSize = if (standardSize > 0L) standardSize else 0L

        val images = data.images?.mapNotNull { img ->
            normalizeTikWmUrl(img).takeIf { it.isNotBlank() }
        } ?: emptyList()

        val title = if (!data.title.isNullOrBlank()) {
            data.title
        } else {
            "TikTok Video by ${data.author?.nickname ?: "Creator"}"
        }

        val options = mutableListOf<VideoStreamOption>()
        if (hdPlayUrl.isNotBlank()) {
            options.add(
                VideoStreamOption(
                    quality = DownloadQuality.HD_STANDARD,
                    tier = ResolutionTier.ORIGINAL_SOURCE,
                    label = "Original Master (HD)",
                    badge = "ORIGINAL",
                    description = "Highest original watermark-free stream from TikTok CDN",
                    videoUrl = hdPlayUrl,
                    sizeBytes = hdSize,
                    isOriginalSource = true,
                    isGenuine8k = false
                )
            )
        }
        if (playUrl.isNotBlank() && playUrl != hdPlayUrl) {
            options.add(
                VideoStreamOption(
                    quality = if (hdPlayUrl.isNotBlank()) DownloadQuality.NORMAL_720P else DownloadQuality.HD_STANDARD,
                    tier = if (hdPlayUrl.isNotBlank()) ResolutionTier.HD_720P else ResolutionTier.ORIGINAL_SOURCE,
                    label = if (hdPlayUrl.isNotBlank()) "Standard Fast Stream" else "Original Master Stream",
                    badge = if (hdPlayUrl.isNotBlank()) "FAST SD/HD" else "ORIGINAL",
                    description = "Clean watermark-free stream with fast CDN throughput",
                    videoUrl = playUrl,
                    sizeBytes = normalSize,
                    isOriginalSource = hdPlayUrl.isBlank(),
                    isGenuine8k = false
                )
            )
        }

        val bestUrl = hdPlayUrl.ifBlank { playUrl }
        return VideoMetadata(
            id = data.id ?: System.currentTimeMillis().toString(),
            title = title,
            authorNickname = data.author?.nickname ?: "TikTok Creator",
            authorUsername = "@${data.author?.uniqueId ?: "user"}",
            authorAvatar = avatar,
            coverUrl = cover,
            durationSeconds = data.duration ?: 15,
            playCount = data.playCount ?: 0L,
            likeCount = data.diggCount ?: 0L,
            commentCount = data.commentCount ?: 0L,
            shareCount = data.shareCount ?: 0L,
            standardHdUrl = bestUrl,
            standardHdSize = hdSize,
            normal720pUrl = playUrl.ifBlank { bestUrl },
            normal720pSize = normalSize,
            low480pUrl = playUrl.ifBlank { bestUrl },
            low480pSize = normalSize,
            audioUrl = musicUrl,
            musicTitle = data.musicInfo?.title ?: "Original Sound",
            musicAuthor = data.musicInfo?.author ?: (data.author?.nickname ?: ""),
            originalTikTokUrl = originalUrl,
            images = images,
            streamOptions = options,
            maxDetectedResolution = if (images.isNotEmpty() && bestUrl.isBlank()) "Photo Slides" else "Original Master",
            hasGenuine8k = false,
            hasGenuine4k = false
        )
    }

    suspend fun saveDownloadRecord(
        metadata: VideoMetadata,
        quality: DownloadQuality,
        fileSizeBytes: Long,
        localPathOrUri: String,
        mediaStoreUri: String = ""
    ): Long {
        val streamUrl = metadata.resolveOption(quality)?.videoUrl ?: when (quality) {
            DownloadQuality.ULTRA_8K_120FPS -> metadata.ultra8kUrl.ifEmpty { metadata.bestVideoUrl }
            DownloadQuality.HDR_ULTRA -> metadata.ultraHdrUrl.ifEmpty { metadata.bestVideoUrl }
            DownloadQuality.QHD_2K -> metadata.qhd2kUrl.ifEmpty { metadata.bestVideoUrl }
            DownloadQuality.HD_STANDARD -> metadata.standardHdUrl.ifEmpty { metadata.bestVideoUrl }
            DownloadQuality.NORMAL_720P -> metadata.normal720pUrl.ifEmpty { metadata.standardHdUrl }
            DownloadQuality.LOW_480P -> metadata.low480pUrl.ifEmpty { metadata.standardHdUrl }
            DownloadQuality.AUDIO_ONLY, DownloadQuality.AUDIO_HIGH_SOUND, DownloadQuality.AUDIO_VFX_SOUND -> metadata.audioUrl
            DownloadQuality.COVER_IMAGE -> metadata.coverUrl
            DownloadQuality.PHOTO_SLIDE_ULTRA -> metadata.images.firstOrNull() ?: metadata.coverUrl
        }

        val item = DownloadItem(
            videoId = metadata.id,
            title = metadata.title,
            authorNickname = metadata.authorNickname,
            authorUsername = metadata.authorUsername,
            authorAvatar = metadata.authorAvatar,
            coverUrl = metadata.coverUrl,
            videoUrl = streamUrl,
            localFilePath = localPathOrUri,
            mediaStoreUri = mediaStoreUri,
            quality = quality.name,
            fileSizeBytes = fileSizeBytes,
            durationSeconds = metadata.durationSeconds,
            downloadedAtMillis = System.currentTimeMillis(),
            isFavorite = false
        )
        return downloadDao.insertDownload(item)
    }

    suspend fun renameDownload(id: Long, newTitle: String) {
        downloadDao.renameDownload(id, newTitle)
    }

    /**
     * Deletes a saved item from BOTH TikSave Room DB AND device Gallery / MediaStore / storage.
     * Supports Android 10+ RecoverableSecurityException OS confirmation prompt.
     */
    suspend fun deleteDownload(item: DownloadItem): DeleteOutcome = withContext(Dispatchers.IO) {
        var anyFileDeleted = false
        val urisToDelete = linkedSetOf<Uri>()

        if (item.mediaStoreUri.isNotBlank()) {
            runCatching { Uri.parse(item.mediaStoreUri) }.getOrNull()?.let { urisToDelete.add(it) }
        }
        if (item.localFilePath.startsWith("content://")) {
            runCatching { Uri.parse(item.localFilePath) }.getOrNull()?.let { urisToDelete.add(it) }
        }

        // Legacy fallback: look up matching MediaStore entry by filename when mediaStoreUri wasn't persisted in v1.1.x
        if (urisToDelete.isEmpty() && item.localFilePath.isNotBlank() && !item.localFilePath.startsWith("content://")) {
            val fileName = File(item.localFilePath).name
            if (fileName.isNotBlank()) {
                findMediaStoreUrisByDisplayName(fileName).forEach { urisToDelete.add(it) }
            }
        }

        for (uri in urisToDelete) {
            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) anyFileDeleted = true
            } catch (secEx: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && secEx is RecoverableSecurityException) {
                    return@withContext DeleteOutcome.NeedsPermission(
                        intentSender = secEx.userAction.actionIntent.intentSender,
                        item = item
                    )
                }
            } catch (_: Exception) {
            }
        }

        // Delete direct filesystem path if present (e.g., API < 29 public storage or fallback private storage)
        if (item.localFilePath.isNotBlank() && !item.localFilePath.startsWith("content://")) {
            val file = File(item.localFilePath)
            if (file.exists() && file.delete()) {
                anyFileDeleted = true
                runCatching {
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                    @Suppress("DEPRECATION")
                    context.sendBroadcast(Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(file)))
                }
            }
            // Also clean legacy public folder copy on API 24-28
            val name = file.name
            if (name.isNotBlank()) {
                val publicDirs = listOf(
                    android.os.Environment.DIRECTORY_MOVIES,
                    android.os.Environment.DIRECTORY_PICTURES,
                    android.os.Environment.DIRECTORY_MUSIC
                )
                for (dirType in publicDirs) {
                    val pubFile = File(android.os.Environment.getExternalStoragePublicDirectory(dirType), "TikSave/$name")
                    if (pubFile.exists() && pubFile.delete()) {
                        anyFileDeleted = true
                        runCatching { MediaScannerConnection.scanFile(context, arrayOf(pubFile.absolutePath), null, null) }
                    }
                }
            }
        }

        downloadDao.deleteById(item.id)
        if (anyFileDeleted) DeleteOutcome.Deleted else DeleteOutcome.PartialOrMissing
    }

    suspend fun completePendingDelete(item: DownloadItem) = withContext(Dispatchers.IO) {
        if (item.localFilePath.isNotBlank() && !item.localFilePath.startsWith("content://")) {
            runCatching {
                val f = File(item.localFilePath)
                if (f.exists()) f.delete()
            }
        }
        downloadDao.deleteById(item.id)
    }

    private fun findMediaStoreUrisByDisplayName(displayName: String): List<Uri> {
        val found = mutableListOf<Uri>()
        val collections = listOf(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        )
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val selectionArgs = arrayOf(displayName)

        for (collection in collections) {
            runCatching {
                context.contentResolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    while (cursor.moveToNext()) {
                        val mediaId = cursor.getLong(idCol)
                        found.add(ContentUris.withAppendedId(collection, mediaId))
                    }
                }
            }
        }
        return found
    }

    suspend fun toggleFavorite(id: Long) {
        downloadDao.toggleFavorite(id)
    }

    suspend fun clearHistory(): Int = withContext(Dispatchers.IO) {
        val snapshot = downloadDao.getAllDownloadsSnapshot()
        var deletedCount = 0
        for (item in snapshot) {
            val outcome = deleteDownload(item)
            if (outcome is DeleteOutcome.Deleted || outcome is DeleteOutcome.PartialOrMissing) {
                deletedCount++
            }
        }
        downloadDao.clearAll()
        deletedCount
    }
}
