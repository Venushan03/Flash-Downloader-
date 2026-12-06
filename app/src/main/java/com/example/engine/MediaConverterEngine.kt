package com.example.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import com.example.data.model.ConversionFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ConversionResult(
    val outputFile: File,
    val summary: String,
    val sha256: String
)

class MediaConverterEngine {

    suspend fun convert(
        sourceFile: File,
        targetFormat: ConversionFormat,
        outputDir: File,
        imageQuality: Int = 92
    ): Result<ConversionResult> = withContext(Dispatchers.IO) {
        runCatching {
            require(sourceFile.exists()) { "Source file does not exist." }
            outputDir.mkdirs()

            val baseName = sourceFile.nameWithoutExtension
            val outFile = when (targetFormat) {
                ConversionFormat.AUDIO_M4A -> {
                    val dest = uniqueFile(outputDir, "${baseName}_audio.m4a")
                    extractAudioTrack(sourceFile, dest)
                    dest
                }
                ConversionFormat.IMAGE_PNG -> {
                    val dest = uniqueFile(outputDir, "${baseName}.png")
                    transcodeImage(sourceFile, dest, Bitmap.CompressFormat.PNG, 100)
                    dest
                }
                ConversionFormat.IMAGE_JPEG -> {
                    val dest = uniqueFile(outputDir, "${baseName}.jpg")
                    transcodeImage(sourceFile, dest, Bitmap.CompressFormat.JPEG, imageQuality)
                    dest
                }
                ConversionFormat.IMAGE_WEBP -> {
                    val dest = uniqueFile(outputDir, "${baseName}.webp")
                    val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Bitmap.CompressFormat.WEBP_LOSSY
                    } else {
                        @Suppress("DEPRECATION")
                        Bitmap.CompressFormat.WEBP
                    }
                    transcodeImage(sourceFile, dest, fmt, imageQuality)
                    dest
                }
                ConversionFormat.ARCHIVE_ZIP -> {
                    val dest = uniqueFile(outputDir, "${sourceFile.name}.zip")
                    zipSingleFile(sourceFile, dest)
                    dest
                }
                ConversionFormat.UNZIP_ARCHIVE -> {
                    val folder = uniqueFile(outputDir, "${baseName}_extracted").apply { mkdirs() }
                    unzipArchive(sourceFile, folder)
                    folder
                }
            }

            val sha = if (outFile.isFile) sha256(outFile) else "Directory"
            ConversionResult(
                outputFile = outFile,
                summary = "Processed to ${outFile.name}",
                sha256 = sha
            )
        }
    }

    private fun extractAudioTrack(inputFile: File, outputFile: File) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(inputFile.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            require(audioTrackIndex >= 0 && audioFormat != null) {
                "No audio track found in ${inputFile.name}"
            }

            extractor.selectTrack(audioTrackIndex)
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val maxBuf = runCatching { audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }
                .getOrDefault(256 * 1024)
                .coerceAtLeast(128 * 1024)
            val buffer = ByteBuffer.allocate(maxBuf)
            val bufferInfo = MediaCodec.BufferInfo()

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) {
                    bufferInfo.size = 0
                    break
                }
                bufferInfo.presentationTimeUs = extractor.sampleTime
                bufferInfo.flags = extractor.sampleFlags
                muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                extractor.advance()
            }
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun transcodeImage(
        inputFile: File,
        outputFile: File,
        format: Bitmap.CompressFormat,
        quality: Int
    ) {
        val bitmap = BitmapFactory.decodeFile(inputFile.absolutePath)
            ?: throw IllegalArgumentException("Could not decode ${inputFile.name} as an image.")
        try {
            FileOutputStream(outputFile).use { out ->
                val ok = bitmap.compress(format, quality.coerceIn(10, 100), out)
                if (!ok) throw IllegalStateException("Image compression failed.")
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun zipSingleFile(inputFile: File, zipFile: File) {
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry(inputFile.name))
            FileInputStream(inputFile).use { fis ->
                fis.copyTo(zos, 32 * 1024)
            }
            zos.closeEntry()
        }
    }

    private fun unzipArchive(zipFile: File, targetDir: File) {
        val canonicalTarget = targetDir.canonicalPath
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            var count = 0
            while (entry != null) {
                val outFile = File(targetDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalTarget)) {
                    throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        zis.copyTo(fos, 32 * 1024)
                    }
                    count++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
            require(count > 0) { "ZIP archive contained no extractable files." }
        }
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = fis.read(buf)
                if (r == -1) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun uniqueFile(dir: File, desiredName: String): File {
        var candidate = File(dir, desiredName)
        if (!candidate.exists()) return candidate
        val base = desiredName.substringBeforeLast('.', desiredName)
        val ext = desiredName.substringAfterLast('.', "")
        var idx = 1
        while (candidate.exists()) {
            val nextName = if (ext.isNotBlank()) "${base}_$idx.$ext" else "${base}_$idx"
            candidate = File(dir, nextName)
            idx++
        }
        return candidate
    }
}
