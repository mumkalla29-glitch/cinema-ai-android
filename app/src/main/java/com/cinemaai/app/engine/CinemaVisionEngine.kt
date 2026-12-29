package com.cinemaai.app.engine

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Clean-room native Kotlin computer vision algorithms inspired by OpenCV (Apache-2.0).
 * Avoids +40–90 MB native ABI bloat inside the offline ~25 MB APK while delivering genuine:
 *  - 3x3 Laplacian variance sharpness / focus metric
 *  - 3x3 Sobel gradient edge magnitude
 *  - Coarse block-matching optical flow (global pan vector vs real shake!)
 *  - Percentile dynamic range & atmospheric dehaze estimator
 */
object CinemaVisionEngine {

    data class MotionEstimate(
        val panX: Float,        // average horizontal pixel shift per block
        val panY: Float,        // average vertical pixel shift per block
        val shakeScore: Float,  // 0..1 normalized residual jitter + high motion
        val motionMag: Float    // overall flow magnitude
    )

    data class ContrastProfile(
        val p5: Int,
        val p50: Int,
        val p95: Int,
        val dynamicRange: Float,         // 0..1
        val recommendedDehaze: Float     // 0..0.38
    )

    /**
     * OpenCV-style 3x3 Laplacian kernel [0, 1, 0; 1, -4, 1; 0, 1, 0] variance.
     * Accurately separates crisp in-focus frames from motion/focus blur!
     */
    fun laplacianSharpnessVariance(luma: ByteArray, w: Int, h: Int): Float {
        if (w < 4 || h < 4 || luma.size < w * h) return 0f
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = luma[row + x].toInt() and 0xFF
                val up = luma[row - w + x].toInt() and 0xFF
                val dn = luma[row + w + x].toInt() and 0xFF
                val lt = luma[row + x - 1].toInt() and 0xFF
                val rt = luma[row + x + 1].toInt() and 0xFF
                val lap = (up + dn + lt + rt - 4 * c).toDouble()
                sum += lap
                sumSq += lap * lap
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        val variance = (sumSq / count) - (mean * mean)
        return variance.coerceAtLeast(0.0).toFloat()
    }

    /**
     * Normalized 0..1 focus sharpness score derived from Laplacian variance.
     */
    fun normalizedFocusScore(luma: ByteArray, w: Int, h: Int): Float {
        val v = laplacianSharpnessVariance(luma, w, h)
        // Empirically calibrated for 64x36 – 160x90 preview/analysis frames
        return (sqrt(v) / 48f).coerceIn(0f, 1f)
    }

    /**
     * OpenCV-style 3x3 Sobel gradient magnitude mean (0..255+).
     */
    fun sobelMeanMagnitude(luma: ByteArray, w: Int, h: Int): Float {
        if (w < 4 || h < 4 || luma.size < w * h) return 0f
        var sum = 0.0
        var count = 0
        for (y in 1 until h - 1) {
            val r0 = (y - 1) * w
            val r1 = y * w
            val r2 = (y + 1) * w
            for (x in 1 until w - 1) {
                val tl = luma[r0 + x - 1].toInt() and 0xFF
                val tc = luma[r0 + x].toInt() and 0xFF
                val tr = luma[r0 + x + 1].toInt() and 0xFF
                val ml = luma[r1 + x - 1].toInt() and 0xFF
                val mr = luma[r1 + x + 1].toInt() and 0xFF
                val bl = luma[r2 + x - 1].toInt() and 0xFF
                val bc = luma[r2 + x].toInt() and 0xFF
                val br = luma[r2 + x + 1].toInt() and 0xFF
                val gx = (-tl + tr - 2 * ml + 2 * mr - bl + br).toDouble()
                val gy = (-tl - 2 * tc - tr + bl + 2 * bc + br).toDouble()
                sum += sqrt(gx * gx + gy * gy)
                count++
            }
        }
        return if (count > 0) (sum / count).toFloat() else 0f
    }

    /**
     * Coarse 8x8 block-matching optical flow between two tiny grayscale frames.
     * Distinguishes smooth intentional camera pans from shaky jitter!
     */
    fun estimateGlobalMotionBlockMatch(prev: ByteArray, curr: ByteArray, w: Int, h: Int): MotionEstimate {
        if (prev.size != curr.size || w < 24 || h < 18) {
            return MotionEstimate(0f, 0f, 0f, 0f)
        }
        val block = 8
        val radius = 2
        val dxs = ArrayList<Float>()
        val dys = ArrayList<Float>()
        var y = radius + 2
        while (y + block + radius < h - 1) {
            var x = radius + 2
            while (x + block + radius < w - 1) {
                var bestSad = Int.MAX_VALUE
                var bestDx = 0
                var bestDy = 0
                for (dy in -radius..radius) {
                    for (dx in -radius..radius) {
                        var sad = 0
                        for (by in 0 until block step 2) {
                            val pr = (y + by) * w + x
                            val cr = (y + by + dy) * w + (x + dx)
                            for (bx in 0 until block step 2) {
                                sad += abs((prev[pr + bx].toInt() and 0xFF) - (curr[cr + bx].toInt() and 0xFF))
                            }
                        }
                        if (sad < bestSad) {
                            bestSad = sad
                            bestDx = dx
                            bestDy = dy
                        }
                    }
                }
                dxs.add(bestDx.toFloat())
                dys.add(bestDy.toFloat())
                x += block
            }
            y += block
        }
        if (dxs.isEmpty()) return MotionEstimate(0f, 0f, 0f, 0f)
        val meanDx = dxs.average().toFloat()
        val meanDy = dys.average().toFloat()
        val mag = sqrt(meanDx * meanDx + meanDy * meanDy)

        // Residual dispersion measures chaotic handheld shake rather than smooth pan
        var dispersion = 0f
        for (i in dxs.indices) {
            val ex = dxs[i] - meanDx
            val ey = dys[i] - meanDy
            dispersion += sqrt(ex * ex + ey * ey)
        }
        val meanDisp = dispersion / dxs.size
        val shake = ((meanDisp * 0.45f + mag * 0.16f) / 2.2f).coerceIn(0f, 1f)
        return MotionEstimate(meanDx, meanDy, shake, mag)
    }

    /**
     * Percentile histogram analyzer (inspired by OpenCV CLAHE / contrast stretch).
     * Automatically recommends subtle atmospheric dehaze when shadows are lifted / flat.
     */
    fun computeContrastProfile(luma: ByteArray): ContrastProfile {
        if (luma.isEmpty()) return ContrastProfile(0, 128, 255, 1f, 0f)
        val hist = IntArray(256)
        for (b in luma) hist[b.toInt() and 0xFF]++
        val total = luma.size
        fun percentile(p: Float): Int {
            val target = (total * p).toInt()
            var acc = 0
            for (i in 0..255) {
                acc += hist[i]
                if (acc >= target) return i
            }
            return 255
        }
        val p5 = percentile(0.05f)
        val p50 = percentile(0.50f)
        val p95 = percentile(0.95f)
        val dr = ((p95 - p5) / 255f).coerceIn(0f, 1f)
        // Hazy / misty scenes typically have elevated black floor (p5 > 38) + narrow range (dr < 0.65)
        val dehaze = if (p5 >= 36 && dr < 0.68f) {
            (((p5 - 32f) / 90f) * 0.45f).coerceIn(0.06f, 0.36f)
        } else 0f
        return ContrastProfile(p5, p50, p95, dr, dehaze)
    }
}
