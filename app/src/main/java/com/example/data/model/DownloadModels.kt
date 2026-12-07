package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DownloadStatus {
    QUEUED,
    PROBING,
    DOWNLOADING,
    PAUSED,
    MERGING,
    COMPLETED,
    FAILED,
    CANCELED
}

enum class MediaCategory(val displayName: String) {
    ALL("All"),
    VIDEO("Video"),
    AUDIO("Audio"),
    IMAGE("Images"),
    DOCUMENT("Docs"),
    ARCHIVE("Archives"),
    OTHER("Other")
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val url: String,
    val fileName: String,
    val mimeType: String,
    val category: MediaCategory,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val status: DownloadStatus,
    val segmentCount: Int = 8,
    val segmentProgressCsv: String = "",
    val supportsRanges: Boolean = false,
    val localPath: String = "",
    val publicUri: String = "",
    val sha256: String = "",
    val sourcePlatform: String = "Direct URL",
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val customUserAgent: String = "",
    val customReferer: String = ""
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) {
            (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
        } else 0f

    val segmentProgressList: List<Float>
        get() = if (segmentProgressCsv.isBlank()) {
            List(segmentCount.coerceAtLeast(1)) { progressFraction }
        } else {
            segmentProgressCsv.split(",").mapNotNull { it.toFloatOrNull()?.coerceIn(0f, 1f) }
        }
}

@Entity(tableName = "transfer_logs")
data class TransferLogEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val direction: String, // "SEND" or "RECEIVE"
    val protocol: String,  // "LAN_E2EE_WEB", "SMB2", "WIFI_PEER"
    val peerAddress: String,
    val sizeBytes: Long,
    val avgSpeedBytesPerSec: Long,
    val encrypted: Boolean = true,
    val timestamp: Long = System.currentTimeMillis()
)

data class ProbedMediaInfo(
    val originalUrl: String,
    val resolvedUrl: String,
    val fileName: String,
    val mimeType: String,
    val category: MediaCategory,
    val contentLength: Long,
    val supportsRanges: Boolean,
    val sourcePlatform: String,
    val extractedAlternatives: List<DetectedMediaCandidate> = emptyList(),
    val customUserAgent: String = "",
    val customReferer: String = ""
)

data class DetectedMediaCandidate(
    val url: String,
    val title: String,
    val mimeType: String,
    val qualityLabel: String = "HD",
    val estimatedBytes: Long = -1L,
    val customUserAgent: String = "",
    val customReferer: String = ""
)

enum class ConversionFormat(val label: String, val extension: String, val mimeType: String) {
    AUDIO_M4A("Extract Audio (M4A/AAC)", "m4a", "audio/mp4"),
    IMAGE_PNG("Convert to PNG (Lossless)", "png", "image/png"),
    IMAGE_JPEG("Convert to JPEG (Compact)", "jpg", "image/jpeg"),
    IMAGE_WEBP("Convert to WebP (Modern)", "webp", "image/webp"),
    ARCHIVE_ZIP("Compress to ZIP Archive", "zip", "application/zip"),
    UNZIP_ARCHIVE("Extract ZIP Contents", "dir", "application/zip")
}

object FormatUtils {
    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "Unknown"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format("%.2f MB", mb)
        val gb = mb / 1024.0
        return String.format("%.2f GB", gb)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "Calculating..."
        if (seconds < 60L) return "${seconds}s left"
        val mins = seconds / 60L
        val secs = seconds % 60L
        if (mins < 60L) return "${mins}m ${secs}s left"
        val hrs = mins / 60L
        val remMins = mins % 60L
        return "${hrs}h ${remMins}m left"
    }

    fun categorize(fileName: String, mimeType: String): MediaCategory {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val mime = mimeType.lowercase()
        return when {
            mime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp", "ts") ->
                MediaCategory.VIDEO
            mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus") ->
                MediaCategory.AUDIO
            mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "svg") ->
                MediaCategory.IMAGE
            ext in setOf("zip", "rar", "7z", "tar", "gz", "xz", "bz2") || mime.contains("zip") ->
                MediaCategory.ARCHIVE
            mime.startsWith("text/") || mime.contains("pdf") || mime.contains("document") ||
                ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "json", "epub", "apk") ->
                MediaCategory.DOCUMENT
            else -> MediaCategory.OTHER
        }
    }
}
