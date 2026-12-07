package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.UrlProbeAndExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
    assertEquals("Venushan Downloader", appName)
  }

  @Test
  fun `youtube innertube player json extracts muxed and audio streams`() {
    val json = """
      {
        "videoDetails": {"title": "Venushan Demo 4K"},
        "streamingData": {
          "formats": [
            {"url": "https://rr1---sn.googlevideo.com/videoplayback?itag=18", "mimeType": "video/mp4; codecs=\"avc1\"", "height": 360, "qualityLabel": "360p", "contentLength": "4200000"},
            {"url": "https://rr1---sn.googlevideo.com/videoplayback?itag=22", "mimeType": "video/mp4; codecs=\"avc1\"", "height": 720, "qualityLabel": "720p", "contentLength": "9800000"}
          ],
          "adaptiveFormats": [
            {"url": "https://rr1---sn.googlevideo.com/audioplayback?itag=140", "mimeType": "audio/mp4; codecs=\"mp4a\"", "bitrate": 128000, "contentLength": "2100000"}
          ]
        }
      }
    """.trimIndent()

    val extractor = UrlProbeAndExtractor()
    val info = extractor.parseYouTubePlayerJson("https://youtu.be/dQw4w9WgXcQ", json, "TestUA")
    assertNotNull(info)
    assertEquals("YouTube", info!!.sourcePlatform)
    assertEquals("https://rr1---sn.googlevideo.com/videoplayback?itag=22", info.resolvedUrl)
    assertEquals(9800000L, info.contentLength)
    assertTrue(info.extractedAlternatives.size >= 3)
  }

  @Test
  fun `tiktok html rehydration json extracts video and audio`() {
    val html = """
      <html><head></head><body>
      <script id="__UNIVERSAL_DATA_FOR_REHYDRATION__" type="application/json">
      {"__DEFAULT_SCOPE__":{"webapp.video-detail":{"itemInfo":{"itemStruct":{"desc":"Cool TikTok Clip","video":{"downloadAddr":"https://v16.tiktokcdn.com/hd.mp4","playAddr":"https://v16.tiktokcdn.com/sd.mp4"},"music":{"playUrl":"https://sf16.tiktokcdn.com/sound.mp3"}}}}}}
      </script>
      </body></html>
    """.trimIndent()
    val extractor = UrlProbeAndExtractor()
    val found = extractor.extractTikTokFromHtml(html)
    assertTrue(found.size >= 2)
    assertEquals("https://v16.tiktokcdn.com/hd.mp4", found.first().url)
  }
}
