package com.cinemaai.app.engine

import android.content.Context
import android.graphics.Color
import android.net.Uri
import com.cinemaai.app.data.LocalMediaInspector
import com.cinemaai.app.model.*
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * AI FILM ACADEMY — Deep Reference Film Study Engine.
 * Extracts general stylistic fingerprints across 5 cinematic pillars:
 *   1) Editing (shot length, cut rate, pacing, transitions, intro/climax/outro)
 *   2) Cinematography (shot size, camera motion, composition, zoom tendency, sharpness)
 *   3) Color (shadow/highlight mood, warmth, saturation, contrast, skin tone)
 *   4) Audio (BPM, dynamic range, silence breaths via real PCM MusicBeatAnalyzer)
 *   5) Creative (emotional arc, hook strength, reusable Arabic cinema rules)
 *
 * Strictly extracts general stylistic patterns — NEVER copies footage, scenes, or copyrighted audio!
 */
class AcademyStudyEngine(private val context: Context) {

    private val inspector = LocalMediaInspector(context)
    private val localAnalyzer = LocalVideoAnalyzer()
    private val musicAnalyzer = MusicBeatAnalyzer(context)

    fun studyReferenceFilm(
        item: ReferenceFilmItem,
        onProgress: (pct: Int) -> Unit
    ): Pair<ReferenceStyleProfile, List<ExtractedCinemaRule>> {
        if (item.isExternalLink) {
            // Honest guard: we never scrape copyrighted streaming platforms without official APIs
            throw IllegalStateException("التحليل المباشر للروابط الخارجية غير متاح بدون واجهة API رسمية مرخّصة. نزّل الفيديو المسموح به وأضفه من هاتفك.")
        }

        val uri = Uri.parse(item.uriString)
        val durMs = item.durationMs.coerceAtLeast(1000L)
        onProgress(15)

        // Adaptive temporal frame sampling (8–16 frames across long references!)
        val sampleCount = when {
            durMs <= 15_000L -> 8
            durMs <= 45_000L -> 12
            else -> 16
        }
        val frames = inspector.sampleFramesForAnalysis(uri, durMs, count = sampleCount, maxEdge = 240)
        onProgress(45)

        val cutTimestampsMs = mutableListOf<Long>()
        var totalMotion = 0f
        var maxEnergyIdx = 0
        var maxEnergy = -1f
        var lumaSum = 0f; var satSum = 0f; var warmSum = 0f; var contrastSum = 0f
        var skinFrames = 0
        val prevSigs = mutableListOf<IntArray>()

        try {
            if (frames.isEmpty()) {
                throw IllegalStateException("تعذّر استخراج إطارات من الفيديو المرجعي. تحقق من الصيغة وصلاحية الوصول.")
            }

            // Use LocalVideoAnalyzer on sampled window to reuse real face/sharpness/composition logic
            val dummyClip = ClipItem(
                id = item.id, uriString = item.uriString, displayName = item.displayName,
                sizeBytes = item.sizeBytes, durationMs = durMs, width = item.width, height = item.height,
                rotation = 0, fps = item.fps, hasAudio = true, mimeType = "video/mp4",
                thumbnailPath = item.thumbnailPath, userOrder = 1
            )
            val clipA = localAnalyzer.analyzeClip(dummyClip, frames.take(8), EditPacing.BALANCED, ProductionMode.AUTO_DIRECTOR, mutableListOf())
            onProgress(68)

            // Scan ALL frames sequentially to measure real hard cuts, pacing & color shifts
            for (i in frames.indices) {
                val bmp = frames[i].bitmap
                val sig = IntArray(64)
                val sw = (bmp.width / 8).coerceAtLeast(1)
                val sh = (bmp.height / 8).coerceAtLeast(1)
                var fl = 0f; var fs = 0f; var fw = 0f; var flSq = 0f; var pxN = 0
                for (sy in 0 until 8) {
                    for (sx in 0 until 8) {
                        val px = bmp.getPixel((sx * sw).coerceAtMost(bmp.width - 1), (sy * sh).coerceAtMost(bmp.height - 1))
                        val r = Color.red(px); val g = Color.green(px); val b = Color.blue(px)
                        val luma = 0.299f * r + 0.587f * g + 0.114f * b
                        val maxC = maxOf(r, g, b).toFloat(); val minC = minOf(r, g, b).toFloat()
                        val sat = if (maxC > 1f) ((maxC - minC) / maxC) * 100f else 0f
                        sig[sy * 8 + sx] = luma.toInt()
                        fl += luma; flSq += luma * luma; fs += sat; fw += (r - b); pxN++
                    }
                }
                val ml = fl / pxN.coerceAtLeast(1)
                val std = kotlin.math.sqrt((flSq / pxN.coerceAtLeast(1) - ml * ml).coerceAtLeast(1f))
                lumaSum += ml; satSum += (fs / pxN.coerceAtLeast(1)); warmSum += (fw / pxN.coerceAtLeast(1)); contrastSum += (std / 56f)

                if (prevSigs.isNotEmpty()) {
                    var diff = 0f
                    val p = prevSigs.last()
                    for (k in 0 until 64) diff += abs(sig[k] - p[k])
                    diff /= 64f
                    totalMotion += diff
                    if (diff >= 36f) cutTimestampsMs.add(frames[i].timestampMs)
                    val energy = diff * 0.7f + std * 0.3f
                    if (energy > maxEnergy) {
                        maxEnergy = energy
                        maxEnergyIdx = i
                    }
                }
                prevSigs.add(sig)
            }
            if (clipA.faceCount > 0) skinFrames = 1

            onProgress(84)
            // Audio pillar: real PCM BPM & silence breath detection
            val musicA = runCatching {
                musicAnalyzer.analyzeTrack(uri, "ref_${item.id}", bpmHint = 96)
            }.getOrNull()
            onProgress(95)

            val n = frames.size.coerceAtLeast(1)
            val avgLuma = (lumaSum / n).roundToInt().coerceIn(0, 255)
            val avgSat = (satSum / n).roundToInt().coerceIn(0, 100)
            val avgWarm = warmSum / n
            val avgContrast = (contrastSum / n).coerceIn(0.65f, 1.55f)
            val estShots = (cutTimestampsMs.size + 1).coerceAtLeast(2)
            val avgShotSec = ((durMs / 1000f) / estShots).coerceIn(1.0f, 9.0f)
            val cutRatePerMin = ((estShots / (durMs / 60_000f)).coerceIn(4f, 65f))
            val climaxRatio = (maxEnergyIdx.toFloat() / (n - 1).coerceAtLeast(1)).coerceIn(0.15f, 0.90f)
            val avgMotionNorm = (totalMotion / (n - 1).coerceAtLeast(1)).coerceIn(5f, 90f)

            val pacingId = when {
                avgShotSec <= 2.3f || cutRatePerMin >= 26f -> EditPacing.DYNAMIC.id
                avgShotSec >= 4.4f -> EditPacing.CALM.id
                else -> EditPacing.BALANCED.id
            }
            val prefTrans = when {
                clipA.cameraMotionDir in listOf("pan_left", "pan_right") -> TransitionKind.WHIP_PAN.id
                avgLuma < 82 -> TransitionKind.CROSS_DISSOLVE.id
                avgWarm > 16f -> TransitionKind.LIGHT_LEAK.id
                else -> TransitionKind.HARD_CUT.id
            }
            val recStyle = when {
                avgSat < 14 -> CinematicStyle.BW_CLASSIC.id
                item.school == CinemaSchool.WEDDING -> CinematicStyle.WEDDING_LUXURY.id
                avgLuma < 80 -> CinematicStyle.MOODY_CINEMATIC.id
                avgWarm > 18f -> CinematicStyle.GOLDEN_HOUR.id
                avgWarm > 6f -> CinematicStyle.CINEMATIC_WARM.id
                avgSat > 56 -> CinematicStyle.TEAL_ORANGE.id
                else -> CinematicStyle.CLEAN_NATURAL.id
            }
            val transDensity = when (pacingId) {
                EditPacing.DYNAMIC.id -> 0.42f
                EditPacing.CALM.id -> 0.22f
                else -> 0.30f
            }

            val shadowTone = if (avgLuma < 90) "ظلال عميقة مائلة للزرقة" else "ظلال ناعمة متوازنة"
            val highTone = if (avgWarm > 10f) "إضاءة دافئة ذهبية" else "إضاءة نقية حيادية"
            val usesSilence = musicA?.quietSectionsMs?.isNotEmpty() == true
            val bpm = musicA?.bpm ?: if (pacingId == EditPacing.DYNAMIC.id) 122 else 86

            val introStyle = if (clipA.hasVisualDetail) "افتتاحية تفاصيل قريبة (Insert Hook)" else "افتتاحية تأسيسية واسعة"
            val outroStyle = if (avgWarm > 10f) "خاتمة دافئة متلاشية" else "خاتمة هادئة"
            val summary = "متوسط اللقطة ${"%.1f".format(avgShotSec)}ث (${cutRatePerMin.roundToInt()} قطع/دقيقة) • إيقاع «${EditPacing.entries.first { it.id == pacingId }.labelAr}» • BPM ~$bpm • ألوان: ${CinematicStyle.fromId(recStyle).labelAr}."

            val profile = ReferenceStyleProfile(
                refId = item.id,
                title = item.displayTitle,
                school = item.school,
                avgShotLengthSec = avgShotSec,
                cutRatePerMin = cutRatePerMin,
                pacingId = pacingId,
                transitionDensity = transDensity,
                preferredTransitionId = prefTrans,
                introStyleAr = introStyle,
                climaxPositionRatio = climaxRatio,
                outroStyleAr = outroStyle,
                dominantShotSizeAr = clipA.shotTypeAr,
                cameraMotionStyleAr = clipA.cameraMotionDirAr,
                avgCompositionScore = clipA.compositionScore,
                zoomTendency = if (avgMotionNorm < 25f) 0.42f else 0.22f,
                avgSharpness = clipA.sharpnessScore,
                avgBrightness = avgLuma,
                avgSaturation = avgSat,
                avgContrast = avgContrast,
                warmthBias = avgWarm,
                shadowToneAr = shadowTone,
                highlightToneAr = highTone,
                skinTonePresence = if (skinFrames > 0) clipA.skinToneRatio.coerceAtLeast(0.18f) else clipA.skinToneRatio,
                recommendedStyleId = recStyle,
                estimatedBpm = bpm,
                audioDynamicRange = if (usesSilence) 0.78f else 0.45f,
                usesSilenceBreath = usesSilence,
                audioSummaryAr = "إيقاع $bpm BPM${if (usesSilence) " مع وقفات هدوء درامية" else ""}",
                emotionalArcSummaryAr = "ذروة عند ${(climaxRatio * 100).roundToInt()}% من مدة العمل",
                hookStrength = (65 + (if (clipA.motionScore >= 35) 18 else 6) + (if (clipA.hasVisualDetail) 10 else 0)).coerceAtMost(96),
                reportSummaryAr = summary,
                analyzedAtMs = System.currentTimeMillis()
            )

            // Extract real structured rules for MY DIRECTOR'S BRAIN!
            val rules = extractCinemaRules(profile, item.userLikedNotes)
            onProgress(100)
            return profile to rules
        } finally {
            frames.forEach { it.bitmap.recycle() }
        }
    }

    private fun extractCinemaRules(p: ReferenceStyleProfile, userNotes: String): List<ExtractedCinemaRule> {
        val out = mutableListOf<ExtractedCinemaRule>()
        val baseId = "rule_${p.refId}"
        out.add(
            ExtractedCinemaRule(
                "${baseId}_edit", p.school, p.title, "مونتاج",
                "معدل قص ${"%.1f".format(p.avgShotLengthSec)}ث لكل لقطة (${p.cutRatePerMin.roundToInt()} قطع/دقيقة) يخدم إيقاع ${p.school.labelAr}.",
                88
            )
        )
        out.add(
            ExtractedCinemaRule(
                "${baseId}_color", p.school, p.title, "ألوان",
                "هوية لونية تجمع بين ${p.shadowToneAr} و${p.highlightToneAr} (تشبع ${p.avgSaturation}%، تباين ${"%.2f".format(p.avgContrast)}).",
                86
            )
        )
        out.add(
            ExtractedCinemaRule(
                "${baseId}_trans", p.school, p.title, "انتقالات",
                "كثافة انتقالات منضبطة (${(p.transitionDensity * 100).toInt()}%) مع تفضيل «${TransitionKind.fromId(p.preferredTransitionId).labelAr}» عند الحاجة.",
                84
            )
        )
        out.add(
            ExtractedCinemaRule(
                "${baseId}_story", p.school, p.title, "قصة",
                "${p.introStyleAr} ثم تصاعد نحو الذروة عند ${(p.climaxPositionRatio * 100).roundToInt()}% ثم ${p.outroStyleAr}.",
                85
            )
        )
        if (userNotes.isNotBlank()) {
            out.add(
                ExtractedCinemaRule(
                    "${baseId}_note", p.school, p.title, "ملاحظة المصور",
                    userNotes.trim(),
                    95
                )
            )
        }
        return out
    }

    /**
     * Find perceptually similar references inside the Academy library
     */
    fun findSimilarReferenceTitle(profile: ReferenceStyleProfile, existing: List<ReferenceFilmItem>): String? {
        for (other in existing) {
            val op = other.profile ?: continue
            if (other.id == profile.refId) continue
            val shotDiff = abs(op.avgShotLengthSec - profile.avgShotLengthSec)
            val lumaDiff = abs(op.avgBrightness - profile.avgBrightness)
            val warmDiff = abs(op.warmthBias - profile.warmthBias)
            if (shotDiff <= 0.7f && lumaDiff <= 22 && warmDiff <= 10f && op.recommendedStyleId == profile.recommendedStyleId) {
                return other.displayTitle
            }
        }
        return null
    }

    /**
     * Section 6: Mix Cinematic Styles from up to 4 different reference profiles!
     */
    fun applyStyleMixToSettings(
        base: ProjectSettings,
        mix: StyleMixConfig,
        allRefs: List<ReferenceFilmItem>
    ): ProjectSettings {
        var next = base
        val byId = allRefs.associateBy { it.id }

        byId[mix.colorRefId]?.profile?.let { cp ->
            next = next.copy(
                style = CinematicStyle.fromId(cp.recommendedStyleId),
                lutStrength = mix.colorWeight.coerceIn(0.2f, 1.0f),
                enableColorGrading = true
            )
        }
        byId[mix.transitionRefId]?.profile?.let { tp ->
            val scaledDensity = tp.transitionDensity * mix.transitionWeight
            val ti = when {
                scaledDensity <= 0.08f -> TransitionIntensity.NONE
                scaledDensity <= 0.25f -> TransitionIntensity.LIGHT
                scaledDensity <= 0.45f -> TransitionIntensity.MEDIUM
                else -> TransitionIntensity.STRONG
            }
            next = next.copy(transitionIntensity = ti, enableTransitions = ti != TransitionIntensity.NONE)
        }
        byId[mix.pacingRefId]?.profile?.let { pp ->
            val p = EditPacing.entries.firstOrNull { it.id == pp.pacingId } ?: EditPacing.BALANCED
            next = next.copy(pacing = p)
        }
        byId[mix.storyRefId]?.profile?.let { sp ->
            next = next.copy(
                smartHook = sp.hookStrength >= 82,
                zoomIntensity = (sp.zoomTendency * mix.storyWeight).coerceIn(0f, 0.85f)
            )
        }
        return next
    }
}
