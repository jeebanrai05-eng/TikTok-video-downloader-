package com.example

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.data.engine.EffectiveRenderTier
import com.example.data.engine.PerformanceMode
import com.example.data.engine.UltraVideoEngine
import com.example.data.model.DownloadQuality
import com.example.data.model.ExtractionState
import com.example.data.model.VideoMetadata
import com.example.data.repository.DownloadRepository
import com.example.ui.screens.DownloaderScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.util.FormatUtils
import com.example.ui.viewmodel.MainViewModel
import com.example.ui.viewmodel.RecentLinkEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("TikSave", appName)
  }

  @Test
  fun `verify build version is updated to 1_0_2`() {
    assertEquals("1.0.2", BuildConfig.VERSION_NAME)
    assertEquals(17, BuildConfig.VERSION_CODE)
  }

  @Test
  fun `extractTikTokUrl normalizes all TikTok link variants and rejects non-TikTok platforms`() {
    assertEquals(
      "https://www.tiktok.com/@creator/video/7321948192384729102",
      DownloadRepository.extractTikTokUrl("https://www.tiktok.com/@creator/video/7321948192384729102")
    )
    assertEquals(
      "https://www.tiktok.com/@/video/7321948192384729102",
      DownloadRepository.extractTikTokUrl("https://www.tiktok.com/@/video/7321948192384729102")
    )
    assertEquals(
      "https://lite.tiktok.com/t/ZSptD2ek8/",
      DownloadRepository.extractTikTokUrl("Watch this video https://lite.tiktok.com/t/ZSptD2ek8/!")
    )
    assertEquals(
      "https://vt.tiktok.com/ZSptD2ek8/",
      DownloadRepository.extractTikTokUrl("vt.tiktok.com/ZSptD2ek8/")
    )
    assertNotNull(DownloadRepository.extractTikTokUrl("https://www.tiktok.com/@nepal_travel/photo/7345678910111213141?is_from_webapp=1"))

    assertNull(DownloadRepository.extractTikTokUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    assertNull(DownloadRepository.extractTikTokUrl("https://www.facebook.com/reel/1234567890"))
  }

  @Test
  fun `parseAjaxSearchHtml extracts genuine original HD MP4, standard MP4, MP3, cover, and unescaped title`() {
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
    assertEquals("Scrambled Eggs 🥚 #streetfood", meta!!.title)
    assertEquals("https://p16-common-sign.tiktokcdn-us.com/cover.webp?a=1&b=2", meta.coverUrl)
    assertFalse(meta.hasGenuine8k)
    assertEquals("", meta.ultra8kUrl)
    assertEquals("https://dl.snapcdn.app/get?token=abc_hd", meta.bestVideoUrl)
    assertEquals("https://dl.snapcdn.app/get?token=abc_hd", meta.standardHdUrl)
    assertEquals("https://v16m.tiktokcdn-us.com/vid.mp4?a=1&b=2", meta.normal720pUrl)
    assertEquals("https://dl.snapcdn.app/get?token=abc_mp3", meta.audioUrl)
  }

  @Test
  fun `parseUniversalDataFromHtml extracts honest stream tiers without inflating 1080p to 8K`() {
    val sampleHtml = """
      <html><head></head><body>
      <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
      {
        "__DEFAULT_SCOPE__": {
          "webapp.video-detail": {
            "itemInfo": {
              "itemStruct": {
                "id": "7703018206457269524",
                "desc": "Scrambled Eggs Test",
                "author": {
                  "uniqueId": "travelicious88",
                  "nickname": "Travelicious",
                  "avatarLarger": "https://p16.tiktokcdn.com/avatar.jpg"
                },
                "stats": {
                  "playCount": 6400000,
                  "diggCount": 227800,
                  "commentCount": 3553,
                  "shareCount": 57800
                },
                "music": {
                  "title": "Original Sound",
                  "authorName": "Travelicious",
                  "playUrl": "https://v45.tiktokcdn.com/music.mp3"
                },
                "video": {
                  "duration": 50,
                  "originCover": "https://p16.tiktokcdn.com/cover.jpg",
                  "playAddr": "https://v16.tiktok.com/fallback.mp4",
                  "bitrateInfo": [
                    {
                      "Bitrate": 1200000,
                      "FPS": 30,
                      "CodecType": "h264",
                      "PlayAddr": {
                        "Width": 720,
                        "Height": 1280,
                        "DataSize": "6216081",
                        "UrlList": ["https://v16.tiktok.com/hd720.mp4"]
                      }
                    },
                    {
                      "Bitrate": 3200000,
                      "FPS": 60,
                      "CodecType": "bytevc1",
                      "PlayAddr": {
                        "Width": 1080,
                        "Height": 1920,
                        "DataSize": "20459218",
                        "UrlList": ["https://v16.tiktok.com/ultra1080.mp4"]
                      }
                    }
                  ]
                }
              }
            }
          }
        }
      }
      </script>
      </body></html>
    """.trimIndent()

    val meta = DownloadRepository.parseUniversalDataFromHtml(
      sampleHtml,
      "https://www.tiktok.com/@travelicious88/video/7703018206457269524"
    )
    assertNotNull(meta)
    assertEquals("Scrambled Eggs Test", meta!!.title)
    assertEquals("@travelicious88", meta.authorUsername)
    assertFalse(meta.hasGenuine8k)
    assertEquals("", meta.ultra8kUrl)
    assertEquals("https://v16.tiktok.com/ultra1080.mp4", meta.standardHdUrl)
    assertEquals(20459218L, meta.standardHdSize)
    assertEquals("https://v16.tiktok.com/hd720.mp4", meta.normal720pUrl)
    assertEquals("https://v45.tiktokcdn.com/music.mp3", meta.audioUrl)
    assertFalse(meta.availableQualities.contains(DownloadQuality.ULTRA_8K_120FPS))
    assertTrue(meta.availableQualities.contains(DownloadQuality.HD_STANDARD))
  }

  @Test
  fun `parseUniversalDataFromHtml detects genuine 8K HDR only when 4320p is present in source`() {
    val html8k = """
      <html><body>
      <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
      {
        "__DEFAULT_SCOPE__": {
          "webapp.video-detail": {
            "itemInfo": {
              "itemStruct": {
                "id": "8008",
                "desc": "Genuine 8K HDR Master",
                "author": { "uniqueId": "pro_cinema", "nickname": "Pro Cinema" },
                "video": {
                  "duration": 30,
                  "bitrateInfo": [
                    {
                      "Bitrate": 45000000,
                      "FPS": 60,
                      "HDRType": 1,
                      "CodecType": "av01",
                      "PlayAddr": { "Width": 4320, "Height": 7680, "DataSize": "180000000", "UrlList": ["https://cdn.example.com/8k_hdr.mp4"] }
                    }
                  ]
                }
              }
            }
          }
        }
      }
      </script>
      </body></html>
    """.trimIndent()

    val meta8k = DownloadRepository.parseUniversalDataFromHtml(html8k, "https://www.tiktok.com/@pro_cinema/video/8008")
    assertNotNull(meta8k)
    assertTrue(meta8k!!.hasGenuine8k)
    assertTrue(meta8k.hasHdr)
    assertEquals("https://cdn.example.com/8k_hdr.mp4", meta8k.ultra8kUrl)
    assertEquals("8K 4320p • 60FPS", meta8k.maxDetectedResolution)
    assertEquals("AV1", meta8k.sourceCodec)
    assertTrue(meta8k.availableQualities.contains(DownloadQuality.ULTRA_8K_120FPS))
  }

  @Test
  fun `formatDuration and detectMimeType handle edge cases`() {
    assertEquals("00:00", FormatUtils.formatDuration(-5))
    assertEquals("01:05", FormatUtils.formatDuration(65))
    assertEquals("image/jpeg", FormatUtils.detectMimeType("/storage/emulated/0/Pictures/TikSave/slide.jpg"))
    assertEquals("audio/mpeg", FormatUtils.detectMimeType("/storage/emulated/0/Music/TikSave/sound.mp3"))
    assertEquals("video/mp4", FormatUtils.detectMimeType("/storage/emulated/0/Movies/TikSave/clip.mp4"))
  }

  @Test
  fun `parseUniversalDataFromHtml prioritizes genuine 4K 120FPS above 4K 60FPS and 1080p`() {
    val html4k120 = """
      <html><body>
      <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
      {
        "__DEFAULT_SCOPE__": {
          "webapp.video-detail": {
            "itemInfo": {
              "itemStruct": {
                "id": "4120",
                "desc": "Genuine 4K 120FPS Master",
                "author": { "uniqueId": "cinema_4k", "nickname": "Cinema 4K" },
                "video": {
                  "duration": 25,
                  "bitrateInfo": [
                    {
                      "Bitrate": 3500000,
                      "FPS": 60,
                      "CodecType": "h264",
                      "PlayAddr": { "Width": 1080, "Height": 1920, "DataSize": "12000000", "UrlList": ["https://cdn.example.com/1080_60.mp4"] }
                    },
                    {
                      "Bitrate": 16000000,
                      "FPS": 60,
                      "CodecType": "bytevc1",
                      "PlayAddr": { "Width": 2160, "Height": 3840, "DataSize": "48000000", "UrlList": ["https://cdn.example.com/4k_60.mp4"] }
                    },
                    {
                      "Bitrate": 24000000,
                      "FPS": 120,
                      "HDRType": 1,
                      "CodecType": "bytevc1",
                      "PlayAddr": { "Width": 2160, "Height": 3840, "DataSize": "72000000", "UrlList": ["https://cdn.example.com/4k_120.mp4"] }
                    }
                  ]
                }
              }
            }
          }
        }
      }
      </script>
      </body></html>
    """.trimIndent()

    val meta = DownloadRepository.parseUniversalDataFromHtml(html4k120, "https://www.tiktok.com/@cinema_4k/video/4120")
    assertNotNull(meta)
    assertTrue(meta!!.hasGenuine4k)
    assertFalse(meta.hasGenuine8k)
    assertEquals(120, meta.sourceFps)
    assertEquals(DownloadQuality.HDR_ULTRA, meta.bestStreamOption?.quality)
    assertEquals("4K 2160p • 120FPS", meta.maxDetectedResolution)
    assertEquals("https://cdn.example.com/4k_120.mp4", meta.ultraHdrUrl)
    assertEquals("https://cdn.example.com/4k_120.mp4", meta.bestVideoUrl)
  }

  @Test
  fun `probeDeviceCapabilities detects low RAM budget devices as LITE anti-freeze tier`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val shadowAm = Shadows.shadowOf(am)
    shadowAm.setIsLowRamDevice(true)

    val caps = UltraVideoEngine.probeDeviceCapabilities(context)
    assertTrue(caps.isLowRamDevice)
    assertEquals(EffectiveRenderTier.LITE, caps.effectiveTier)
    assertEquals(PerformanceMode.LITE, caps.recommendedPerformanceMode)
    assertEquals(2, caps.recommendedParallelConnections)
  }

  @Test
  fun `MainViewModel persists PerformanceMode and RecentLinks history`() {
    val app = ApplicationProvider.getApplicationContext<Application>()
    app.getSharedPreferences("tiksave_prefs", Context.MODE_PRIVATE).edit().clear().commit()

    val vm = MainViewModel(app)
    vm.setPerformanceMode(PerformanceMode.LITE)
    Shadows.shadowOf(Looper.getMainLooper()).idle()
    assertEquals(PerformanceMode.LITE, vm.performanceMode.value)
    assertEquals(EffectiveRenderTier.LITE, UltraVideoEngine.resolveEffectiveTier(vm.performanceMode.value, vm.deviceCapabilities.value))
    assertTrue(vm.isLiteMode.value)

    val sampleMeta = VideoMetadata(
      id = "9001",
      title = "Redmi 13C Smooth Test",
      authorNickname = "Tester",
      authorUsername = "@tester",
      authorAvatar = "",
      coverUrl = "",
      durationSeconds = 18,
      playCount = 500L,
      likeCount = 50L,
      commentCount = 2L,
      shareCount = 1L,
      standardHdUrl = "https://cdn.example.com/1080.mp4",
      originalTikTokUrl = "https://vt.tiktok.com/ZMtester/",
      maxDetectedResolution = "1080p • 60FPS"
    )
    vm.recordRecentLink(sampleMeta, sampleMeta.originalTikTokUrl)
    assertEquals(1, vm.recentLinks.value.size)
    assertEquals("Redmi 13C Smooth Test", vm.recentLinks.value.first().title)

    // Verify persistence across ViewModel recreation
    val recreatedVm = MainViewModel(app)
    assertEquals(PerformanceMode.LITE, recreatedVm.performanceMode.value)
    assertEquals(1, recreatedVm.recentLinks.value.size)
    assertEquals("https://vt.tiktok.com/ZMtester/", recreatedVm.recentLinks.value.first().url)

    recreatedVm.clearRecentLinks()
    assertTrue(recreatedVm.recentLinks.value.isEmpty())
  }

  @Test
  fun `DownloaderScreen renders All-Device Performance Mode bar and Quick Recent Links card`() {
    var selectedMode: PerformanceMode? = null
    var tappedRecent: RecentLinkEntry? = null
    val recentEntry = RecentLinkEntry(
      url = "https://vt.tiktok.com/ZMrecent1/",
      title = "Kathmandu Aerial 4K",
      author = "@nepal_drones",
      resolutionBadge = "4K 120FPS",
      timestampMs = 1_700_000_000_000L
    )

    composeTestRule.setContent {
      MyApplicationTheme {
        DownloaderScreen(
          urlInput = "",
          onUrlChange = {},
          clipboardLink = null,
          onUseClipboardLink = {},
          onDismissClipboard = {},
          onPasteClick = {},
          onClearClick = {},
          onExtractClick = {},
          onSelectSample = {},
          extractionState = ExtractionState.Idle,
          selectedQuality = DownloadQuality.ULTRA_8K_120FPS,
          onQualitySelected = {},
          onDownloadClick = { _, _ -> },
          onPreviewClick = { _, _ -> },
          onGenerateAiClick = {},
          onDownloadPhotoSlide = { _, _ -> },
          activeDownload = null,
          onCancelDownload = {},
          onDismissActiveDownload = {},
          performanceMode = PerformanceMode.AUTO,
          onPerformanceModeChange = { selectedMode = it },
          effectiveTier = EffectiveRenderTier.LITE,
          liteMode = true,
          recentLinks = listOf(recentEntry),
          onSelectRecentLink = { tappedRecent = it },
          onClearRecentLinks = {},
          isBatchFeatureHighlighted = true,
          highlightRemainingLabel = "NEW ✨ • 48H SPOTLIGHT",
          modifier = Modifier.testTag("downloader_lazy_list")
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("all_device_perf_bar").assertIsDisplayed()
    composeTestRule.onNodeWithTag("perf_mode_lite").performClick()
    assertEquals(PerformanceMode.LITE, selectedMode)

    composeTestRule.onNodeWithTag("downloader_lazy_list").performScrollToNode(hasTestTag("recent_links_card"))
    composeTestRule.onNodeWithTag("recent_links_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("recent_link_item_0").performClick()
    assertEquals(recentEntry.url, tappedRecent?.url)
  }
}

