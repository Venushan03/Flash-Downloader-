package com.example.engine

import com.example.data.model.DetectedMediaCandidate
import com.example.data.model.FormatUtils
import com.example.data.model.ProbedMediaInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Shared thread-safe in-memory CookieJar so cookies obtained during platform extraction
 * (TikTok, Facebook, YouTube, Instagram) carry over to SegmentedDownloadEngine HTTP requests.
 */
class VenushanInMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val host = url.host
        val existing = store.getOrPut(host) { mutableListOf() }
        synchronized(existing) {
            cookies.forEach { incoming ->
                existing.removeAll { it.name == incoming.name && it.path == incoming.path }
                existing.add(incoming)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val result = mutableListOf<Cookie>()
        store.entries.forEach { (_, list) ->
            synchronized(list) {
                list.removeAll { it.expiresAt < now }
                list.forEach { cookie ->
                    if (cookie.matches(url)) {
                        result.add(cookie)
                    }
                }
            }
        }
        return result
    }
}

class UrlProbeAndExtractor(
    val cookieJar: CookieJar = VenushanInMemoryCookieJar(),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(18, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
) {
    private val mobileChromeUa =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val desktopChromeUa =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    suspend fun probeUrl(rawUrl: String): ProbedMediaInfo = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeUrl(rawUrl)
        val platform = detectPlatform(normalizedUrl)

        // Dedicated extractors for YouTube, Facebook, and TikTok
        when (platform) {
            "YouTube" -> {
                val ytResult = extractYouTubeInfo(rawUrl, normalizedUrl)
                if (ytResult != null) return@withContext ytResult
                throw IllegalStateException("Could not extract downloadable stream from this YouTube link. Try opening it in the Browser tab or check if the video is age/region restricted.")
            }

            "Facebook" -> {
                val fbResult = extractFacebookInfo(rawUrl, normalizedUrl)
                if (fbResult != null) return@withContext fbResult
                throw IllegalStateException("Could not extract direct video from this Facebook link. If it is a private video, open it in the Browser tab and tap Download Media.")
            }

            "TikTok" -> {
                val ttResult = extractTikTokInfo(rawUrl, normalizedUrl)
                if (ttResult != null) return@withContext ttResult
                throw IllegalStateException("Could not extract video stream from this TikTok link. Try opening the link in the Browser tab.")
            }
        }

        // 1. Direct media probe with HEAD
        val headInfo = runCatching {
            val headReq = Request.Builder()
                .url(normalizedUrl)
                .head()
                .header("User-Agent", mobileChromeUa)
                .build()
            client.newCall(headReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val contentType = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true
                val disposition = resp.header("Content-Disposition")
                val finalUrl = resp.request.url.toString()
                ProbeHeaderResult(finalUrl, contentType, contentLength, acceptRanges, disposition)
            }
        }.getOrNull()

        val isHtmlPage = headInfo?.contentType?.contains("text/html", ignoreCase = true) == true ||
            headInfo == null

        if (!isHtmlPage && headInfo != null) {
            val resolvedFileName = resolveFileName(headInfo.finalUrl, headInfo.disposition, headInfo.contentType)
            val mime = headInfo.contentType.ifBlank { guessMimeFromName(resolvedFileName) }
            val supportsRange = if (headInfo.acceptRanges) true else checkRangeSupport(headInfo.finalUrl)
            return@withContext ProbedMediaInfo(
                originalUrl = rawUrl,
                resolvedUrl = headInfo.finalUrl,
                fileName = resolvedFileName,
                mimeType = mime,
                category = FormatUtils.categorize(resolvedFileName, mime),
                contentLength = headInfo.contentLength,
                supportsRanges = supportsRange,
                sourcePlatform = platform,
                customUserAgent = mobileChromeUa
            )
        }

        // 2. Full GET without truncating HTML pages (so embedded JSON/video tags are not cut off)
        val getResult = runCatching {
            val req = Request.Builder()
                .url(normalizedUrl)
                .get()
                .header("User-Agent", mobileChromeUa)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .build()
            client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
                val disposition = resp.header("Content-Disposition")
                val contentRange = resp.header("Content-Range")
                val totalFromRange = contentRange?.substringAfter('/')?.toLongOrNull()
                val totalLength = totalFromRange ?: resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val supportsRange = resp.code == 206 ||
                    resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true

                if (contentType.contains("text/html", ignoreCase = true) ||
                    contentType.contains("application/xhtml", ignoreCase = true)
                ) {
                    val html = readBodyLimited(resp, 3_000_000)
                    val candidates = extractMediaFromHtml(html, finalUrl)
                    val primary = candidates.firstOrNull()
                    if (primary != null) {
                        val subProbe = runCatching {
                            probeDirectOnly(primary.url, primary.customUserAgent.ifBlank { mobileChromeUa }, primary.customReferer)
                        }.getOrNull()
                        val ext = guessExtension(subProbe?.contentType?.ifBlank { primary.mimeType } ?: primary.mimeType, primary.url)
                        val name = sanitizeFileName(
                            if (primary.title.isNotBlank()) ensureExt(primary.title, ext)
                            else resolveFileName(primary.url, null, primary.mimeType)
                        )
                        val resolvedMime = subProbe?.contentType?.ifBlank { primary.mimeType } ?: primary.mimeType
                        return@use ProbedMediaInfo(
                            originalUrl = rawUrl,
                            resolvedUrl = subProbe?.finalUrl ?: primary.url,
                            fileName = name,
                            mimeType = resolvedMime,
                            category = FormatUtils.categorize(name, resolvedMime),
                            contentLength = subProbe?.contentLength ?: primary.estimatedBytes,
                            supportsRanges = subProbe?.acceptRanges ?: true,
                            sourcePlatform = platform,
                            extractedAlternatives = candidates,
                            customUserAgent = primary.customUserAgent.ifBlank { mobileChromeUa },
                            customReferer = primary.customReferer.ifBlank { finalUrl }
                        )
                    }
                }

                val fileName = resolveFileName(finalUrl, disposition, contentType)
                val mime = contentType.ifBlank { guessMimeFromName(fileName) }
                ProbedMediaInfo(
                    originalUrl = rawUrl,
                    resolvedUrl = finalUrl,
                    fileName = fileName,
                    mimeType = mime,
                    category = FormatUtils.categorize(fileName, mime),
                    contentLength = totalLength,
                    supportsRanges = supportsRange,
                    sourcePlatform = platform,
                    customUserAgent = mobileChromeUa
                )
            }
        }.getOrNull()

        if (getResult != null) return@withContext getResult

        val fallbackName = resolveFileName(normalizedUrl, null, "")
        val fallbackMime = guessMimeFromName(fallbackName)
        ProbedMediaInfo(
            originalUrl = rawUrl,
            resolvedUrl = normalizedUrl,
            fileName = fallbackName,
            mimeType = fallbackMime,
            category = FormatUtils.categorize(fallbackName, fallbackMime),
            contentLength = -1L,
            supportsRanges = false,
            sourcePlatform = platform,
            customUserAgent = mobileChromeUa
        )
    }

    // =========================================================================
    // YOUTUBE EXTRACTOR (InnerTube ANDROID_VR / IOS / ANDROID + HTML fallback)
    // =========================================================================

    fun extractYoutubeVideoId(url: String): String? {
        val cleaned = url.trim()
        runCatching {
            val uri = URI(normalizeUrl(cleaned))
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.path.orEmpty()
            if ("youtu.be" in host) {
                val seg = path.trimStart('/').substringBefore('/')
                if (seg.length == 11) return seg
            }
            if ("youtube.com" in host || "youtube-nocookie.com" in host) {
                val query = uri.rawQuery.orEmpty()
                query.split("&").forEach { pair ->
                    val kv = pair.split("=", limit = 2)
                    if (kv.size == 2 && kv[0] == "v") {
                        val v = URLDecoder.decode(kv[1], "UTF-8").take(11)
                        if (v.length == 11) return v
                    }
                }
                val pathMatch = Regex("""^/(?:shorts|embed|live|v)/([A-Za-z0-9_-]{11})""").find(path)
                if (pathMatch != null) return pathMatch.groupValues[1]
            }
        }
        return Regex("""(?:v=|youtu\.be/|/(?:shorts|embed|live|v)/)([A-Za-z0-9_-]{11})""")
            .find(cleaned)?.groupValues?.getOrNull(1)
    }

    private data class InnerTubeProfile(
        val clientName: String,
        val clientVersion: String,
        val userAgent: String,
        val deviceMake: String = "",
        val deviceModel: String = "",
        val osName: String = "Android",
        val osVersion: String = "14",
        val androidSdkVersion: Int? = 34,
        val clientNameId: String = "3"
    )

    private fun extractYouTubeInfo(rawUrl: String, normalizedUrl: String): ProbedMediaInfo? {
        val videoId = extractYoutubeVideoId(normalizedUrl) ?: return null

        val profiles = listOf(
            InnerTubeProfile(
                clientName = "ANDROID_VR",
                clientVersion = "1.57.29",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.57.29 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32,
                clientNameId = "28"
            ),
            InnerTubeProfile(
                clientName = "IOS",
                clientVersion = "19.45.4",
                userAgent = "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.1.0.22B83",
                androidSdkVersion = null,
                clientNameId = "5"
            ),
            InnerTubeProfile(
                clientName = "ANDROID",
                clientVersion = "19.44.38",
                userAgent = "com.google.android.youtube/19.44.38 (Linux; U; Android 14) gzip",
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                osName = "Android",
                osVersion = "14",
                androidSdkVersion = 34,
                clientNameId = "3"
            ),
            InnerTubeProfile(
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                userAgent = desktopChromeUa,
                osName = "Windows",
                osVersion = "10.0",
                androidSdkVersion = null,
                clientNameId = "85"
            )
        )

        for (profile in profiles) {
            val parsed = runCatching { queryYouTubeInnerTube(rawUrl, videoId, profile) }.getOrNull()
            if (parsed != null) return parsed
        }

        // Secondary fallback: scrape watch page ytInitialPlayerResponse
        return runCatching { extractYouTubeFromWatchHtml(rawUrl, videoId) }.getOrNull()
    }

    private fun queryYouTubeInnerTube(
        rawUrl: String,
        videoId: String,
        profile: InnerTubeProfile
    ): ProbedMediaInfo? {
        val clientObj = JSONObject().apply {
            put("clientName", profile.clientName)
            put("clientVersion", profile.clientVersion)
            put("hl", "en")
            put("gl", "US")
            if (profile.deviceMake.isNotBlank()) put("deviceMake", profile.deviceMake)
            if (profile.deviceModel.isNotBlank()) put("deviceModel", profile.deviceModel)
            if (profile.osName.isNotBlank()) put("osName", profile.osName)
            if (profile.osVersion.isNotBlank()) put("osVersion", profile.osVersion)
            if (profile.androidSdkVersion != null) put("androidSdkVersion", profile.androidSdkVersion)
        }
        val payload = JSONObject().apply {
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            put("context", JSONObject().apply {
                put("client", clientObj)
                if (profile.clientName == "TVHTML5_SIMPLY_EMBEDDED_PLAYER") {
                    put("thirdParty", JSONObject().apply { put("embedUrl", "https://www.youtube.com/") })
                }
            })
        }

        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", profile.userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", profile.clientNameId)
            .header("X-YouTube-Client-Version", profile.clientVersion)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/watch?v=$videoId")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val jsonStr = resp.body?.string().orEmpty()
            if (jsonStr.isBlank()) return null
            return parseYouTubePlayerJson(rawUrl, jsonStr, profile.userAgent)
        }
    }

    private fun extractYouTubeFromWatchHtml(rawUrl: String, videoId: String): ProbedMediaInfo? {
        val req = Request.Builder()
            .url("https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1")
            .get()
            .header("User-Agent", desktopChromeUa)
            .header("Accept-Language", "en-US,en;q=0.9")
            .build()

        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val html = readBodyLimited(resp, 4_000_000)
            val marker = "ytInitialPlayerResponse"
            val idx = html.indexOf(marker)
            if (idx < 0) return null
            val jsonStart = html.indexOf('{', idx)
            if (jsonStart < 0) return null
            val playerJson = extractBalancedJsonObject(html, jsonStart) ?: return null
            return parseYouTubePlayerJson(rawUrl, playerJson, desktopChromeUa)
        }
    }

    internal fun parseYouTubePlayerJson(
        rawUrl: String,
        jsonStr: String,
        clientUserAgent: String
    ): ProbedMediaInfo? {
        val root = JSONObject(jsonStr)
        val streamingData = root.optJSONObject("streamingData") ?: return null
        val rawTitle = root.optJSONObject("videoDetails")?.optString("title").orEmpty()
            .ifBlank { "youtube_video_${System.currentTimeMillis()}" }
        val cleanTitle = sanitizeFileName(rawTitle)

        val candidates = mutableListOf<DetectedMediaCandidate>()

        // 1. Combined audio + video progressive formats (best single-file playback)
        val formats = streamingData.optJSONArray("formats") ?: JSONArray()
        val muxedList = mutableListOf<Pair<Int, DetectedMediaCandidate>>()
        for (i in 0 until formats.length()) {
            val f = formats.optJSONObject(i) ?: continue
            val directUrl = f.optString("url")
            if (!directUrl.startsWith("http")) continue
            val mime = f.optString("mimeType").substringBefore(';').trim().ifBlank { "video/mp4" }
            val height = f.optInt("height", 0)
            val quality = f.optString("qualityLabel").ifBlank { if (height > 0) "${height}p" else "Video+Audio" }
            val contentLen = f.optString("contentLength").toLongOrNull() ?: -1L
            val ext = if (mime.contains("webm")) "webm" else "mp4"
            muxedList.add(
                height to DetectedMediaCandidate(
                    url = directUrl,
                    title = ensureExt("${cleanTitle}_$quality", ext),
                    mimeType = mime,
                    qualityLabel = "$quality (Video+Audio)",
                    estimatedBytes = contentLen,
                    customUserAgent = clientUserAgent,
                    customReferer = "https://www.youtube.com/"
                )
            )
        }
        muxedList.sortedByDescending { it.first }.forEach { candidates.add(it.second) }

        // 2. Adaptive formats (high-res video or clean M4A audio)
        val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
        val adaptiveVideos = mutableListOf<Pair<Int, DetectedMediaCandidate>>()
        val adaptiveAudios = mutableListOf<Pair<Int, DetectedMediaCandidate>>()
        for (i in 0 until adaptive.length()) {
            val f = adaptive.optJSONObject(i) ?: continue
            val directUrl = f.optString("url")
            if (!directUrl.startsWith("http")) continue
            val mime = f.optString("mimeType").substringBefore(';').trim()
            val contentLen = f.optString("contentLength").toLongOrNull() ?: -1L
            if (mime.startsWith("audio/")) {
                val bitrate = f.optInt("bitrate", 0)
                val ext = if (mime.contains("webm")) "webm" else "m4a"
                val kbps = if (bitrate > 0) "${bitrate / 1000}kbps" else "HQ"
                adaptiveAudios.add(
                    bitrate to DetectedMediaCandidate(
                        url = directUrl,
                        title = ensureExt("${cleanTitle}_audio", ext),
                        mimeType = mime,
                        qualityLabel = "Audio Only ($kbps ${ext.uppercase()})",
                        estimatedBytes = contentLen,
                        customUserAgent = clientUserAgent,
                        customReferer = "https://www.youtube.com/"
                    )
                )
            } else if (mime.startsWith("video/mp4")) {
                val height = f.optInt("height", 0)
                val qLabel = f.optString("qualityLabel").ifBlank { "${height}p" }
                adaptiveVideos.add(
                    height to DetectedMediaCandidate(
                        url = directUrl,
                        title = ensureExt("${cleanTitle}_${qLabel}_video", "mp4"),
                        mimeType = mime,
                        qualityLabel = "$qLabel Video Stream (No Audio)",
                        estimatedBytes = contentLen,
                        customUserAgent = clientUserAgent,
                        customReferer = "https://www.youtube.com/"
                    )
                )
            }
        }
        adaptiveAudios.sortedByDescending { it.first }.take(2).forEach { candidates.add(it.second) }
        adaptiveVideos.sortedByDescending { it.first }.take(3).forEach { candidates.add(it.second) }

        val primary = candidates.firstOrNull() ?: return null
        val subProbe = if (primary.estimatedBytes <= 0L) {
            runCatching { probeDirectOnly(primary.url, clientUserAgent, "https://www.youtube.com/") }.getOrNull()
        } else null

        val fileSize = if (primary.estimatedBytes > 0L) primary.estimatedBytes else (subProbe?.contentLength ?: -1L)
        return ProbedMediaInfo(
            originalUrl = rawUrl,
            resolvedUrl = primary.url,
            fileName = sanitizeFileName(primary.title),
            mimeType = primary.mimeType,
            category = FormatUtils.categorize(primary.title, primary.mimeType),
            contentLength = fileSize,
            supportsRanges = subProbe?.acceptRanges ?: true,
            sourcePlatform = "YouTube",
            extractedAlternatives = candidates,
            customUserAgent = clientUserAgent,
            customReferer = "https://www.youtube.com/"
        )
    }

    // =========================================================================
    // FACEBOOK EXTRACTOR (fb.watch, /reel/, /videos/, /share/v/, mbasic)
    // =========================================================================

    private fun extractFacebookInfo(rawUrl: String, normalizedUrl: String): ProbedMediaInfo? {
        val candidates = LinkedHashMap<String, DetectedMediaCandidate>()
        var pageTitle = "facebook_video_${System.currentTimeMillis()}"

        val htmlResponses = mutableListOf<Pair<String, String>>()

        // Try desktop Facebook URL first (usually contains browser_native_hd_url / playable_url JSON)
        runCatching {
            val req = Request.Builder()
                .url(normalizedUrl)
                .get()
                .header("User-Agent", desktopChromeUa)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-Fetch-Dest", "document")
                .header("Sec-Fetch-Mode", "navigate")
                .header("Sec-Fetch-Site", "none")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    htmlResponses.add(resp.request.url.toString() to readBodyLimited(resp, 4_000_000))
                }
            }
        }

        for ((finalUrl, html) in htmlResponses) {
            val extracted = extractFacebookFromHtml(html, finalUrl)
            extracted.forEach { cand ->
                if (!candidates.containsKey(cand.url)) {
                    candidates[cand.url] = cand
                    if (cand.title.isNotBlank()) pageTitle = cand.title
                }
            }
        }

        // Secondary fallback via mbasic.facebook.com (/video_redirect/?src=...)
        if (candidates.isEmpty()) {
            runCatching {
                val resolvedTarget = htmlResponses.firstOrNull()?.first ?: normalizedUrl
                val mbasicUrl = resolvedTarget
                    .replace("://www.facebook.com", "://mbasic.facebook.com")
                    .replace("://m.facebook.com", "://mbasic.facebook.com")
                if ("mbasic.facebook.com" in mbasicUrl) {
                    val req = Request.Builder()
                        .url(mbasicUrl)
                        .get()
                        .header("User-Agent", mobileChromeUa)
                        .header("Accept", "text/html,application/xhtml+xml")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val html = readBodyLimited(resp, 2_000_000)
                        extractFacebookFromHtml(html, resp.request.url.toString()).forEach { cand ->
                            candidates.putIfAbsent(cand.url, cand)
                        }
                    }
                }
            }
        }

        val ordered = candidates.values.toList()
        val primary = ordered.firstOrNull() ?: return null
        val subProbe = runCatching {
            probeDirectOnly(primary.url, desktopChromeUa, "https://www.facebook.com/")
        }.getOrNull()

        return ProbedMediaInfo(
            originalUrl = rawUrl,
            resolvedUrl = subProbe?.finalUrl ?: primary.url,
            fileName = ensureExt(sanitizeFileName(pageTitle), "mp4"),
            mimeType = subProbe?.contentType?.ifBlank { "video/mp4" } ?: "video/mp4",
            category = com.example.data.model.MediaCategory.VIDEO,
            contentLength = subProbe?.contentLength ?: -1L,
            supportsRanges = subProbe?.acceptRanges ?: true,
            sourcePlatform = "Facebook",
            extractedAlternatives = ordered,
            customUserAgent = desktopChromeUa,
            customReferer = "https://www.facebook.com/"
        )
    }

    internal fun extractFacebookFromHtml(html: String, baseUrl: String): List<DetectedMediaCandidate> {
        val results = LinkedHashMap<String, DetectedMediaCandidate>()
        val rawTitle = Regex("""<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)
            ?: Regex("<title>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)
            ?: "facebook_video"
        val cleanTitle = sanitizeFileName(unescapeHtmlAndJson(rawTitle).take(60).ifBlank { "facebook_video" })

        val weightedPatterns = listOf(
            "HD Video (MP4)" to Regex(""""browser_native_hd_url"\s*:\s*"([^"]+)""""),
            "HD Video (MP4)" to Regex(""""playable_url_quality_hd"\s*:\s*"([^"]+)""""),
            "HD Video (MP4)" to Regex("""hd_src\s*:\s*"([^"]+)""""),
            "SD Video (MP4)" to Regex(""""browser_native_sd_url"\s*:\s*"([^"]+)""""),
            "SD Video (MP4)" to Regex(""""playable_url"\s*:\s*"([^"]+)""""),
            "SD Video (MP4)" to Regex("""sd_src\s*:\s*"([^"]+)""""),
            "Meta Video (MP4)" to Regex("""<meta[^>]+(?:property|name)=["']og:video(?::secure_url|:url)?["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )

        for ((label, regex) in weightedPatterns) {
            regex.findAll(html).forEach { m ->
                val raw = unescapeHtmlAndJson(m.groupValues[1])
                if (raw.startsWith("http") && ".js" !in raw && ".css" !in raw) {
                    results.putIfAbsent(
                        raw,
                        DetectedMediaCandidate(
                            url = raw,
                            title = ensureExt(cleanTitle, "mp4"),
                            mimeType = "video/mp4",
                            qualityLabel = label,
                            customUserAgent = desktopChromeUa,
                            customReferer = "https://www.facebook.com/"
                        )
                    )
                }
            }
        }

        // mbasic video_redirect/?src=<encoded_url>
        Regex("""/video_redirect/\?src=([^"&\s<>]+)""").findAll(html).forEach { m ->
            val decoded = runCatching { URLDecoder.decode(m.groupValues[1], "UTF-8") }.getOrNull()
            if (!decoded.isNullOrBlank() && decoded.startsWith("http")) {
                results.putIfAbsent(
                    decoded,
                    DetectedMediaCandidate(
                        url = decoded,
                        title = ensureExt(cleanTitle, "mp4"),
                        mimeType = "video/mp4",
                        qualityLabel = "Direct Video (MP4)",
                        customUserAgent = mobileChromeUa,
                        customReferer = baseUrl
                    )
                )
            }
        }

        return results.values.toList()
    }

    // =========================================================================
    // TIKTOK EXTRACTOR (HTML JSON rehydration + CookieJar + fallback API)
    // =========================================================================

    private fun extractTikTokInfo(rawUrl: String, normalizedUrl: String): ProbedMediaInfo? {
        val candidates = LinkedHashMap<String, DetectedMediaCandidate>()
        var videoTitle = "tiktok_video_${System.currentTimeMillis()}"
        var finalShareUrl = normalizedUrl

        // 1. Direct HTML scrape with CookieJar
        runCatching {
            val req = Request.Builder()
                .url(normalizedUrl)
                .get()
                .header("User-Agent", desktopChromeUa)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Referer", "https://www.tiktok.com/")
                .build()
            client.newCall(req).execute().use { resp ->
                finalShareUrl = resp.request.url.toString()
                if (resp.isSuccessful) {
                    val html = readBodyLimited(resp, 4_000_000)
                    extractTikTokFromHtml(html).forEach { cand ->
                        candidates.putIfAbsent(cand.url, cand)
                        if (cand.title.isNotBlank()) videoTitle = cand.title
                    }
                }
            }
        }

        // 2. Fallback to TikWM public resolver if TikTok served JS WAF challenge
        if (candidates.isEmpty()) {
            runCatching {
                val encoded = URLEncoder.encode(finalShareUrl, "UTF-8")
                val apiReq = Request.Builder()
                    .url("https://www.tikwm.com/api/?url=$encoded&hd=1")
                    .get()
                    .header("User-Agent", mobileChromeUa)
                    .header("Accept", "application/json")
                    .build()
                client.newCall(apiReq).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val json = JSONObject(resp.body?.string().orEmpty())
                        val data = json.optJSONObject("data")
                        if (data != null) {
                            val title = sanitizeFileName(data.optString("title").take(60).ifBlank { videoTitle })
                            videoTitle = title
                            val hdPlay = data.optString("hdplay")
                            val play = data.optString("play")
                            val music = data.optString("music")
                            if (hdPlay.startsWith("http")) {
                                candidates[hdPlay] = DetectedMediaCandidate(
                                    url = hdPlay,
                                    title = ensureExt("${title}_HD", "mp4"),
                                    mimeType = "video/mp4",
                                    qualityLabel = "HD No-Watermark (MP4)",
                                    customUserAgent = mobileChromeUa,
                                    customReferer = "https://www.tiktok.com/"
                                )
                            }
                            if (play.startsWith("http")) {
                                candidates.putIfAbsent(
                                    play,
                                    DetectedMediaCandidate(
                                        url = play,
                                        title = ensureExt(title, "mp4"),
                                        mimeType = "video/mp4",
                                        qualityLabel = "Standard (MP4)",
                                        customUserAgent = mobileChromeUa,
                                        customReferer = "https://www.tiktok.com/"
                                    )
                                )
                            }
                            if (music.startsWith("http")) {
                                candidates.putIfAbsent(
                                    music,
                                    DetectedMediaCandidate(
                                        url = music,
                                        title = ensureExt("${title}_audio", "mp3"),
                                        mimeType = "audio/mpeg",
                                        qualityLabel = "TikTok Sound (MP3)",
                                        customUserAgent = mobileChromeUa,
                                        customReferer = "https://www.tiktok.com/"
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        val ordered = candidates.values.toList()
        val primary = ordered.firstOrNull() ?: return null
        val subProbe = runCatching {
            probeDirectOnly(primary.url, primary.customUserAgent.ifBlank { desktopChromeUa }, "https://www.tiktok.com/")
        }.getOrNull()

        return ProbedMediaInfo(
            originalUrl = rawUrl,
            resolvedUrl = subProbe?.finalUrl ?: primary.url,
            fileName = ensureExt(sanitizeFileName(videoTitle), if (primary.mimeType.startsWith("audio/")) "mp3" else "mp4"),
            mimeType = subProbe?.contentType?.ifBlank { primary.mimeType } ?: primary.mimeType,
            category = FormatUtils.categorize(primary.title, primary.mimeType),
            contentLength = subProbe?.contentLength ?: -1L,
            supportsRanges = subProbe?.acceptRanges ?: true,
            sourcePlatform = "TikTok",
            extractedAlternatives = ordered,
            customUserAgent = primary.customUserAgent.ifBlank { desktopChromeUa },
            customReferer = "https://www.tiktok.com/"
        )
    }

    internal fun extractTikTokFromHtml(html: String): List<DetectedMediaCandidate> {
        val results = LinkedHashMap<String, DetectedMediaCandidate>()
        var cleanTitle = "tiktok_video"

        // Try parsing __UNIVERSAL_DATA_FOR_REHYDRATION__ JSON script
        val uniMatch = Regex(
            """<script[^>]+id=["']__UNIVERSAL_DATA_FOR_REHYDRATION__["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        ).find(html)?.groupValues?.getOrNull(1)

        if (!uniMatch.isNullOrBlank()) {
            runCatching {
                val root = JSONObject(uniMatch)
                val defaultScope = root.optJSONObject("__DEFAULT_SCOPE__")
                val videoDetail = defaultScope?.optJSONObject("webapp.video-detail")
                val itemStruct = videoDetail?.optJSONObject("itemInfo")?.optJSONObject("itemStruct")
                if (itemStruct != null) {
                    val desc = itemStruct.optString("desc").trim()
                    if (desc.isNotBlank()) cleanTitle = sanitizeFileName(desc.take(60))
                    val video = itemStruct.optJSONObject("video")
                    if (video != null) {
                        val downloadAddr = video.optString("downloadAddr")
                        val playAddr = video.optString("playAddr")
                        if (downloadAddr.startsWith("http")) {
                            results[downloadAddr] = DetectedMediaCandidate(
                                url = downloadAddr,
                                title = ensureExt(cleanTitle, "mp4"),
                                mimeType = "video/mp4",
                                qualityLabel = "HD Video (MP4)",
                                customUserAgent = desktopChromeUa,
                                customReferer = "https://www.tiktok.com/"
                            )
                        }
                        if (playAddr.startsWith("http")) {
                            results.putIfAbsent(
                                playAddr,
                                DetectedMediaCandidate(
                                    url = playAddr,
                                    title = ensureExt(cleanTitle, "mp4"),
                                    mimeType = "video/mp4",
                                    qualityLabel = "Stream Video (MP4)",
                                    customUserAgent = desktopChromeUa,
                                    customReferer = "https://www.tiktok.com/"
                                )
                            )
                        }
                    }
                    val musicUrl = itemStruct.optJSONObject("music")?.optString("playUrl").orEmpty()
                    if (musicUrl.startsWith("http")) {
                        results.putIfAbsent(
                            musicUrl,
                            DetectedMediaCandidate(
                                url = musicUrl,
                                title = ensureExt("${cleanTitle}_audio", "mp3"),
                                mimeType = "audio/mpeg",
                                qualityLabel = "Original Audio (MP3)",
                                customUserAgent = desktopChromeUa,
                                customReferer = "https://www.tiktok.com/"
                            )
                        )
                    }
                }
            }
        }

        // Regex fallback on raw JSON fields inside HTML
        if (results.isEmpty()) {
            listOf(
                "HD Video (MP4)" to Regex(""""downloadAddr"\s*:\s*"([^"]+)""""),
                "Stream Video (MP4)" to Regex(""""playAddr"\s*:\s*"([^"]+)"""")
            ).forEach { (label, regex) ->
                regex.findAll(html).forEach { match ->
                    val decodedUrl = unescapeHtmlAndJson(match.groupValues[1])
                    if (decodedUrl.startsWith("http")) {
                        results.putIfAbsent(
                            decodedUrl,
                            DetectedMediaCandidate(
                                url = decodedUrl,
                                title = ensureExt(cleanTitle, "mp4"),
                                mimeType = "video/mp4",
                                qualityLabel = label,
                                customUserAgent = desktopChromeUa,
                                customReferer = "https://www.tiktok.com/"
                            )
                        )
                    }
                }
            }
        }

        return results.values.toList()
    }

    // =========================================================================
    // GENERIC HTML MEDIA SCRAPER & SHARED UTILITIES
    // =========================================================================

    private fun probeDirectOnly(
        url: String,
        userAgent: String = mobileChromeUa,
        referer: String = ""
    ): ProbeHeaderResult? {
        val builder = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", userAgent)
        if (referer.isNotBlank()) builder.header("Referer", referer)

        val headRes = runCatching {
            client.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                ProbeHeaderResult(
                    finalUrl = resp.request.url.toString(),
                    contentType = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty(),
                    contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L,
                    acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true,
                    disposition = resp.header("Content-Disposition")
                )
            }
        }.getOrNull()

        if (headRes != null && headRes.contentLength > 0L) return headRes

        // Fallback bytes=0-0 GET if CDN ignores HEAD
        return runCatching {
            val getReq = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", userAgent)
                .header("Range", "bytes=0-0")
            if (referer.isNotBlank()) getReq.header("Referer", referer)
            client.newCall(getReq.build()).execute().use { resp ->
                if (!resp.isSuccessful && resp.code != 206) return@use headRes
                val contentRange = resp.header("Content-Range")
                val totalFromRange = contentRange?.substringAfter('/')?.toLongOrNull()
                val len = totalFromRange ?: resp.header("Content-Length")?.toLongOrNull() ?: -1L
                ProbeHeaderResult(
                    finalUrl = resp.request.url.toString(),
                    contentType = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty(),
                    contentLength = len,
                    acceptRanges = resp.code == 206 || resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true,
                    disposition = resp.header("Content-Disposition")
                )
            }
        }.getOrNull() ?: headRes
    }

    private fun checkRangeSupport(url: String): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", mobileChromeUa)
                .header("Range", "bytes=0-0")
                .build()
            client.newCall(req).execute().use { it.code == 206 }
        }.getOrDefault(false)
    }

    fun extractMediaFromHtml(html: String, baseUrl: String): List<DetectedMediaCandidate> {
        val found = LinkedHashMap<String, DetectedMediaCandidate>()
        val pageTitle = Regex("<title>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(html)?.groupValues?.getOrNull(1)?.trim()?.take(60).orEmpty()

        val ogTitle = Regex(
            """<meta[^>]+(?:property|name)=["'](?:og:title|twitter:title)["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        val bestTitle = sanitizeFileName(unescapeHtmlAndJson(ogTitle.ifBlank { pageTitle }).ifBlank { "media_capture" })

        val metaVideoPatterns = listOf(
            Regex("""<meta[^>]+(?:property|name)=["'](?:og:video(?::secure_url|:url)?|twitter:player:stream)["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<video[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<source[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<audio[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex(""""contentUrl"\s*:\s*"([^"]+)"""", RegexOption.IGNORE_CASE),
            Regex("""https?://[^\s"'<>\\]+\.(?:mp4|webm|mkv|mov|mp3|m4a|aac|flac|wav|ogg)(?:\?[^\s"'<>\\]*)?""", RegexOption.IGNORE_CASE)
        )

        for (pattern in metaVideoPatterns) {
            pattern.findAll(html).forEach { match ->
                val rawLink = unescapeHtmlAndJson(match.groupValues.lastOrNull().orEmpty())
                val resolved = resolveRelativeUrl(baseUrl, rawLink)
                if (resolved.startsWith("http") && !resolved.endsWith(".js") && !resolved.endsWith(".css")) {
                    val mime = guessMimeFromName(resolved)
                    if (!found.containsKey(resolved)) {
                        found[resolved] = DetectedMediaCandidate(
                            url = resolved,
                            title = bestTitle,
                            mimeType = mime,
                            qualityLabel = inferQualityLabel(resolved)
                        )
                    }
                }
            }
        }

        // Fallback to og:image if no video/audio stream was found
        if (found.isEmpty()) {
            Regex("""<meta[^>]+(?:property|name)=["']og:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.getOrNull(1)?.let { img ->
                    val resolved = resolveRelativeUrl(baseUrl, unescapeHtmlAndJson(img))
                    if (resolved.startsWith("http")) {
                        found[resolved] = DetectedMediaCandidate(
                            url = resolved,
                            title = bestTitle,
                            mimeType = guessMimeFromName(resolved).ifBlank { "image/jpeg" },
                            qualityLabel = "Preview Image"
                        )
                    }
                }
        }

        return found.values.toList()
    }

    fun detectPlatform(url: String): String {
        val host = runCatching { URI(normalizeUrl(url)).host?.lowercase().orEmpty() }
            .getOrDefault(url.lowercase())
        return when {
            "youtube.com" in host || "youtu.be" in host || "youtube-nocookie.com" in host -> "YouTube"
            "instagram.com" in host -> "Instagram"
            "tiktok.com" in host -> "TikTok"
            "twitter.com" in host || "x.com" in host -> "X (Twitter)"
            "facebook.com" in host || "fb.watch" in host || "fb.com" in host -> "Facebook"
            "vimeo.com" in host -> "Vimeo"
            "reddit.com" in host || "redd.it" in host -> "Reddit"
            "soundcloud.com" in host -> "SoundCloud"
            "github.com" in host || "githubusercontent.com" in host -> "GitHub"
            "archive.org" in host -> "Internet Archive"
            else -> host.removePrefix("www.").ifBlank { "Direct URL" }
        }
    }

    private fun readBodyLimited(resp: okhttp3.Response, maxBytes: Int): String {
        val body = resp.body ?: return ""
        val source = body.source()
        source.request(maxBytes.toLong())
        val bytesToRead = minOf(source.buffer.size, maxBytes.toLong()).toInt()
        return if (bytesToRead > 0) source.buffer.clone().readUtf8(bytesToRead.toLong()) else ""
    }

    private fun extractBalancedJsonObject(text: String, startIndex: Int): String? {
        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIndex until text.length) {
            val ch = text[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == '{') depth++
                else if (ch == '}') {
                    depth--
                    if (depth == 0) {
                        return text.substring(startIndex, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun unescapeHtmlAndJson(raw: String): String {
        return raw
            .replace("\\u0026", "&")
            .replace("\\u002F", "/")
            .replace("\\u002f", "/")
            .replace("\\u003D", "=")
            .replace("\\u003d", "=")
            .replace("\\u0025", "%")
            .replace("\\/", "/")
            .replace("&amp;", "&")
    }

    private fun ensureExt(name: String, ext: String): String {
        val clean = sanitizeFileName(name)
        return if (clean.contains(".") && clean.substringAfterLast('.').length in 2..5) clean else "$clean.$ext"
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        return runCatching {
            URI(baseUrl).resolve(relative).toString()
        }.getOrDefault(relative)
    }

    private fun inferQualityLabel(url: String): String {
        val lower = url.lowercase()
        return when {
            "2160" in lower || "4k" in lower -> "4K UHD"
            "1080" in lower -> "1080p HD"
            "720" in lower -> "720p HD"
            "480" in lower -> "480p"
            "320" in lower -> "320kbps Audio"
            ".mp3" in lower || ".m4a" in lower || ".flac" in lower -> "High Quality Audio"
            else -> "Original Quality"
        }
    }

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed
        else "https://$trimmed"
    }

    fun isLikelyUrl(text: String): Boolean {
        val t = text.trim()
        return (t.startsWith("http://") || t.startsWith("https://")) && t.contains(".") && !t.contains(" ")
    }

    fun isDirectMediaUrl(url: String): Boolean {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return clean.endsWithAny(
            ".mp4", ".webm", ".mkv", ".mov", ".avi", ".m4v", ".m3u8",
            ".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus",
            ".zip", ".rar", ".7z", ".tar", ".gz", ".pdf", ".apk",
            ".jpg", ".jpeg", ".png", ".webp", ".gif"
        )
    }

    private fun String.endsWithAny(vararg suffixes: String): Boolean = suffixes.any { this.endsWith(it) }

    fun resolveFileName(url: String, contentDisposition: String?, mimeType: String): String {
        if (!contentDisposition.isNullOrBlank()) {
            val utf8Match = Regex("""filename\*\s*=\s*UTF-8''([^;\r\n]+)""", RegexOption.IGNORE_CASE)
                .find(contentDisposition)?.groupValues?.getOrNull(1)
            if (!utf8Match.isNullOrBlank()) {
                return sanitizeFileName(URLDecoder.decode(utf8Match, "UTF-8"))
            }
            val stdMatch = Regex("""filename\s*=\s*"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)
                .find(contentDisposition)?.groupValues?.getOrNull(1)
            if (!stdMatch.isNullOrBlank()) {
                return sanitizeFileName(stdMatch)
            }
        }

        val uriPath = runCatching { URI(normalizeUrl(url)).path }.getOrNull().orEmpty()
        val lastSeg = uriPath.trimEnd('/').substringAfterLast('/', "")
        val candidate = if (lastSeg.isNotBlank()) {
            runCatching { URLDecoder.decode(lastSeg, "UTF-8") }.getOrDefault(lastSeg)
        } else {
            "venushan_${System.currentTimeMillis()}"
        }

        val clean = sanitizeFileName(candidate)
        return if (clean.contains(".")) clean else "$clean.${guessExtension(mimeType, url)}"
    }

    fun guessMimeFromName(nameOrUrl: String): String {
        val ext = nameOrUrl.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return "application/octet-stream"
        val mapped = runCatching {
            android.webkit.MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)
        }.getOrNull()
        return mapped ?: when (ext) {
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "flac" -> "audio/flac"
            "zip" -> "application/zip"
            "apk" -> "application/vnd.android.package-archive"
            else -> "application/octet-stream"
        }
    }

    private fun guessExtension(mimeType: String, url: String): String {
        val fromMime = runCatching {
            android.webkit.MimeTypeMap.getSingleton()?.getExtensionFromMimeType(mimeType.lowercase())
        }.getOrNull()
        if (!fromMime.isNullOrBlank()) return fromMime
        val fromUrl = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (fromUrl.length in 2..5 && fromUrl.all { it.isLetterOrDigit() }) return fromUrl
        return when {
            mimeType.contains("video/webm") -> "webm"
            mimeType.contains("video") -> "mp4"
            mimeType.contains("audio/mpeg") -> "mp3"
            mimeType.contains("audio") -> "m4a"
            mimeType.contains("image") -> "jpg"
            mimeType.contains("pdf") -> "pdf"
            mimeType.contains("zip") -> "zip"
            else -> "bin"
        }
    }

    fun sanitizeFileName(input: String): String {
        return input.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_")
            .trim()
            .ifBlank { "venushan_file_${System.currentTimeMillis()}" }
            .take(120)
    }

    private data class ProbeHeaderResult(
        val finalUrl: String,
        val contentType: String,
        val contentLength: Long,
        val acceptRanges: Boolean,
        val disposition: String?
    )
}
