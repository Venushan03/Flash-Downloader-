package com.example.engine

import android.net.Uri
import android.webkit.MimeTypeMap
import com.example.data.model.DetectedMediaCandidate
import com.example.data.model.FormatUtils
import com.example.data.model.ProbedMediaInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLDecoder
import java.util.concurrent.TimeUnit

class UrlProbeAndExtractor(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
) {
    private val browserUserAgent =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    suspend fun probeUrl(rawUrl: String): ProbedMediaInfo = withContext(Dispatchers.IO) {
        val normalizedUrl = normalizeUrl(rawUrl)
        val platform = detectPlatform(normalizedUrl)

        // 1. Try HEAD request first for fast direct file inspection
        val headInfo = runCatching {
            val headReq = Request.Builder()
                .url(normalizedUrl)
                .head()
                .header("User-Agent", browserUserAgent)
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

        // 2. If HEAD didn't give full range or returned HTML, do a Range 0-0 / small GET probe
        val isHtmlPage = headInfo?.contentType?.contains("text/html", ignoreCase = true) == true ||
            headInfo == null

        if (!isHtmlPage && headInfo != null) {
            val resolvedFileName = resolveFileName(headInfo.finalUrl, headInfo.disposition, headInfo.contentType)
            val mime = headInfo.contentType.ifBlank { guessMimeFromName(resolvedFileName) }
            // Double-check range support with bytes=0-0 if server omitted Accept-Ranges
            val supportsRange = if (headInfo.acceptRanges) true else checkRangeSupport(headInfo.finalUrl)
            return@withContext ProbedMediaInfo(
                originalUrl = rawUrl,
                resolvedUrl = headInfo.finalUrl,
                fileName = resolvedFileName,
                mimeType = mime,
                category = FormatUtils.categorize(resolvedFileName, mime),
                contentLength = headInfo.contentLength,
                supportsRanges = supportsRange,
                sourcePlatform = platform
            )
        }

        // 3. Probe with GET (supports servers blocking HEAD or HTML pages with embedded media)
        val getResult = runCatching {
            val req = Request.Builder()
                .url(normalizedUrl)
                .get()
                .header("User-Agent", browserUserAgent)
                .header("Range", "bytes=0-131071") // Fetch first 128 KB for HTML/meta parsing or Content-Range check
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
                    val html = resp.body?.string().orEmpty().take(250_000)
                    val candidates = extractMediaFromHtml(html, finalUrl)
                    val primary = candidates.firstOrNull()
                    if (primary != null) {
                        val subProbe = runCatching { probeDirectOnly(primary.url) }.getOrNull()
                        val name = sanitizeFileName(
                            if (primary.title.isNotBlank()) "${primary.title}.${guessExtension(primary.mimeType, primary.url)}"
                            else resolveFileName(primary.url, null, primary.mimeType)
                        )
                        return@use ProbedMediaInfo(
                            originalUrl = rawUrl,
                            resolvedUrl = subProbe?.finalUrl ?: primary.url,
                            fileName = name,
                            mimeType = subProbe?.contentType?.ifBlank { primary.mimeType } ?: primary.mimeType,
                            category = FormatUtils.categorize(name, primary.mimeType),
                            contentLength = subProbe?.contentLength ?: primary.estimatedBytes,
                            supportsRanges = subProbe?.acceptRanges ?: false,
                            sourcePlatform = platform,
                            extractedAlternatives = candidates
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
                    sourcePlatform = platform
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
            sourcePlatform = platform
        )
    }

    private fun probeDirectOnly(url: String): ProbeHeaderResult? {
        val req = Request.Builder()
            .url(url)
            .head()
            .header("User-Agent", browserUserAgent)
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            ProbeHeaderResult(
                finalUrl = resp.request.url.toString(),
                contentType = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty(),
                contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L,
                acceptRanges = resp.header("Accept-Ranges")?.contains("bytes", ignoreCase = true) == true,
                disposition = resp.header("Content-Disposition")
            )
        }
    }

    private fun checkRangeSupport(url: String): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", browserUserAgent)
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

        val bestTitle = sanitizeFileName(ogTitle.ifBlank { pageTitle }.ifBlank { "media_capture" })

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
                val rawLink = match.groupValues.lastOrNull()?.replace("\\u0026", "&")?.replace("\\/", "/") ?: return@forEach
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
                    val resolved = resolveRelativeUrl(baseUrl, img)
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
        val host = Uri.parse(url).host?.lowercase().orEmpty()
        return when {
            "youtube.com" in host || "youtu.be" in host -> "YouTube"
            "instagram.com" in host -> "Instagram"
            "tiktok.com" in host -> "TikTok"
            "twitter.com" in host || "x.com" in host -> "X (Twitter)"
            "facebook.com" in host || "fb.watch" in host -> "Facebook"
            "vimeo.com" in host -> "Vimeo"
            "reddit.com" in host || "redd.it" in host -> "Reddit"
            "soundcloud.com" in host -> "SoundCloud"
            "github.com" in host || "githubusercontent.com" in host -> "GitHub"
            "archive.org" in host -> "Internet Archive"
            else -> host.removePrefix("www.").ifBlank { "Direct URL" }
        }
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        return runCatching {
            java.net.URI(baseUrl).resolve(relative).toString()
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

        val uriPath = Uri.parse(url).lastPathSegment
        val candidate = if (!uriPath.isNullOrBlank() && uriPath != "/") {
            URLDecoder.decode(uriPath, "UTF-8")
        } else {
            "venushan_${System.currentTimeMillis()}"
        }

        val clean = sanitizeFileName(candidate)
        return if (clean.contains(".")) clean else "$clean.${guessExtension(mimeType, url)}"
    }

    fun guessMimeFromName(nameOrUrl: String): String {
        val ext = nameOrUrl.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (ext.isBlank()) return "application/octet-stream"
        val mapped = runCatching { MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext) }.getOrNull()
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
        val fromMime = runCatching { MimeTypeMap.getSingleton()?.getExtensionFromMimeType(mimeType.lowercase()) }.getOrNull()
        if (!fromMime.isNullOrBlank()) return fromMime
        val fromUrl = url.substringBefore('?').substringAfterLast('.', "").lowercase()
        if (fromUrl.length in 2..5 && fromUrl.all { it.isLetterOrDigit() }) return fromUrl
        return when {
            mimeType.contains("video") -> "mp4"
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
