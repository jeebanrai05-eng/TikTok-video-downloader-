package com.example

import com.example.data.engine.DeviceHardwareCapabilities
import com.example.data.engine.EffectiveRenderTier
import com.example.data.engine.PerformanceMode
import com.example.data.engine.ResolutionTier
import com.example.data.engine.UltraVideoEngine
import com.example.data.model.DownloadQuality
import com.example.data.model.VideoMetadata
import com.example.data.model.VideoStreamOption
import com.example.data.repository.DownloadRepository
import com.example.ui.util.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun testFormatBytes() {
        assertEquals("0 B", FormatUtils.formatBytes(0))
        assertEquals("1.0 KB", FormatUtils.formatBytes(1024))
        assertEquals("1.5 MB", FormatUtils.formatBytes(1572864))
    }

    @Test
    fun testFormatCount() {
        assertEquals("950", FormatUtils.formatCount(950))
        assertEquals("1.5K", FormatUtils.formatCount(1500))
        assertEquals("2.4M", FormatUtils.formatCount(2400000))
    }

    @Test
    fun testFormatDuration() {
        assertEquals("00:45", FormatUtils.formatDuration(45))
        assertEquals("02:15", FormatUtils.formatDuration(135))
    }

    @Test
    fun testExtractTikTokUrl() {
        val fullUrl = "https://www.tiktok.com/@creator/video/7321948192384729102"
        assertEquals(fullUrl, DownloadRepository.extractTikTokUrl(fullUrl))

        val textWithLink = "Hey check this out! https://vm.tiktok.com/ZMxxxxxx/ it's crazy"
        val extracted = DownloadRepository.extractTikTokUrl(textWithLink)
        assertNotNull(extracted)

        assertNull(DownloadRepository.extractTikTokUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(DownloadRepository.extractTikTokUrl("https://www.facebook.com/reel/1234567890"))
    }

    @Test
    fun testClassifyResolutionIsGenuineAndNeverFakes8k() {
        assertEquals(ResolutionTier.UHD_8K_4320P, UltraVideoEngine.classifyResolution(width = 4320, height = 7680))
        assertEquals(ResolutionTier.UHD_4K_2160P, UltraVideoEngine.classifyResolution(width = 2160, height = 3840))
        assertEquals(ResolutionTier.QHD_2K_1440P, UltraVideoEngine.classifyResolution(width = 1440, height = 2560))
        assertEquals(ResolutionTier.FHD_1080P, UltraVideoEngine.classifyResolution(width = 1080, height = 1920))
        assertEquals(ResolutionTier.HD_720P, UltraVideoEngine.classifyResolution(width = 720, height = 1280))
        assertEquals(ResolutionTier.SD_480P, UltraVideoEngine.classifyResolution(width = 480, height = 854))
        assertEquals(ResolutionTier.ORIGINAL_SOURCE, UltraVideoEngine.classifyResolution())

        // 1080p gear string must never classify as 8K or 4K
        assertEquals(ResolutionTier.FHD_1080P, UltraVideoEngine.classifyResolution(gearName = "adapt_1080_1"))
        assertEquals(ResolutionTier.UHD_8K_4320P, UltraVideoEngine.classifyResolution(gearName = "hdr_8k_4320"))
    }

    @Test
    fun testNormalizeCodecLabel() {
        assertEquals("HEVC", UltraVideoEngine.normalizeCodecLabel("bytevc1"))
        assertEquals("HEVC", UltraVideoEngine.normalizeCodecLabel("h265"))
        assertEquals("AV1", UltraVideoEngine.normalizeCodecLabel("av01.0.08M.08"))
        assertEquals("H.264", UltraVideoEngine.normalizeCodecLabel("h264"))
        assertEquals("VP9", UltraVideoEngine.normalizeCodecLabel("vp9"))
    }

    @Test
    fun testComputeChunkRangesCoversFullFileContiguously() {
        val smallChunks = UltraVideoEngine.computeChunkRanges(totalBytes = 800_000L, maxConnections = 4)
        assertEquals(1, smallChunks.size)
        assertEquals(0L, smallChunks.first().startByte)
        assertEquals(799_999L, smallChunks.first().endByte)

        val largeSize = 50_000_123L
        val chunks = UltraVideoEngine.computeChunkRanges(totalBytes = largeSize, maxConnections = 4)
        assertEquals(4, chunks.size)
        assertEquals(0L, chunks.first().startByte)
        assertEquals(largeSize - 1L, chunks.last().endByte)

        var expectedStart = 0L
        var sumBytes = 0L
        for (chunk in chunks) {
            assertEquals(expectedStart, chunk.startByte)
            assertTrue(chunk.endByte >= chunk.startByte)
            sumBytes += chunk.lengthBytes
            expectedStart = chunk.endByte + 1L
        }
        assertEquals(largeSize, sumBytes)
    }

    @Test
    fun testVideoMetadataAvailableQualitiesRespectsGenuine8kFlag() {
        val fhdMeta = VideoMetadata(
            id = "1",
            title = "1080p Clip",
            authorNickname = "Creator",
            authorUsername = "@creator",
            authorAvatar = "",
            coverUrl = "",
            durationSeconds = 15,
            playCount = 100L,
            likeCount = 10L,
            commentCount = 1L,
            shareCount = 1L,
            ultra8kUrl = "https://example.com/should_not_show_as_8k.mp4",
            standardHdUrl = "https://example.com/1080p.mp4",
            normal720pUrl = "https://example.com/720p.mp4",
            originalTikTokUrl = "https://www.tiktok.com/@creator/video/1",
            hasGenuine8k = false
        )
        assertFalse(fhdMeta.availableQualities.contains(DownloadQuality.ULTRA_8K_120FPS))
        assertTrue(fhdMeta.availableQualities.contains(DownloadQuality.HD_STANDARD))

        val genuine8kMeta = fhdMeta.copy(hasGenuine8k = true)
        assertTrue(genuine8kMeta.availableQualities.contains(DownloadQuality.ULTRA_8K_120FPS))
    }

    @Test
    fun testParseAjaxSearchHtmlNeverClaimsFake8k() {
        val sampleAjaxHtml = """
          <div class="thumbnail">
            <div class="image-tik">
              <img src="https://p16-common-sign.tiktokcdn-us.com/cover.webp?a=1&amp;b=2">
            </div>
            <div class="content">
              <h3>Scrambled Eggs &#x1F95A; #streetfood</h3>
            </div>
          </div>
          <div class="dl-action">
            <p><a href="https://dl.snapcdn.app/get?token=abc_std" class="tik-button-dl">Download MP4 [1]</a></p>
            <p><a href="https://v16m.tiktokcdn-us.com/vid.mp4?a=1&amp;b=2" class="tik-button-dl">Download MP4 [2]</a></p>
            <p><a href="https://dl.snapcdn.app/get?token=abc_hd" class="tik-button-dl">Download MP4 HD</a></p>
            <p><a href="https://dl.snapcdn.app/get?token=abc_mp3" class="tik-button-dl">Download MP3</a></p>
          </div>
        """.trimIndent()

        val meta = DownloadRepository.parseAjaxSearchHtml(sampleAjaxHtml, "https://vt.tiktok.com/ZSptD2ek8/")
        assertNotNull(meta)
        assertFalse(meta!!.hasGenuine8k)
        assertEquals("", meta.ultra8kUrl)
        assertEquals("https://dl.snapcdn.app/get?token=abc_hd", meta.bestVideoUrl)
        assertEquals("https://dl.snapcdn.app/get?token=abc_hd", meta.standardHdUrl)
        assertEquals("https://v16m.tiktokcdn-us.com/vid.mp4?a=1&b=2", meta.normal720pUrl)
        assertEquals("https://dl.snapcdn.app/get?token=abc_mp3", meta.audioUrl)
    }

    @Test
    fun testVideoStreamOptionTechSpecSummaryAndBestUrl() {
        val option1080 = com.example.data.model.VideoStreamOption(
            quality = DownloadQuality.HD_STANDARD,
            tier = ResolutionTier.FHD_1080P,
            label = "1080p Full HD (Original)",
            badge = "ORIGINAL • 1080p FHD",
            description = "1080×1920 • 60FPS • HEVC",
            videoUrl = "https://cdn.example.com/1080.mp4",
            width = 1080,
            height = 1920,
            fps = 60,
            bitrateBps = 3_800_000L,
            codec = "HEVC",
            isHdr = true,
            isOriginalSource = true,
            isGenuine8k = false
        )
        assertEquals("1080×1920 • 60FPS • HDR • HEVC • 3800 kbps", option1080.techSpecSummary)

        val meta = VideoMetadata(
            id = "1001",
            title = "FHD 60FPS Master",
            authorNickname = "Creator",
            authorUsername = "@creator",
            authorAvatar = "",
            coverUrl = "",
            durationSeconds = 20,
            playCount = 100L,
            likeCount = 10L,
            commentCount = 1L,
            shareCount = 1L,
            standardHdUrl = "https://cdn.example.com/1080.mp4",
            originalTikTokUrl = "https://www.tiktok.com/@creator/video/1001",
            streamOptions = listOf(option1080),
            hasGenuine8k = false
        )
        assertEquals("https://cdn.example.com/1080.mp4", meta.bestVideoUrl)
        assertEquals(listOf(DownloadQuality.HD_STANDARD), meta.availableQualities)
    }

    @Test
    fun testParseFpsHintExtracts120And60FromMetadataOrGearName() {
        assertEquals(120, UltraVideoEngine.parseFpsHint(0, "adapt_4k_120fps"))
        assertEquals(60, UltraVideoEngine.parseFpsHint(60, ""))
        assertEquals(90, UltraVideoEngine.parseFpsHint(0, "bytevc1_90fps"))
        assertEquals(120, UltraVideoEngine.parseFpsHint(0, "ultra_hdr_fps120_hevc"))
        assertEquals(0, UltraVideoEngine.parseFpsHint(0, "normal_stream"))
    }

    @Test
    fun testApplySoftPeakLoudnessBoostsQuietSamplesAndPreventsPeakClipping() {
        val samples = shortArrayOf(1000, -1000, 12000, 32000, -32000)
        UltraVideoEngine.applySoftPeakLoudness(samples)

        // Quiet/mid samples receive ~1.88x linear boost
        assertTrue("Expected quiet positive sample to boost cleanly, got ${samples[0]}", samples[0] in 1850..1910)
        assertTrue("Expected quiet negative sample to boost cleanly, got ${samples[1]}", samples[1] in -1910..-1850)

        // High peaks saturate smoothly inside [-32767, 32767] with sign preserved and no wraparound
        assertTrue("Expected peak positive sample to remain positive and below 32767, got ${samples[3]}", samples[3] in 28000..32767)
        assertTrue("Expected peak negative sample to remain negative and above -32767, got ${samples[4]}", samples[4] in -32767..-28000)
    }

    @Test
    fun testAllDeviceTierResolutionAndAdaptiveConnections() {
        val redmi13cCaps = DeviceHardwareCapabilities(
            supportsHevcHw = true,
            supportsAv1Hw = false,
            supportsH264Hw = true,
            supports8kHwDecode = false,
            supports4kHwDecode = false,
            supportsHdr10 = false,
            recommendedParallelConnections = 2,
            maxCodecSummary = "1080p HW (HEVC/H.264)",
            totalRamMb = 4096L,
            cpuCores = 8,
            isLowRamDevice = false,
            recommendedPerformanceMode = PerformanceMode.LITE,
            effectiveTier = EffectiveRenderTier.LITE,
            deviceTierLabel = "Lite Safe (All-Device)"
        )

        assertEquals(EffectiveRenderTier.LITE, UltraVideoEngine.resolveEffectiveTier(PerformanceMode.AUTO, redmi13cCaps))
        assertEquals(EffectiveRenderTier.BALANCED, UltraVideoEngine.resolveEffectiveTier(PerformanceMode.BALANCED, redmi13cCaps))
        assertEquals(EffectiveRenderTier.ULTRA, UltraVideoEngine.resolveEffectiveTier(PerformanceMode.ULTRA, redmi13cCaps))

        assertEquals(2, UltraVideoEngine.recommendedConnectionsFor(EffectiveRenderTier.LITE, turboEnabled = true))
        assertEquals(3, UltraVideoEngine.recommendedConnectionsFor(EffectiveRenderTier.BALANCED, turboEnabled = true))
        assertEquals(4, UltraVideoEngine.recommendedConnectionsFor(EffectiveRenderTier.ULTRA, turboEnabled = true))
        assertEquals(1, UltraVideoEngine.recommendedConnectionsFor(EffectiveRenderTier.ULTRA, turboEnabled = false))
    }

    @Test
    fun testSelectSafePreviewUrlAdapts4kAv1OnBudgetDevicesWithoutChangingDownloads() {
        val option1080 = VideoStreamOption(
            quality = DownloadQuality.HD_STANDARD,
            tier = ResolutionTier.FHD_1080P,
            label = "1080p Full HD",
            badge = "1080p FHD",
            description = "1080x1920 H.264",
            videoUrl = "https://cdn.example.com/1080_h264.mp4",
            width = 1080,
            height = 1920,
            fps = 60,
            bitrateBps = 3_200_000L,
            codec = "H.264",
            isHdr = false,
            isOriginalSource = false,
            isGenuine8k = false
        )
        val option4kAv1 = VideoStreamOption(
            quality = DownloadQuality.HDR_ULTRA,
            tier = ResolutionTier.UHD_4K_2160P,
            label = "4K 120FPS AV1",
            badge = "4K 120FPS",
            description = "2160x3840 120FPS AV1",
            videoUrl = "https://cdn.example.com/4k_av1.mp4",
            width = 2160,
            height = 3840,
            fps = 120,
            bitrateBps = 22_000_000L,
            codec = "AV1",
            isHdr = true,
            isOriginalSource = true,
            isGenuine8k = false
        )

        val meta = VideoMetadata(
            id = "4099",
            title = "4K AV1 Test",
            authorNickname = "Creator",
            authorUsername = "@creator",
            authorAvatar = "",
            coverUrl = "",
            durationSeconds = 20,
            playCount = 1000L,
            likeCount = 100L,
            commentCount = 10L,
            shareCount = 5L,
            ultraHdrUrl = option4kAv1.videoUrl,
            standardHdUrl = option1080.videoUrl,
            originalTikTokUrl = "https://www.tiktok.com/@creator/video/4099",
            streamOptions = listOf(option4kAv1, option1080),
            maxDetectedResolution = "4K 2160p • 120FPS",
            sourceHeight = 3840,
            sourceWidth = 2160,
            sourceFps = 120,
            sourceCodec = "AV1",
            hasGenuine4k = true
        )

        val budgetCaps = DeviceHardwareCapabilities(
            supportsHevcHw = true,
            supportsAv1Hw = false,
            supportsH264Hw = true,
            supports8kHwDecode = false,
            supports4kHwDecode = false,
            supportsHdr10 = false,
            recommendedParallelConnections = 2,
            maxCodecSummary = "1080p HW",
            effectiveTier = EffectiveRenderTier.LITE
        )
        val flagshipCaps = DeviceHardwareCapabilities(
            supportsHevcHw = true,
            supportsAv1Hw = true,
            supportsH264Hw = true,
            supports8kHwDecode = true,
            supports4kHwDecode = true,
            supportsHdr10 = true,
            recommendedParallelConnections = 4,
            maxCodecSummary = "8K AV1 HW",
            effectiveTier = EffectiveRenderTier.ULTRA
        )

        val budgetPreview = UltraVideoEngine.selectSafePreviewUrl(meta, budgetCaps)
        assertEquals("https://cdn.example.com/1080_h264.mp4", budgetPreview.first)
        assertTrue(budgetPreview.second)

        val flagshipPreview = UltraVideoEngine.selectSafePreviewUrl(meta, flagshipCaps)
        assertEquals("https://cdn.example.com/4k_av1.mp4", flagshipPreview.first)
        assertFalse(flagshipPreview.second)
    }
}

