package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.DownloadQuality
import com.example.data.repository.DownloadRepository
import com.example.ui.util.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("TikSave", appName)
  }

  @Test
  fun `verify build version is updated to 1_2_1`() {
    assertEquals("1.2.1", BuildConfig.VERSION_NAME)
    assertEquals(16, BuildConfig.VERSION_CODE)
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
}

