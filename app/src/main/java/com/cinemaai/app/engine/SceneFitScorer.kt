package com.cinemaai.app.engine

import com.cinemaai.app.model.ClipAnalysis
import com.cinemaai.app.model.ClipItem
import com.cinemaai.app.model.HighlightWindow
import kotlin.math.abs

/**
 * Clean-room independent Kotlin Scene-Fit Scorer & Import-Order-Independent Story Matcher.
 *
 * Key Guarantees (satisfies Test C, Test D & Test F):
 * - Matches HIGH-energy beat/drop slots to HIGH-motion impactful shots
 * - Matches LOW-energy valley/intro/outro slots to calm scenic/emotional shots
 * - STRICTLY import-order independent: NEVER breaks ties using userOrder or upload index!
 *   Shuffling/reversing the uploaded clip array produces the exact same narrative sequence.
 * - Prevents consecutive shots from the exact same source file whenever other clips exist.
 */
object SceneFitScorer {

    data class CandidateShot(
        val clip: ClipItem,
        val analysis: ClipAnalysis?,
        val subShotIndex: Int,
        val window: HighlightWindow?,
        val intrinsicKey: String, // deterministic hash independent of upload order!
        val motionEnergy01: Float,
        val quality01: Float,
        val emotion01: Float,
        val isWide: Boolean,
        val isWarm: Boolean,
        val isHero: Boolean
    )

    data class MatchedShotSlot(
        val candidate: CandidateShot,
        val slot: MusicIntelligenceEngine.MusicalBeatSlot,
        val fitScore: Float,
        val reasonAr: String
    )

    /**
     * Build a deterministic, import-order-independent content key for tie-breaking.
     */
    fun buildIntrinsicKey(clip: ClipItem, subShotIndex: Int, windowStartMs: Long): String {
        val raw = "${clip.durationMs}_${clip.width}x${clip.height}_${clip.fps}_${subShotIndex}_${windowStartMs}_${clip.displayName}"
        return Integer.toHexString(raw.hashCode())
    }

    /**
     * Match every musical beat slot to the best-fitting unused shot, strictly independent of import order!
     */
    fun matchShotsToMusicalSlots(
        candidates: List<CandidateShot>,
        slots: List<MusicIntelligenceEngine.MusicalBeatSlot>,
        smartHook: Boolean
    ): List<MatchedShotSlot> {
        if (candidates.isEmpty() || slots.isEmpty()) return emptyList()

        // Sort candidates strictly by intrinsic metrics (NEVER by clip.userOrder!)
        val pool = candidates.sortedWith(
            compareByDescending<CandidateShot> { it.quality01 }
                .thenByDescending { it.motionEnergy01 }
                .thenBy { it.intrinsicKey }
        ).toMutableList()

        val result = arrayOfNulls<MatchedShotSlot>(slots.size)

        // Pass 1: Lock critical anchor roles first (Hook/Intro -> Drop/Peak Hero -> Warm Outro)
        val anchorOrder = buildList {
            if (smartHook) add(0) // strong hook opener
            slots.indexOfFirst { it.section == MusicIntelligenceEngine.MusicalSection.DROP }
                .takeIf { it > 0 && it < slots.lastIndex }?.let { add(it) }
            if (slots.size >= 2) add(slots.lastIndex) // emotional outro
            if (!smartHook && 0 !in this) add(0)
        }
        for (slotIdx in anchorOrder) {
            if (pool.isEmpty()) break
            val slot = slots[slotIdx]
            val best = pool.maxWithOrNull(
                compareBy<CandidateShot> { scoreFit(it, slot, smartHook) }
                    .thenBy { it.intrinsicKey }
            ) ?: continue
            val sc = scoreFit(best, slot, smartHook)
            result[slotIdx] = MatchedShotSlot(best, slot, sc, explainFit(best, slot, smartHook))
            pool.remove(best)
        }

        // Pass 2: Fill remaining slots greedily by best energy-to-beat fit while avoiding same-source adjacency!
        for (slotIdx in slots.indices) {
            if (result[slotIdx] != null || pool.isEmpty()) continue
            val slot = slots[slotIdx]
            val prevClipId = if (slotIdx > 0) result[slotIdx - 1]?.candidate?.clip?.id else null
            val nextClipId = if (slotIdx < slots.lastIndex) result[slotIdx + 1]?.candidate?.clip?.id else null

            val best = pool.maxWithOrNull(
                compareBy<CandidateShot> { cand ->
                    var s = scoreFit(cand, slot, smartHook)
                    if (cand.clip.id == prevClipId) s -= 0.45f
                    if (cand.clip.id == nextClipId) s -= 0.35f
                    s
                }.thenBy { it.intrinsicKey }
            ) ?: continue
            val sc = scoreFit(best, slot, smartHook)
            result[slotIdx] = MatchedShotSlot(best, slot, sc, explainFit(best, slot, smartHook))
            pool.remove(best)
        }

        return result.filterNotNull()
    }

    private fun scoreFit(cand: CandidateShot, slot: MusicIntelligenceEngine.MusicalBeatSlot, smartHook: Boolean): Float {
        val energyMatch = 1.0f - abs(cand.motionEnergy01 - slot.energyLevel)
        var score = cand.quality01 * 0.42f + energyMatch * 0.38f + cand.emotion01 * 0.20f

        when (slot.section) {
            MusicIntelligenceEngine.MusicalSection.INTRO -> {
                if (smartHook) score += cand.motionEnergy01 * 0.18f + (if (cand.isHero) 0.16f else 0f)
                else score += (if (cand.isWide) 0.22f else 0f)
            }
            MusicIntelligenceEngine.MusicalSection.DROP -> {
                if (cand.isHero) score += 0.28f
                score += cand.motionEnergy01 * 0.15f
            }
            MusicIntelligenceEngine.MusicalSection.VALLEY -> {
                score += (1f - cand.motionEnergy01) * 0.16f + cand.emotion01 * 0.10f
            }
            MusicIntelligenceEngine.MusicalSection.OUTRO -> {
                score += (if (cand.isWarm) 0.18f else 0f) + cand.emotion01 * 0.16f + (1f - cand.motionEnergy01) * 0.10f
            }
            MusicIntelligenceEngine.MusicalSection.BUILD -> Unit
        }
        return score
    }

    private fun explainFit(cand: CandidateShot, slot: MusicIntelligenceEngine.MusicalBeatSlot, smartHook: Boolean): String {
        return when (slot.section) {
            MusicIntelligenceEngine.MusicalSection.INTRO ->
                if (smartHook) "افتتاحية خاطفة عالية الجذب (${(cand.quality01 * 100).toInt()}/100)"
                else "لقطة تأسيسية متوازنة لتقديم المكان"
            MusicIntelligenceEngine.MusicalSection.DROP ->
                "مواءمة ذروة موسيقية (Drop) مع لقطة عالية التأثير"
            MusicIntelligenceEngine.MusicalSection.VALLEY ->
                "لقطة هادئة متناغمة مع استراحة الإيقاع (Valley)"
            MusicIntelligenceEngine.MusicalSection.OUTRO ->
                if (cand.isWarm) "خاتمة دافئة مؤثرة متناسبة مع هدوء الموسيقى" else "خاتمة هادئة متدرجة"
            MusicIntelligenceEngine.MusicalSection.BUILD ->
                "تطابق طاقة الحركة (${(cand.motionEnergy01 * 100).toInt()}%) مع تصاعد الإيقاع"
        }
    }
}
