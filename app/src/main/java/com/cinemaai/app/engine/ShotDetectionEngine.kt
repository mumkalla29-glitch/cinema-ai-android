package com.cinemaai.app.engine

import android.graphics.Color
import com.cinemaai.app.data.SampledFrame
import kotlin.math.abs

/**
 * Clean-room native Kotlin implementation of content-aware & adaptive shot boundary detection,
 * informed by the published HSV ContentDetector + rolling AdaptiveDetector + FlashFilter
 * algorithms from Breakthrough/PySceneDetect (BSD-3-Clause, commit 889a6e7e1128).
 *
 * Zero Python/OpenCV dependency — runs offline inside Android APK with zero cloud upload!
 */
object ShotDetectionEngine {

    data class FrameHsvSignature(
        val timestampMs: Long,
        val meanH: Float,
        val meanS: Float,
        val meanV: Float,
        val meanEdge: Float,
        val isDarkFadeFrame: Boolean,
        val isWhiteFlashFrame: Boolean
    )

    data class DetectedSceneSegment(
        val index: Int,
        val startMs: Long,
        val endMs: Long,
        val cutScore: Float,
        val isFadeBoundary: Boolean,
        val reasonAr: String
    ) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
    }

    /**
     * Detect real hard cuts and fade boundaries inside a single raw video clip.
     * Applies:
     * 1) Weighted HSV + Edge content delta (hue=1.0, sat=1.0, lum=1.0, edge=0.5)
     * 2) Adaptive rolling-window threshold ratio (prevents fast pans from false-splitting!)
     * 3) Single-frame FlashFilter (suppresses camera flash spikes!)
     * 4) Minimum scene duration guard (default 1400ms)
     */
    fun detectScenes(
        frames: List<SampledFrame>,
        totalDurationMs: Long,
        baseContentThreshold: Float = 27.0f,
        adaptiveRatioThreshold: Float = 2.15f,
        minSceneLenMs: Long = 1400L
    ): List<DetectedSceneSegment> {
        val safeDur = totalDurationMs.coerceAtLeast(1000L)
        if (frames.size < 3 || safeDur <= minSceneLenMs * 2L) {
            return listOf(DetectedSceneSegment(1, 0L, safeDur, 0f, false, "لقطة واحدة متصلة"))
        }

        val sigs = frames.map { extractHsvSignature(it) }
        val isFlashArr = BooleanArray(sigs.size)
        val rawScores = FloatArray(sigs.size)

        // Pass 1: Identify single-frame flash spikes and compute delta against last NON-flash frame!
        var lastValidIdx = 0
        for (i in 1 until sigs.size) {
            val isWhite = sigs[i].isWhiteFlashFrame
            val singleSpike = i < sigs.lastIndex &&
                computeWeightedContentDelta(sigs[lastValidIdx], sigs[i]) > baseContentThreshold &&
                computeWeightedContentDelta(sigs[i], sigs[i + 1]) > baseContentThreshold &&
                computeWeightedContentDelta(sigs[lastValidIdx], sigs[i + 1]) < baseContentThreshold * 0.72f
            if (isWhite || singleSpike) {
                isFlashArr[i] = true
                rawScores[i] = 0f
                continue
            }
            rawScores[i] = computeWeightedContentDelta(sigs[lastValidIdx], sigs[i])
            lastValidIdx = i
        }

        // Pass 2: Adaptive rolling-window threshold ratio (prevents fast pans from false-splitting!)
        val halfWin = 2
        val cutIndices = mutableListOf<Int>()
        var lastCutMs = 0L

        for (i in 1 until sigs.lastIndex) {
            if (isFlashArr[i]) continue

            val tMs = sigs[i].timestampMs
            if (tMs - lastCutMs < minSceneLenMs || safeDur - tMs < minSceneLenMs) continue

            var neighborSum = 0f
            var neighborCnt = 0
            for (j in (i - halfWin).coerceAtLeast(1)..(i + halfWin).coerceAtMost(rawScores.lastIndex)) {
                if (j == i || isFlashArr[j]) continue
                neighborSum += rawScores[j]
                neighborCnt++
            }
            val localMean = (neighborSum / neighborCnt.coerceAtLeast(1)).coerceAtLeast(4.5f)
            val adaptiveRatio = rawScores[i] / localMean
            val isFade = sigs[i].isDarkFadeFrame && !sigs[i - 1].isDarkFadeFrame

            val triggersCut = (rawScores[i] >= baseContentThreshold && adaptiveRatio >= adaptiveRatioThreshold) ||
                rawScores[i] >= baseContentThreshold * 1.95f ||
                isFade

            if (triggersCut) {
                cutIndices.add(i)
                lastCutMs = tMs
            }
        }

        if (cutIndices.isEmpty()) {
            return listOf(DetectedSceneSegment(1, 0L, safeDur, rawScores.maxOrNull() ?: 0f, false, "مشهد متصل دون قطع داخلي"))
        }

        val out = mutableListOf<DetectedSceneSegment>()
        var startMs = 0L
        var segIdx = 1
        for (ci in cutIndices) {
            val cutMs = sigs[ci].timestampMs.coerceIn(startMs + 500L, safeDur - 500L)
            val isFade = sigs[ci].isDarkFadeFrame
            out.add(
                DetectedSceneSegment(
                    index = segIdx++,
                    startMs = startMs,
                    endMs = cutMs,
                    cutScore = rawScores[ci],
                    isFadeBoundary = isFade,
                    reasonAr = if (isFade) "حد مشهد مكتشف (تلاشٍ داكن)" else "قطع مشهد مكتشف تلقائيًا (HSV Adaptive)"
                )
            )
            startMs = cutMs
        }
        out.add(
            DetectedSceneSegment(
                index = segIdx,
                startMs = startMs,
                endMs = safeDur,
                cutScore = rawScores[cutIndices.last()],
                isFadeBoundary = false,
                reasonAr = "المشهد الأخير داخل الملف الخام"
            )
        )
        return out
    }

    /**
     * Weighted HSV + edge distance (circular Hue difference + S + V + structural edge).
     */
    fun computeWeightedContentDelta(a: FrameHsvSignature, b: FrameHsvSignature): Float {
        var dH = abs(a.meanH - b.meanH)
        if (dH > 180f) dH = 360f - dH
        val dHNorm = (dH / 180f) * 255f
        val dS = abs(a.meanS - b.meanS) * 255f
        val dV = abs(a.meanV - b.meanV) * 255f
        val dE = abs(a.meanEdge - b.meanEdge) * 2.5f
        return (dHNorm * 1.0f + dS * 1.0f + dV * 1.0f + dE * 0.5f) / 3.5f
    }

    private fun extractHsvSignature(frame: SampledFrame): FrameHsvSignature {
        val bmp = frame.bitmap
        val w = bmp.width
        val h = bmp.height
        val stepX = (w / 20).coerceAtLeast(1)
        val stepY = (h / 20).coerceAtLeast(1)
        val hsv = FloatArray(3)
        var hSum = 0f; var sSum = 0f; var vSum = 0f; var edgeSum = 0f; var count = 0
        var prevL = 0f

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = bmp.getPixel(x, y)
                Color.colorToHSV(px, hsv)
                hSum += hsv[0]
                sSum += hsv[1]
                vSum += hsv[2]
                val lum = hsv[2] * 255f
                if (x > 0) edgeSum += abs(lum - prevL)
                prevL = lum
                count++
                x += stepX
            }
            y += stepY
        }
        val div = count.coerceAtLeast(1).toFloat()
        val mV = vSum / div
        return FrameHsvSignature(
            timestampMs = frame.timestampMs,
            meanH = hSum / div,
            meanS = sSum / div,
            meanV = mV,
            meanEdge = edgeSum / div,
            isDarkFadeFrame = mV <= 0.08f,
            isWhiteFlashFrame = mV >= 0.94f
        )
    }
}
