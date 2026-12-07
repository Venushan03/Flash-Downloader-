package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.db.DownloadDao
import com.example.data.model.DownloadEntity
import com.example.data.model.DownloadStatus
import com.example.data.model.MediaCategory
import com.example.data.prefs.AppSettings
import com.example.service.DownloadForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class SegmentedDownloadEngine(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val probeExtractor: UrlProbeAndExtractor
) {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val client = OkHttpClient.Builder()
        .cookieJar(probeExtractor.cookieJar)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var currentSettings: AppSettings = AppSettings()

    @Volatile
    private var concurrencySemaphore = Semaphore(3)

    private val _totalActiveSpeed = MutableStateFlow(0L)
    val totalActiveSpeed: StateFlow<Long> = _totalActiveSpeed.asStateFlow()

    private val perDownloadSpeeds = ConcurrentHashMap<String, Long>()

    fun updateSettings(settings: AppSettings) {
        val oldMax = currentSettings.maxConcurrentDownloads
        currentSettings = settings
        if (oldMax != settings.maxConcurrentDownloads) {
            concurrencySemaphore = Semaphore(settings.maxConcurrentDownloads.coerceIn(1, 6))
        }
    }

    fun getVaultRootDir(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        return File(base, "VenushanVault").apply { mkdirs() }
    }

    private fun getPartsDir(downloadId: String): File {
        return File(context.cacheDir, "parts_$downloadId").apply { mkdirs() }
    }

    fun getCategoryDir(category: MediaCategory): File {
        return File(getVaultRootDir(), category.displayName).apply { mkdirs() }
    }

    suspend fun enqueueDownload(
        rawUrl: String,
        preferredFileName: String? = null,
        segmentOverride: Int? = null,
        customUserAgent: String = "",
        customReferer: String = ""
    ): String {
        val id = UUID.randomUUID().toString()
        val settings = currentSettings
        val initialSegments = (segmentOverride ?: if (settings.turboMode) settings.maxSegments else 1)
            .coerceIn(1, 32)

        val placeholder = DownloadEntity(
            id = id,
            url = rawUrl.trim(),
            fileName = preferredFileName?.ifBlank { null } ?: "Probing media...",
            mimeType = "application/octet-stream",
            category = MediaCategory.OTHER,
            totalBytes = -1L,
            downloadedBytes = 0L,
            status = DownloadStatus.PROBING,
            segmentCount = initialSegments,
            sourcePlatform = probeExtractor.detectPlatform(rawUrl),
            customUserAgent = customUserAgent,
            customReferer = customReferer
        )
        downloadDao.upsert(placeholder)
        DownloadForegroundService.startOrUpdate(context)

        startJob(id, initialSegments)
        return id
    }

    fun resumeDownload(id: String) {
        if (activeJobs[id]?.isActive == true) return
        scope.launch {
            val item = downloadDao.getById(id) ?: return@launch
            downloadDao.upsert(item.copy(status = DownloadStatus.QUEUED, errorMessage = null))
            DownloadForegroundService.startOrUpdate(context)
            startJob(id, item.segmentCount)
        }
    }

    fun pauseDownload(id: String) {
        activeJobs[id]?.cancel(CancellationException("Paused by user"))
        activeJobs.remove(id)
        perDownloadSpeeds.remove(id)
        recomputeGlobalSpeed()
        scope.launch {
            val item = downloadDao.getById(id) ?: return@launch
            if (item.status == DownloadStatus.DOWNLOADING ||
                item.status == DownloadStatus.PROBING ||
                item.status == DownloadStatus.QUEUED
            ) {
                downloadDao.upsert(
                    item.copy(
                        status = DownloadStatus.PAUSED,
                        speedBytesPerSec = 0L,
                        etaSeconds = -1L
                    )
                )
            }
            DownloadForegroundService.startOrUpdate(context)
        }
    }

    fun pauseAll() {
        val keys = activeJobs.keys.toList()
        keys.forEach { pauseDownload(it) }
    }

    fun cancelAndDelete(id: String, deleteFile: Boolean = true) {
        activeJobs[id]?.cancel(CancellationException("Canceled by user"))
        activeJobs.remove(id)
        perDownloadSpeeds.remove(id)
        recomputeGlobalSpeed()
        scope.launch {
            val item = downloadDao.getById(id)
            if (item != null && deleteFile && item.localPath.isNotBlank()) {
                runCatching { File(item.localPath).delete() }
            }
            getPartsDir(id).deleteRecursively()
            downloadDao.deleteById(id)
            DownloadForegroundService.startOrUpdate(context)
        }
    }

    private fun startJob(id: String, requestedSegments: Int) {
        val job = scope.launch {
            try {
                concurrencySemaphore.withPermit {
                    executeDownload(id, requestedSegments)
                }
            } catch (_: CancellationException) {
                // Handled by pause/cancel
            } catch (t: Throwable) {
                perDownloadSpeeds.remove(id)
                recomputeGlobalSpeed()
                val existing = downloadDao.getById(id)
                if (existing != null && existing.status != DownloadStatus.PAUSED && existing.status != DownloadStatus.CANCELED) {
                    downloadDao.upsert(
                        existing.copy(
                            status = DownloadStatus.FAILED,
                            speedBytesPerSec = 0L,
                            etaSeconds = -1L,
                            errorMessage = t.message ?: "Network error"
                        )
                    )
                }
                DownloadForegroundService.startOrUpdate(context)
            } finally {
                activeJobs.remove(id)
                perDownloadSpeeds.remove(id)
                recomputeGlobalSpeed()
            }
        }
        activeJobs[id] = job
    }

    private suspend fun executeDownload(id: String, requestedSegments: Int) {
        var entity = downloadDao.getById(id) ?: return

        if (currentSettings.wifiOnlyDownloads && !isWifiConnected()) {
            downloadDao.upsert(
                entity.copy(
                    status = DownloadStatus.PAUSED,
                    errorMessage = "Waiting for Wi-Fi (Wi-Fi Only mode enabled)"
                )
            )
            DownloadForegroundService.startOrUpdate(context)
            return
        }

        // Probe if not yet probed or filename still placeholder
        if (entity.totalBytes < 0L || entity.fileName == "Probing media...") {
            downloadDao.upsert(entity.copy(status = DownloadStatus.PROBING))
            val probed = probeExtractor.probeUrl(entity.url)
            val resolvedSegs = if (probed.supportsRanges && probed.contentLength > 512 * 1024L) {
                requestedSegments.coerceIn(1, 32)
            } else {
                1
            }
            val desiredName = if (entity.fileName != "Probing media..." && entity.fileName.contains(".")) {
                entity.fileName
            } else {
                probed.fileName
            }
            val safeFileName = ensureUniqueFileName(probed.category, desiredName)
            entity = entity.copy(
                url = probed.resolvedUrl,
                fileName = safeFileName,
                mimeType = probed.mimeType,
                category = probed.category,
                totalBytes = probed.contentLength,
                supportsRanges = probed.supportsRanges,
                segmentCount = resolvedSegs,
                sourcePlatform = probed.sourcePlatform,
                status = DownloadStatus.DOWNLOADING,
                errorMessage = null,
                customUserAgent = entity.customUserAgent.ifBlank { probed.customUserAgent },
                customReferer = entity.customReferer.ifBlank { probed.customReferer }
            )
            downloadDao.upsert(entity)
        } else {
            entity = entity.copy(status = DownloadStatus.DOWNLOADING, errorMessage = null)
            downloadDao.upsert(entity)
        }

        val targetFile = File(getCategoryDir(entity.category), entity.fileName)

        if (entity.supportsRanges && entity.totalBytes > 512 * 1024L && entity.segmentCount > 1) {
            try {
                downloadSegmented(entity, targetFile)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Fallback to single stream if CDN rejects parallel range requests (e.g. YouTube/TikTok signed tokens)
                getPartsDir(entity.id).deleteRecursively()
                downloadSingleStream(
                    entity.copy(segmentCount = 1, supportsRanges = false),
                    targetFile
                )
            }
        } else {
            downloadSingleStream(entity, targetFile)
        }
    }

    private suspend fun downloadSegmented(entity: DownloadEntity, targetFile: File) = coroutineScope {
        val total = entity.totalBytes
        val segments = entity.segmentCount.coerceIn(2, 32)
        val partsDir = getPartsDir(entity.id)
        val chunkSize = total / segments

        val ranges = (0 until segments).map { idx ->
            val start = idx * chunkSize
            val end = if (idx == segments - 1) total - 1L else (start + chunkSize - 1L)
            start to end
        }

        val segmentBytes = Array(segments) { idx ->
            val partFile = File(partsDir, "part_$idx.tmp")
            val expected = (ranges[idx].second - ranges[idx].first + 1L)
            AtomicLong(if (partFile.exists()) partFile.length().coerceAtMost(expected) else 0L)
        }

        val monitorJob = launch {
            var lastTotal = segmentBytes.sumOf { it.get() }
            var lastTime = System.currentTimeMillis()
            var emaSpeed = 0.0

            while (isActive) {
                delay(300)
                val now = System.currentTimeMillis()
                val elapsedMs = (now - lastTime).coerceAtLeast(1L)
                val currentTotal = segmentBytes.sumOf { it.get() }
                val delta = (currentTotal - lastTotal).coerceAtLeast(0L)
                val instantSpeed = (delta * 1000.0) / elapsedMs
                emaSpeed = if (emaSpeed == 0.0) instantSpeed else (0.35 * instantSpeed + 0.65 * emaSpeed)
                val speedLong = emaSpeed.toLong()
                val remaining = (total - currentTotal).coerceAtLeast(0L)
                val eta = if (speedLong > 0L) remaining / speedLong else -1L

                val segCsv = (0 until segments).joinToString(",") { idx ->
                    val segLen = (ranges[idx].second - ranges[idx].first + 1L).coerceAtLeast(1L)
                    val p = (segmentBytes[idx].get().toFloat() / segLen.toFloat()).coerceIn(0f, 1f)
                    String.format("%.3f", p)
                }

                perDownloadSpeeds[entity.id] = speedLong
                recomputeGlobalSpeed()

                downloadDao.upsert(
                    entity.copy(
                        downloadedBytes = currentTotal,
                        speedBytesPerSec = speedLong,
                        etaSeconds = eta,
                        segmentProgressCsv = segCsv,
                        status = DownloadStatus.DOWNLOADING
                    )
                )
                DownloadForegroundService.startOrUpdate(context)
                lastTotal = currentTotal
                lastTime = now
            }
        }

        try {
            val workerJobs = (0 until segments).map { idx ->
                async(Dispatchers.IO) {
                    val (rangeStart, rangeEnd) = ranges[idx]
                    val partFile = File(partsDir, "part_$idx.tmp")
                    val expectedLen = rangeEnd - rangeStart + 1L
                    val existing = if (partFile.exists()) partFile.length() else 0L
                    if (existing >= expectedLen) {
                        segmentBytes[idx].set(expectedLen)
                        return@async
                    }

                    val requestStart = rangeStart + existing
                    val ua = entity.customUserAgent.ifBlank {
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    }
                    val reqBuilder = Request.Builder()
                        .url(entity.url)
                        .header("Range", "bytes=$requestStart-$rangeEnd")
                        .header("User-Agent", ua)
                    if (entity.customReferer.isNotBlank()) {
                        reqBuilder.header("Referer", entity.customReferer)
                    }
                    val req = reqBuilder.build()

                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful && resp.code != 206) {
                            throw IllegalStateException("HTTP ${resp.code} on segment $idx")
                        }
                        val body = resp.body ?: throw IllegalStateException("Empty response body")
                        RandomAccessFile(partFile, "rw").use { raf ->
                            raf.seek(existing)
                            val buffer = ByteArray(32 * 1024)
                            body.byteStream().use { input ->
                                while (isActive) {
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    raf.write(buffer, 0, read)
                                    segmentBytes[idx].addAndGet(read.toLong())
                                    applySpeedLimitIfNeeded(read, segments)
                                }
                            }
                        }
                    }
                }
            }
            workerJobs.awaitAll()
        } finally {
            monitorJob.cancel()
        }

        // Merge parts sequentially
        downloadDao.upsert(
            entity.copy(
                downloadedBytes = total,
                speedBytesPerSec = 0L,
                etaSeconds = 0L,
                segmentProgressCsv = List(segments) { "1.000" }.joinToString(","),
                status = DownloadStatus.MERGING
            )
        )
        DownloadForegroundService.startOrUpdate(context)

        FileOutputStream(targetFile).use { out ->
            val buf = ByteArray(64 * 1024)
            for (idx in 0 until segments) {
                val partFile = File(partsDir, "part_$idx.tmp")
                FileInputStream(partFile).use { input ->
                    while (true) {
                        val r = input.read(buf)
                        if (r == -1) break
                        out.write(buf, 0, r)
                    }
                }
            }
            out.flush()
        }
        partsDir.deleteRecursively()

        finalizeCompletedDownload(entity, targetFile)
    }

    private suspend fun downloadSingleStream(entity: DownloadEntity, targetFile: File) = coroutineScope {
        val existingBytes = if (entity.supportsRanges && targetFile.exists()) targetFile.length() else 0L
        val ua = entity.customUserAgent.ifBlank {
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        val reqBuilder = Request.Builder()
            .url(entity.url)
            .header("User-Agent", ua)
        if (entity.customReferer.isNotBlank()) {
            reqBuilder.header("Referer", entity.customReferer)
        }
        if (existingBytes > 0L && entity.supportsRanges) {
            reqBuilder.header("Range", "bytes=$existingBytes-")
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 206) {
                throw IllegalStateException("Server returned HTTP ${resp.code}")
            }
            val respMime = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
            if (respMime.contains("text/html", ignoreCase = true) &&
                (entity.category == MediaCategory.VIDEO || entity.category == MediaCategory.AUDIO)
            ) {
                throw IllegalStateException("Server returned web page instead of media stream")
            }
            val body = resp.body ?: throw IllegalStateException("Empty body")
            val total = if (entity.totalBytes > 0L) entity.totalBytes else {
                val cl = body.contentLength()
                if (cl > 0L) existingBytes + cl else -1L
            }

            val append = resp.code == 206 && existingBytes > 0L
            val downloaded = AtomicLong(if (append) existingBytes else 0L)

            val monitorJob = launch {
                var lastBytes = downloaded.get()
                var lastTime = System.currentTimeMillis()
                var ema = 0.0
                while (isActive) {
                    delay(300)
                    val now = System.currentTimeMillis()
                    val dt = (now - lastTime).coerceAtLeast(1L)
                    val cur = downloaded.get()
                    val instant = ((cur - lastBytes).coerceAtLeast(0L) * 1000.0) / dt
                    ema = if (ema == 0.0) instant else (0.35 * instant + 0.65 * ema)
                    val spd = ema.toLong()
                    val eta = if (total > 0L && spd > 0L) ((total - cur).coerceAtLeast(0L)) / spd else -1L
                    perDownloadSpeeds[entity.id] = spd
                    recomputeGlobalSpeed()

                    val p = if (total > 0L) (cur.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                    downloadDao.upsert(
                        entity.copy(
                            totalBytes = total,
                            downloadedBytes = cur,
                            speedBytesPerSec = spd,
                            etaSeconds = eta,
                            segmentProgressCsv = String.format("%.3f", p),
                            status = DownloadStatus.DOWNLOADING
                        )
                    )
                    DownloadForegroundService.startOrUpdate(context)
                    lastBytes = cur
                    lastTime = now
                }
            }

            try {
                FileOutputStream(targetFile, append).use { out ->
                    val buffer = ByteArray(32 * 1024)
                    body.byteStream().use { input ->
                        while (isActive) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            downloaded.addAndGet(read.toLong())
                            applySpeedLimitIfNeeded(read, 1)
                        }
                    }
                    out.flush()
                }
            } finally {
                monitorJob.cancel()
            }
        }

        finalizeCompletedDownload(entity, targetFile)
    }

    private suspend fun finalizeCompletedDownload(entity: DownloadEntity, targetFile: File) {
        val finalSize = targetFile.length()
        val sha = if (currentSettings.autoComputeSha256) computeSha256(targetFile) else ""
        val publicUri = if (currentSettings.exportToPublicDownloads) {
            exportToMediaStoreDownloads(targetFile, entity.fileName, entity.mimeType).orEmpty()
        } else ""

        val completed = entity.copy(
            totalBytes = finalSize,
            downloadedBytes = finalSize,
            speedBytesPerSec = 0L,
            etaSeconds = 0L,
            segmentProgressCsv = List(entity.segmentCount.coerceAtLeast(1)) { "1.000" }.joinToString(","),
            status = DownloadStatus.COMPLETED,
            localPath = targetFile.absolutePath,
            publicUri = publicUri,
            sha256 = sha,
            completedAt = System.currentTimeMillis()
        )
        downloadDao.upsert(completed)
        perDownloadSpeeds.remove(entity.id)
        recomputeGlobalSpeed()

        if (currentSettings.ovenBellEnabled) {
            OvenBellSoundPlayer.playBell()
        }
        DownloadForegroundService.notifyDownloadCompleted(context, completed)
        DownloadForegroundService.startOrUpdate(context)
    }

    private suspend fun applySpeedLimitIfNeeded(bytesRead: Int, activeWorkers: Int) {
        val capKbps = currentSettings.speedLimitKbps
        if (capKbps <= 0) return
        val bytesPerSecPerWorker = ((capKbps * 1024L) / activeWorkers.coerceAtLeast(1)).coerceAtLeast(4096L)
        val sleepMs = (bytesRead * 1000L) / bytesPerSecPerWorker
        if (sleepMs in 1L..250L) {
            delay(sleepMs)
        }
    }

    private fun exportToMediaStoreDownloads(file: File, fileName: String, mimeType: String): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType.ifBlank { "application/octet-stream" })
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Venushan Downloader")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input ->
                    input.copyTo(out, bufferSize = 32 * 1024)
                }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri.toString()
        }.getOrNull()
    }

    private fun ensureUniqueFileName(category: MediaCategory, fileName: String): String {
        val dir = getCategoryDir(category)
        val candidate = File(dir, fileName)
        if (!candidate.exists()) return fileName
        val base = fileName.substringBeforeLast('.', fileName)
        val ext = fileName.substringAfterLast('.', "")
        var idx = 1
        while (true) {
            val next = if (ext.isNotBlank()) "${base}_$idx.$ext" else "${base}_$idx"
            if (!File(dir, next).exists()) return next
            idx++
        }
    }

    private fun computeSha256(file: File): String {
        return runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { fis ->
                while (true) {
                    val r = fis.read(buf)
                    if (r == -1) break
                    md.update(buf, 0, r)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault("")
    }

    private fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun recomputeGlobalSpeed() {
        _totalActiveSpeed.value = perDownloadSpeeds.values.sum()
    }
}
