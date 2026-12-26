package com.cinemaai.app.engine

import android.graphics.Bitmap
import android.graphics.Color
import com.cinemaai.app.data.SampledFrame
import com.cinemaai.app.model.ClipAnalysis
import com.cinemaai.app.model.ClipItem
import com.cinemaai.app.model.EditPacing
import kotlin.math.abs

class LocalVideoAnalyzer {

    private data class FrameStats(
        val timestampMs: Long,
        val avgLuma: Float,
        val avgSat: Float,
        val warmBias: Float,
        val sharpness: Float,
        val signature: IntArray
    )

    fun analyzeClip(
        clip: ClipItem,
        frames: List<SampledFrame>,
        pacing: EditPacing,
        previousSignatures: MutableList<Pair<Int, IntArray>>
    ): ClipAnalysis {
        if (frames.isEmpty()) {
            return ClipAnalysis(
                clipId = clip.id,
                userOrder = clip.userOrder,
                avgBrightness = 128,
                avgSaturation = 50,
                motionScore = 30,
                shakeScore = 15,
                sharpnessScore = 70,
                peakTimeMs = clip.durationMs / 2,
                exposureOffset = 0f,
                duplicateOfOrder = null,
                lightingLabelAr = "إضاءة متوازنة",
                sceneTypeAr = "مشهد سينمائي عام",
                shotTypeAr = if (clip.height > clip.width) "لقطة قريبة / متوسطة" else "لقطة واسعة / متوسطة",
                suggestedTrimStartMs = 0L,
                suggestedTrimEndMs = clip.durationMs,
                slowMoCandidate = clip.fps >= 50 && clip.durationMs >= 2500L,
                fastMoCandidate = false,
                recommendedStyleId = "warm_film",
                directorNoteAr = "تحليل محلي قياسي — تم الحفاظ على المقطع كاملًا وفق ترتيبك.",
                analyzedBy = "local_cv"
            )
        }

        val stats = frames.map { analyzeFrame(it) }
        val avgLuma = stats.map { it.avgLuma }.average().toFloat()
        val avgSat = stats.map { it.avgSat }.average().toFloat()
        val avgWarm = stats.map { it.warmBias }.average().toFloat()
        val avgSharp = stats.map { it.sharpness }.average().toFloat()

        // Temporal motion estimation between consecutive sampled frames
        var motionSum = 0f
        var maxMotion = 0f
        var peakTimeMs = stats[stats.size / 2].timestampMs
        val motionDeltas = mutableListOf<Float>()

        for (i in 1 until stats.size) {
            val diff = signatureDiff(stats[i - 1].signature, stats[i].signature)
            motionDeltas.add(diff)
            motionSum += diff
            if (diff > maxMotion) {
                maxMotion = diff
                peakTimeMs = stats[i].timestampMs
            }
        }
        val avgMotionRaw = if (motionDeltas.isNotEmpty()) motionSum / motionDeltas.size else 18f
        val motionScore = (avgMotionRaw * 2.1f).toInt().coerceIn(5, 99)
        val sharpnessScore = (avgSharp * 2.6f).toInt().coerceIn(25, 99)

        // Jitter estimate approximates handheld shake
        val shakeRaw = if (motionDeltas.size >= 2) {
            var jSum = 0f
            for (i in 1 until motionDeltas.size) jSum += abs(motionDeltas[i] - motionDeltas[i - 1])
            jSum / (motionDeltas.size - 1)
        } else 8f
        val shakeScore = (shakeRaw * 3.2f).toInt().coerceIn(5, 95)

        // Duplicate shot detection against earlier clips
        val midSig = stats[stats.size / 2].signature
        var duplicateOf: Int? = null
        for ((prevOrder, prevSig) in previousSignatures) {
            val sim = (1f - signatureDiff(midSig, prevSig) / 255f) * 100f
            if (sim >= 91f) {
                duplicateOf = prevOrder
                break
            }
        }
        previousSignatures.add(clip.userOrder to midSig)

        // Exposure balancing
        val (lightingLabel, exposureOffset) = when {
            avgLuma < 65f -> "إضاءة منخفضة / مناطق مظلمة" to ((110f - avgLuma) / 320f).coerceIn(0.05f, 0.16f)
            avgLuma > 192f -> "إضاءة مرتفعة / سطوع زائد" to ((148f - avgLuma) / 320f).coerceIn(-0.16f, -0.05f)
            avgSat < 18f -> "إضاءة متوازنة بألوان هادئة" to 0f
            else -> "إضاءة متوازنة وجيدة" to 0f
        }

        val recommendedStyle = when {
            avgWarm > 14f -> "golden_hour"
            avgLuma < 72f -> "moody_noir"
            motionScore >= 60 -> "teal_orange"
            else -> "warm_film"
        }

        val sceneType = when {
            motionScore >= 60 -> "لقطة حركة وحيوية"
            avgLuma < 72f -> "مشهد ليلي / إضاءة دافئة"
            else -> "مشهد سينمائي عام"
        }

        val (trimStartMs, trimEndMs) = computeSmartTrimWindow(clip.durationMs, peakTimeMs, pacing)
        val slowMo = clip.fps >= 50 && motionScore >= 42 && clip.durationMs >= 2500L
        val fastMo = !slowMo && pacing == EditPacing.DYNAMIC && clip.durationMs >= 9000L && motionScore <= 30

        val note = buildString {
            when {
                slowMo -> append("رُصدت ذروة حركة عند ${peakTimeMs / 1000}ث على ${clip.fps}fps — مناسبة للحركة البطيئة. ")
                fastMo -> append("لقطة طويلة هادئة — تم ترشيحها للتسريع الإيقاعي. ")
                else -> append("تم اختيار أفضل نافذة حول ذروة اللقطة (${peakTimeMs / 1000}ث). ")
            }
            if (exposureOffset != 0f) append("تمت موازنة الإضاءة تلقائيًا. ")
            if (duplicateOf != null) append("مشابه للمقطع #$duplicateOf (تم الإبقاء عليه وفق ترتيبك).")
        }.trim()

        return ClipAnalysis(
            clipId = clip.id,
            userOrder = clip.userOrder,
            avgBrightness = avgLuma.toInt().coerceIn(0, 255),
            avgSaturation = avgSat.toInt().coerceIn(0, 100),
            motionScore = motionScore,
            shakeScore = shakeScore,
            sharpnessScore = sharpnessScore,
            peakTimeMs = peakTimeMs,
            exposureOffset = exposureOffset,
            duplicateOfOrder = duplicateOf,
            lightingLabelAr = lightingLabel,
            sceneTypeAr = sceneType,
            shotTypeAr = if (clip.height > clip.width) "لقطة قريبة / متوسطة" else "لقطة واسعة / متوسطة",
            suggestedTrimStartMs = trimStartMs,
            suggestedTrimEndMs = trimEndMs,
            slowMoCandidate = slowMo,
            fastMoCandidate = fastMo,
            recommendedStyleId = recommendedStyle,
            directorNoteAr = note,
            analyzedBy = "local_cv"
        )
    }

    private fun analyzeFrame(frame: SampledFrame): FrameStats {
        val bmp = frame.bitmap
        val w = bmp.width
        val h = bmp.height
        val sigSize = 8
        val sig = IntArray(sigSize * sigSize)

        var lumaSum = 0.0
        var satSum = 0.0
        var warmSum = 0.0
        var sharpSum = 0.0
        var count = 0

        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 24).coerceAtLeast(1)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                val luma = 0.299 * r + 0.587 * g + 0.114 * b
                val maxC = maxOf(r, g, b).toFloat()
                val minC = minOf(r, g, b).toFloat()
                val sat = if (maxC > 1f) ((maxC - minC) / maxC) * 100f else 0f

                lumaSum += luma
                satSum += sat
                warmSum += (r - b)

                if (x + stepX < w) {
                    val np = bmp.getPixel(x + stepX, y)
                    val nl = 0.299 * Color.red(np) + 0.587 * Color.green(np) + 0.114 * Color.blue(np)
                    sharpSum += abs(nl - luma)
                }
                count++
                x += stepX
            }
            y += stepY
        }

        // 8x8 grayscale signature for motion & duplicate detection
        val small = Bitmap.createScaledBitmap(bmp, sigSize, sigSize, true)
        for (sy in 0 until sigSize) {
            for (sx in 0 until sigSize) {
                val px = small.getPixel(sx, sy)
                sig[sy * sigSize + sx] =
                    (0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)).toInt()
            }
        }
        if (small !== bmp) small.recycle()

        val div = count.coerceAtLeast(1)
        return FrameStats(
            timestampMs = frame.timestampMs,
            avgLuma = (lumaSum / div).toFloat(),
            avgSat = (satSum / div).toFloat(),
            warmBias = (warmSum / div).toFloat(),
            sharpness = (sharpSum / div).toFloat(),
            signature = sig
        )
    }

    private fun signatureDiff(a: IntArray, b: IntArray): Float {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0f
        var sum = 0f
        for (i in 0 until n) sum += abs(a[i] - b[i])
        return sum / n
    }

    private fun computeSmartTrimWindow(durationMs: Long, peakTimeMs: Long, pacing: EditPacing): Pair<Long, Long> {
        if (durationMs <= 3400L) return 0L to durationMs
        val maxLenMs = (pacing.maxClipSec * 1000f).toLong().coerceAtMost(durationMs)
        val minLenMs = (pacing.minClipSec * 1000f).toLong().coerceAtMost(durationMs)
        val desiredMs = (durationMs * 0.80).toLong().coerceIn(minLenMs, maxLenMs)
        if (desiredMs >= durationMs - 350L) return 0L to durationMs

        var start = (peakTimeMs - desiredMs / 2).coerceIn(150L, (durationMs - desiredMs - 100L).coerceAtLeast(150L))
        val end = (start + desiredMs).coerceAtMost(durationMs)
        if (end - start < minLenMs) start = (durationMs - minLenMs).coerceAtLeast(0L)
        return start to end
    }
}
