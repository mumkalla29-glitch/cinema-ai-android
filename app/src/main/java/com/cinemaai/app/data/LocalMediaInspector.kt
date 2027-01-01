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

data class ClipAudioProfile(
    val hasAudio: Boolean,
    val rms: Float,
    val modulationCv: Float,
    val zcr: Float,
    val noiseScore: Int,
    val hasDialogueLikely: Boolean,
    val reasonAr: String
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

    /**
     * V9.0: Real lightweight on-device audio classifier for every imported video clip!
     * Decodes up to ~6 seconds of PCM16 to distinguish:
     * - Silent / very quiet clip → safe to auto-mute
     * - Steady wind / traffic / ambient hum (low envelope modulation or very low/high ZCR) → auto-mute
     * - Likely human dialogue / laughter / clear event audio (modulated mid-band energy) → keep + duck music!
     */
    fun analyzeClipAudio(uri: Uri, hasAudioHint: Boolean): ClipAudioProfile {
        if (!hasAudioHint) {
            return ClipAudioProfile(false, 0f, 0f, 0f, 0, false, "بدون مسار صوتي أصلي")
        }
        val extractor = android.media.MediaExtractor()
        val hopRms = mutableListOf<Float>()
        var zcCount = 0L
        var sampleCount = 0L
        var sampleRate = 44100
        var channels = 1

        try {
            extractor.setDataSource(context, uri, null)
            var trackIdx = -1
            var fmt: android.media.MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    trackIdx = i; fmt = f; break
                }
            }
            if (trackIdx < 0 || fmt == null) {
                return ClipAudioProfile(false, 0f, 0f, 0f, 0, false, "لا يوجد مسار صوتي قابل للفك")
            }
            extractor.selectTrack(trackIdx)
            val mime = fmt.getString(android.media.MediaFormat.KEY_MIME)!!
            sampleRate = if (fmt.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE) else 44100
            channels = if (fmt.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) else 1
            val hopSize = (sampleRate / 20).coerceAtLeast(256) // 50ms hops

            val codec = android.media.MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val info = android.media.MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            var accSq = 0.0
            var accN = 0
            var prevSign = 0
            val maxDecodeUs = 6_000_000L

            try {
                while (!outDone) {
                    if (!inDone) {
                        val inIdx = codec.dequeueInputBuffer(5000L)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)!!
                            val read = extractor.readSampleData(buf, 0)
                            if (read < 0 || extractor.sampleTime > maxDecodeUs) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 5000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val frameBytes = channels * 2
                            while (outBuf.remaining() >= frameBytes) {
                                var mono = 0f
                                for (c in 0 until channels) mono += outBuf.short.toFloat() / 32768f
                                mono /= channels.toFloat()
                                val sign = if (mono >= 0f) 1 else -1
                                if (prevSign != 0 && sign != prevSign) zcCount++
                                prevSign = sign
                                sampleCount++
                                accSq += (mono * mono)
                                accN++
                                if (accN >= hopSize) {
                                    hopRms.add(kotlin.math.sqrt(accSq / accN).toFloat())
                                    accSq = 0.0
                                    accN = 0
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    } else if (outIdx == android.media.MediaCodec.INFO_TRY_AGAIN_LATER && inDone) {
                        outDone = true
                    }
                }
            } finally {
                runCatching { codec.stop() }
                runCatching { codec.release() }
            }
        } catch (_: Exception) {
            return ClipAudioProfile(true, 0f, 0f, 0f, 50, false, "تعذّر فحص الصوت — كتم وقائي لإبراز الموسيقى")
        } finally {
            runCatching { extractor.release() }
        }

        if (hopRms.size < 4 || sampleCount == 0L) {
            return ClipAudioProfile(true, 0f, 0f, 0f, 0, false, "مقطع صوتي صامت أو قصير جدًا — مكتوم")
        }

        val meanRms = hopRms.average().toFloat()
        val variance = hopRms.map { (it - meanRms) * (it - meanRms) }.average()
        val stdRms = kotlin.math.sqrt(variance).toFloat()
        val cv = if (meanRms > 0.004f) (stdRms / meanRms).coerceIn(0f, 3f) else 0f
        val zcr = (zcCount.toFloat() / sampleCount.toFloat()).coerceIn(0f, 1f)

        // Speech-like signature: audible (RMS >= 0.028), syllabic modulation (CV >= 0.48), mid-band ZCR (0.035..0.24)
        val isDialogue = meanRms >= 0.028f && cv >= 0.48f && zcr in 0.035f..0.24f
        val isSteadyNoise = meanRms >= 0.025f && cv < 0.35f
        val noiseScore = when {
            isSteadyNoise && zcr < 0.04f -> 82 // wind / road rumble
            isSteadyNoise -> 68 // steady ambient hum / crowd
            meanRms < 0.015f -> 10
            else -> ((1f - cv.coerceIn(0f, 1f)) * 55f).toInt().coerceIn(5, 85)
        }
        val reason = when {
            isDialogue -> "اكتُشف نمط كلام/تفاعل بشري (RMS ${"%.2f".format(meanRms)} • CV ${"%.2f".format(cv)}) — مُبقى مع خفض الموسيقى"
            meanRms < 0.018f -> "صوت خافت جدًا (RMS ${"%.2f".format(meanRms)}) — مكتوم تلقائيًا"
            isSteadyNoise && zcr < 0.04f -> "ضوضاء رياح/اهتزاز مستمرة — مكتوم تلقائيًا"
            isSteadyNoise -> "ضجيج محيطي ثابت غير ضروري — مكتوم تلقائيًا"
            else -> "أصوات خلفية دون كلام واضح — مكتوم لإبقاء الموسيقى متصلة"
        }
        return ClipAudioProfile(true, meanRms, cv, zcr, noiseScore, isDialogue, reason)
    }

    /**
     * V9.0: Fixed frame sampling cap! Actually honors caller's requested count (up to 18 frames)
     * so ShotDetectionEngine sees real mid-clip scene cuts instead of being starved at 8 frames.
     */
    fun sampleFramesForAnalysis(uri: Uri, durationMs: Long, count: Int = 10, maxEdge: Int = 320, startMs: Long = 0L): List<SampledFrame> {
        val frames = mutableListOf<SampledFrame>()
        val safeDur = durationMs.coerceAtLeast(100L)
        val actualCount = count.coerceIn(3,120)
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
            val scale = minOf(1f, maxEdge.toFloat()/maxOf(width,height,1))
            val dstW = (width*scale).toInt().coerceAtLeast(2)
            val dstH = (height*scale).toInt().coerceAtLeast(2)
            for(i in 0 until actualCount) {
                val tMs = startMs + (((i+.5)/actualCount)*safeDur).toLong().coerceIn(0L,(safeDur-1).coerceAtLeast(0L))
                val bmp = runCatching {
                    if(android.os.Build.VERSION.SDK_INT>=27) retriever.getScaledFrameAtTime(tMs*1000L,MediaMetadataRetriever.OPTION_CLOSEST,dstW,dstH)
                        ?: retriever.getFrameAtTime(tMs*1000L,MediaMetadataRetriever.OPTION_CLOSEST)
                    else retriever.getFrameAtTime(tMs*1000L,MediaMetadataRetriever.OPTION_CLOSEST)
                }.getOrNull()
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

    /**
     * V9.0: Measures average brightness (0..255) & HSV saturation (0..100) from a sampled video frame
     * for real on-device Before vs After color-grade verification!
     */
    fun measureBitmapLumaSat(bmp: Bitmap): Pair<Float, Float> {
        val w = bmp.width
        val h = bmp.height
        val sx = (w / 16).coerceAtLeast(1)
        val sy = (h / 16).coerceAtLeast(1)
        var lumaSum = 0.0
        var satSum = 0.0
        var n = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                val r = android.graphics.Color.red(px)
                val g = android.graphics.Color.green(px)
                val b = android.graphics.Color.blue(px)
                lumaSum += 0.299 * r + 0.587 * g + 0.114 * b
                val mx = maxOf(r, g, b).toFloat()
                val mn = minOf(r, g, b).toFloat()
                if (mx > 1f) satSum += ((mx - mn) / mx) * 100f
                n++
                x += sx
            }
            y += sy
        }
        return if (n == 0) 0f to 0f else (lumaSum / n).toFloat() to (satSum / n).toFloat()
    }

    /**
     * V10.0: Decodes 3 real short slices (around 15%, 50%, 85%) from the FINAL exported MP4
     * to verify that continuous music is genuinely present & audible throughout the entire movie!
     */
    fun measureExportedAudioContinuity(mp4File: File, durationMs: Long): Triple<Float, Float, Float> {
        if (!mp4File.exists() || durationMs < 1500L) return Triple(-1f, -1f, -1f)
        val extractor = android.media.MediaExtractor()
        return try {
            extractor.setDataSource(mp4File.absolutePath)
            var trackIdx = -1
            var fmt: android.media.MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(android.media.MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    trackIdx = i; fmt = f; break
                }
            }
            if (trackIdx < 0 || fmt == null) return Triple(-1f, -1f, -1f)
            extractor.selectTrack(trackIdx)
            val mime = fmt.getString(android.media.MediaFormat.KEY_MIME)!!
            val channels = if (fmt.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) else 2
            val targets = listOf(0.15f, 0.50f, 0.85f).map { (durationMs * it * 1000f).toLong() }
            val results = FloatArray(3) { -1f }

            targets.forEachIndexed { slot, targetUs ->
                val codec = android.media.MediaCodec.createDecoderByType(mime)
                try {
                    extractor.seekTo(targetUs, android.media.MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.configure(fmt, null, null, 0)
                    codec.start()
                    val info = android.media.MediaCodec.BufferInfo()
                    var inDone = false
                    var outDone = false
                    var accSq = 0.0
                    var accN = 0
                    val maxSamples = 22050 // ~0.5s mono equivalent
                    var loops = 0
                    while (!outDone && accN < maxSamples && loops < 120) {
                        loops++
                        if (!inDone) {
                            val inIdx = codec.dequeueInputBuffer(4000L)
                            if (inIdx >= 0) {
                                val buf = codec.getInputBuffer(inIdx)!!
                                val read = extractor.readSampleData(buf, 0)
                                if (read < 0 || extractor.sampleTime > targetUs + 900_000L) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 4000L)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val frameBytes = channels * 2
                                while (outBuf.remaining() >= frameBytes && accN < maxSamples) {
                                    var mono = 0f
                                    for (c in 0 until channels) mono += outBuf.short.toFloat() / 32768f
                                    mono /= channels.toFloat()
                                    accSq += (mono * mono)
                                    accN++
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                        } else if (outIdx == android.media.MediaCodec.INFO_TRY_AGAIN_LATER && inDone) {
                            outDone = true
                        }
                    }
                    if (accN > 0) {
                        results[slot] = kotlin.math.sqrt(accSq / accN).toFloat()
                    }
                } finally {
                    runCatching { codec.stop() }
                    runCatching { codec.release() }
                }
            }
            Triple(results[0], results[1], results[2])
        } catch (_: Exception) {
            Triple(-1f, -1f, -1f)
        } finally {
            runCatching { extractor.release() }
        }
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
