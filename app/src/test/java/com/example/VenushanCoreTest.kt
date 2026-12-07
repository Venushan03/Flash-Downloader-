package com.example

import com.example.data.model.FormatUtils
import com.example.data.model.MediaCategory
import com.example.engine.UrlProbeAndExtractor
import com.example.network.QrMatrixGenerator
import com.example.network.VenushanCrypto
import com.example.network.WebShareHtmlTemplate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VenushanCoreTest {

    @Test
    fun chacha20_encrypt_decrypt_roundtrip_matches() {
        val pin = "482910"
        val salt = VenushanCrypto.randomHex(16)
        val key = VenushanCrypto.deriveKey256(pin, salt)
        val nonce = VenushanCrypto.hexToBytes(VenushanCrypto.randomHex(12))
        val plaintext = "Venushan Downloader E2EE Payload Test 1234567890!".toByteArray()

        val ciphertext = VenushanCrypto.chacha20Xor(key, nonce, 1, plaintext)
        val decrypted = VenushanCrypto.chacha20Xor(key, nonce, 1, ciphertext)
        assertArrayEquals(plaintext, decrypted)
    }

    @Test
    fun qrMatrixGenerator_producesValid29x29Matrix() {
        val matrix = QrMatrixGenerator.generate("http://192.168.1.42:8787")
        assertEquals(29, matrix.size)
        assertEquals(29, matrix[0].size)
        // Top-left finder corner must be dark
        assertTrue(matrix[0][0])
        assertTrue(matrix[3][3])
    }

    @Test
    fun webShareHtml_containsVenushanAnimationsAndEtaHud() {
        val html = WebShareHtmlTemplate.buildHtml("0011223344556677", "aabbccddeeff")
        assertTrue(html.contains("Venushan"))
        assertTrue(html.contains("anim-aurora"))
        assertTrue(html.contains("anim-kinetic"))
        assertTrue(html.contains("anim-glitch"))
        assertTrue(html.contains("hudEta"))
    }

    @Test
    fun urlExtractor_extractsOpenGraphAndDirectVideoLinks() {
        val html = """
            <html><head>
              <meta property="og:title" content="Sample Clip" />
              <meta property="og:video" content="https://cdn.example.com/videos/demo_1080p.mp4" />
            </head><body></body></html>
        """.trimIndent()
        val extractor = UrlProbeAndExtractor()
        val found = extractor.extractMediaFromHtml(html, "https://example.com/watch")
        assertTrue(found.isNotEmpty())
        assertEquals("https://cdn.example.com/videos/demo_1080p.mp4", found.first().url)
        assertEquals("1080p HD", found.first().qualityLabel)
    }

    @Test
    fun formatUtils_categorizesMediaProperly() {
        assertEquals(MediaCategory.VIDEO, FormatUtils.categorize("movie.mp4", "video/mp4"))
        assertEquals(MediaCategory.AUDIO, FormatUtils.categorize("track.m4a", "audio/mp4"))
        assertEquals(MediaCategory.ARCHIVE, FormatUtils.categorize("bundle.zip", "application/zip"))
    }

    @Test
    fun youtubeIdAndFacebookExtractor_workAcrossUrlFormats() {
        val extractor = UrlProbeAndExtractor()
        assertEquals("dQw4w9WgXcQ", extractor.extractYoutubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5s"))
        assertEquals("dQw4w9WgXcQ", extractor.extractYoutubeVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", extractor.extractYoutubeVideoId("https://youtube.com/shorts/dQw4w9WgXcQ?feature=share"))
        assertEquals("YouTube", extractor.detectPlatform("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("Facebook", extractor.detectPlatform("https://fb.watch/abc123/"))
        assertEquals("TikTok", extractor.detectPlatform("https://vm.tiktok.com/ZM8xyz/"))

        val fbHtml = """
            <html><head><meta property="og:title" content="Demo FB Reel" /></head>
            <body><script>{"browser_native_hd_url":"https:\/\/video.xx.fbcdn.net\/hd_clip.mp4?token=1\u0026a=2","browser_native_sd_url":"https:\/\/video.xx.fbcdn.net\/sd_clip.mp4"}</script></body></html>
        """.trimIndent()
        val fbCandidates = extractor.extractFacebookFromHtml(fbHtml, "https://www.facebook.com/reel/123")
        assertTrue(fbCandidates.isNotEmpty())
        assertEquals("https://video.xx.fbcdn.net/hd_clip.mp4?token=1&a=2", fbCandidates.first().url)
        assertEquals("HD Video (MP4)", fbCandidates.first().qualityLabel)
    }
}
