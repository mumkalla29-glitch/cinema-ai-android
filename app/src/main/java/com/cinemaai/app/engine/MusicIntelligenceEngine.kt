package com.cinemaai.app.engine

import com.cinemaai.app.model.MusicAnalysis
import kotlin.math.abs

/**
 * Clean-room native Kotlin Music Intelligence & Section Detection Engine,
 * incorporating the cumsum non-overlapping best-energy segment finder & beat-to-energy
 * matching concepts from ZiadAbdelkarim/beat-synced-edit (MIT, commit 48c09c92ee69).
 *
 * Guarantees one unified continuous soundtrack with real musical sections
 * (INTRO / BUILD / DROP / VALLEY / OUTRO) and beat-aligned timeline slots!
 */
object MusicIntelligenceEngine {

    enum class MusicalSection(val id: String, val labelAr: String, val targetGainMul: Float) {
        INTRO("intro", "مقدمة موسيقية", 0.72f),
        BUILD("build", "تصاعد إيقاعي", 0.90f),
        DROP("drop", "ذروة موسيقية (Drop)", 1.12f),
        VALLEY("valley", "استراحة هادئة (Valley)", 0.62f),
        OUTRO("outro", "خاتمة موسيقية", 0.70f)
    }

    data class EnergySegment(
        val rank: Int,
        val startMs: Long,
        val endMs: Long,
        val avgEnergy: Float
    )

    data class MusicalBeatSlot(
        val index: Int,
        val startMs: Long,
        val endMs: Long,
        val energyLevel: Float, // 0..1 normalized
        val section: MusicalSection,
        val isPeak: Boolean,
        val isValley: Boolean,
        val beatAligned: Boolean
    ) {
        val durationMs: Long get() = (endMs - startMs).coerceAtLeast(450L)
    }

    /**
     * Port of MIT beat_map.py cumsum non-overlapping highest-energy segment extraction.
     */
    fun findTopEnergySegments(
        waveformPeaks: List<Float>,
        totalDurationMs: Long,
        targetSegmentMs: Long = 15_000L,
        numSegments: Int = 3
    ): List<EnergySegment> {
        if (waveformPeaks.isEmpty() || totalDurationMs <= targetSegmentMs) {
            val avg = if (waveformPeaks.isEmpty()) 0.5f else waveformPeaks.average().toFloat()
            return listOf(EnergySegment(1, 0L, totalDurationMs.coerceAtLeast(1000L), avg))
        }
        val n = waveformPeaks.size
        val stepMs = totalDurationMs.toFloat() / n.toFloat()
        val winBins = (targetSegmentMs / stepMs).toInt().coerceIn(2, n)
        if (winBins >= n) {
            return listOf(EnergySegment(1, 0L, totalDurationMs, waveformPeaks.average().toFloat()))
        }

        val cumsum = FloatArray(n)
        var acc = 0f
        for (i in 0 until n) {
            acc += waveformPeaks[i]
            cumsum[i] = acc
        }

        val usedRanges = mutableListOf<Pair<Int, Int>>()
        val result = mutableListOf<EnergySegment>()
        for (rank in 1..numSegments) {
            var bestIdx = -1
            var bestAvg = -1f
            for (i in 0..(n - winBins)) {
                val endIdx = i + winBins - 1
                val overlaps = usedRanges.any { (us, ue) -> !(endIdx < us || i > ue) }
                if (overlaps) continue
                val sum = if (i == 0) cumsum[endIdx] else cumsum[endIdx] - cumsum[i - 1]
                val avg = sum / winBins
                if (avg > bestAvg) {
                    bestAvg = avg
                    bestIdx = i
                }
            }
            if (bestIdx < 0) break
            val endIdx = bestIdx + winBins - 1
            usedRanges.add(bestIdx to endIdx)
            result.add(
                EnergySegment(
                    rank = rank,
                    startMs = (bestIdx * stepMs).toLong(),
                    endMs = ((endIdx + 1) * stepMs).toLong().coerceAtMost(totalDurationMs),
                    avgEnergy = bestAvg.coerceIn(0f, 1f)
                )
            )
        }
        return result
    }

    /**
     * Build ordered, beat-aligned musical timeline slots across the target shot count!
     * Automatically classifies each slot into INTRO / BUILD / DROP / VALLEY / OUTRO
     * from the real soundtrack waveform energy envelope when available.
     */
    fun buildBeatSlots(
        shotCount: Int,
        avgShotSec: Float,
        musicAnalysis: MusicAnalysis?
    ): List<MusicalBeatSlot> {
        val n = shotCount.coerceAtLeast(1)
        val peaks = musicAnalysis?.waveformPeaks.orEmpty()
        val beats = ((musicAnalysis?.downbeatTimestampsMs ?: emptyList()) + (musicAnalysis?.beatTimestampsMs ?: emptyList()))
            .distinct().sorted()

        val estTotalMs = (n * avgShotSec * 1000f).toLong().coerceAtLeast(3000L)
        val baseLenMs = (avgShotSec * 1000f).toLong().coerceIn(1100L, 6800L)

        var cursor = 0L
        val raw = mutableListOf<Triple<Long, Long, Float>>()
        for (i in 0 until n) {
            var end = cursor + baseLenMs
            val ratio = if (n == 1) 0.5f else i.toFloat() / (n - 1).toFloat()
            // Sample real soundtrack energy at this timeline ratio (fallback to smooth cinema arc if no audio peaks)
            val energy = if (peaks.size >= 4) {
                val pIdx = (ratio * (peaks.size - 1)).toInt().coerceIn(0, peaks.lastIndex)
                peaks[pIdx].coerceIn(0.05f, 1.0f)
            } else {
                when {
                    i == 0 -> 0.45f
                    i == n - 1 -> 0.38f
                    ratio in 0.52f..0.78f -> 0.92f
                    ratio in 0.30f..0.48f -> 0.35f
                    else -> 0.68f
                }
            }
            // Snap slot cut boundary to nearest musical beat/downbeat within ±320ms
            if (beats.isNotEmpty() && i < n - 1) {
                val nearest = beats.minByOrNull { abs(it - end) }
                if (nearest != null && abs(nearest - end) <= 320L && nearest > cursor + 900L) {
                    end = nearest
                }
            }
            raw.add(Triple(cursor, end, energy))
            cursor = end
        }

        val sortedE = raw.map { it.third }.sorted()
        val peakThresh = sortedE[(sortedE.size * 0.72f).toInt().coerceIn(0, sortedE.lastIndex)]
        val valleyThresh = sortedE[(sortedE.size * 0.28f).toInt().coerceIn(0, sortedE.lastIndex)]

        return raw.mapIndexed { idx, (s, e, energy) ->
            val isPeak = energy >= peakThresh && idx > 0 && idx < n - 1
            val isValley = energy <= valleyThresh && idx > 0 && idx < n - 1
            val section = when {
                idx == 0 -> MusicalSection.INTRO
                idx == n - 1 -> MusicalSection.OUTRO
                isPeak -> MusicalSection.DROP
                isValley -> MusicalSection.VALLEY
                else -> MusicalSection.BUILD
            }
            val snapped = beats.any { abs(it - e) <= 120L }
            MusicalBeatSlot(idx, s, e, energy, section, isPeak, isValley, snapped)
        }
    }
}
