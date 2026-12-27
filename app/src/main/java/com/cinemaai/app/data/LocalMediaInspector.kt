package com.cinemaai.app.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.cinemaai.app.model.ClipItem
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class SampledFrame(
    val timestampMs: Long,
    val bitmap: Bitmap
)

class LocalMediaInspector(private val context: Context) {

    private val thumbDir = File(context.cacheDir, "thumbnails").apply { mkdirs() }

    fun tryPersistReadPermission(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {
            // Photo Picker URIs already stay accessible for the active session
        }
    }

    fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
        var name = "video.mp4"
        var size = 0L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) name = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        return name to size
    }

    fun inspectVideo(uri: Uri, userOrder: Int, existingId: String? = null): ClipItem {
        tryPersistReadPermission(uri)
        val (name, size) = queryDisplayNameAndSize(uri)
        val mime = context.contentResolver.getType(uri) ?: "video/mp4"
        val clipId = existingId ?: "clip_${UUID.randomUUID().toString().take(8)}"

        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 1080
        var height = 1920
        var rotation = 0
        var hasAudio = false
        var fps = 30
        var thumbPath: String? = null

        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1080
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1920
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
            hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"

            val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull()
            if (frameCount != null && durationMs > 300) {
                val rawFps = frameCount / (durationMs / 1000.0)
                fps = normalizeStandardFps(rawFps)
            } else {
                val captureRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
                if (captureRate != null && captureRate > 0) fps = normalizeStandardFps(captureRate)
            }

            // Extract crisp small thumbnail directly on-device (no full video read!)
            val seekUs = if (durationMs > 1200) minOf(durationMs * 200L, 1_500_000L) else 0L
            val bmp = retriever.getFrameAtTime(seekUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (bmp != null) {
                val scaled = scaleDownBitmap(bmp, 360)
                val outFile = File(thumbDir, "$clipId.jpg")
                FileOutputStream(outFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 78, fos)
                }
                if (scaled !== bmp) scaled.recycle()
                bmp.recycle()
                thumbPath = outFile.absolutePath
            }
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
                // ignore
            }
        }

        if (durationMs <= 0L) {
            throw IllegalArgumentException("الملف المختار لا يحتوي على فيديو صالح أو تعذّرت قراءته.")
        }

        return ClipItem(
            id = clipId,
            uriString = uri.toString(),
            displayName = name,
            sizeBytes = size,
            durationMs = durationMs,
            width = width,
            height = height,
            rotation = rotation,
            fps = fps,
            hasAudio = hasAudio,
            mimeType = mime,
            thumbnailPath = thumbPath,
            userOrder = userOrder
        )
    }

    fun inspectAudioDuration(uri: Uri): Pair<String, Long> {
        tryPersistReadPermission(uri)
        val (name, _) = queryDisplayNameAndSize(uri)
        val retriever = MediaMetadataRetriever()
        val dur = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
                // ignore
            }
        }
        return name to dur
    }

    fun sampleFramesForAnalysis(uri: Uri, durationMs: Long, count: Int = 5, maxEdge: Int = 320): List<SampledFrame> {
        val frames = mutableListOf<SampledFrame>()
        val safeDur = durationMs.coerceAtLeast(500L)
        val actualCount = when {
            safeDur < 3000L -> 2
            safeDur < 7000L -> 4
            safeDur < 15000L -> 6
            else -> count.coerceIn(5, 8)
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            for (i in 0 until actualCount) {
                val tMs = (((i + 0.5) / actualCount) * safeDur).toLong()
                    .coerceIn(50L, (safeDur - 80L).coerceAtLeast(50L))
                val bmp = retriever.getFrameAtTime(tMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (bmp != null) {
                    val scaled = scaleDownBitmap(bmp, maxEdge)
                    if (scaled !== bmp) bmp.recycle()
                    frames.add(SampledFrame(tMs, scaled))
                }
            }
        } catch (_: Exception) {
            // Return whatever frames succeeded
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
                // ignore
            }
        }
        return frames
    }

    fun cleanupThumbnail(path: String?) {
        if (!path.isNullOrBlank()) {
            try {
                File(path).delete()
            } catch (_: Exception) {
                // ignore
            }
        }
    }

    private fun scaleDownBitmap(src: Bitmap, maxEdge: Int): Bitmap {
        val w = src.width
        val h = src.height
        val max = maxOf(w, h)
        if (max <= maxEdge || max <= 0) return src
        val ratio = maxEdge.toFloat() / max.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (w * ratio).toInt().coerceAtLeast(16),
            (h * ratio).toInt().coerceAtLeast(16),
            true
        )
    }

    private fun normalizeStandardFps(raw: Double): Int {
        val standards = listOf(24, 25, 30, 50, 60, 120)
        for (s in standards) {
            if (kotlin.math.abs(raw - s) <= 1.2) return s
        }
        return raw.toInt().coerceIn(15, 120)
    }
}
