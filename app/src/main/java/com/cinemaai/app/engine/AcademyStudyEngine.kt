package com.cinemaai.app.engine

import android.content.Context
import android.graphics.Color
import android.net.Uri
import com.cinemaai.app.data.LocalMediaInspector
import com.cinemaai.app.model.*
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * AI FILM ACADEMY v6.0 — Deep Reference Study Engine + 7-Slot Pro Mix Conflict Resolver & Optimizer.
 */
class AcademyStudyEngine(private val context: Context) {

    private val inspector = LocalMediaInspector(context)
    private val localAnalyzer = LocalVideoAnalyzer()
    private val musicAnalyzer = MusicBeatAnalyzer(context)

    fun studyReferenceFilm(
        item: ReferenceFilmItem,
        onStageUpdate: (stages: List<StudyStageProgress>, overallPct: Int) -> Unit
    ): Pair<ReferenceStyleProfile, List<ExtractedCinemaRule>> {
        if (item.isExternalLink) {
            throw IllegalStateException("التحليل المباشر للروابط الخارجية غير متاح بدون API رسمي مرخّص. نزّل الفيديو المسموح به وأضفه من هاتفك.")
        }

        val stages = StudyStageId.entries.map { StudyStageProgress(it, "pending", 0, "") }.toMutableList()
        fun emit(idx: Int, status: String, pct: Int, detail: String, overall: Int) {
            stages[idx] = StudyStageProgress(stages[idx].stage, status, pct, detail)
            onStageUpdate(stages.toList(), overall)
        }

        // Stage 1: Inspect
        emit(0, "running", 40, "قراءة المدة والدقة ومعدل الإطارات", 8)
        val uri = Uri.parse(item.uriString)
        val durMs = item.durationMs.coerceAtLeast(1000L)
        emit(0, "done", 100, "${item.width}×${item.height} • ${item.fps}fps • ${durMs / 1000}ث", 15)

        // Stage 2: Adaptive frame sampling
        val sampleCount = when {
            durMs <= 15_000L -> 8
            durMs <= 45_000L -> 12
            else -> 16
        }
        emit(1, "running", 35, "استخراج $sampleCount إطارات زمنية", 24)
        val frames = inspector.sampleFramesForAnalysis(uri, durMs, count = sampleCount, maxEdge = 240)
        try {
            if (frames.isEmpty()) {
                emit(1, "error", 0, "تعذّر استخراج الإطارات", 25)
                throw IllegalStateException("تعذّر استخراج إطارات من الفيديو المرجعي. تحقق من الصيغة وصلاحية الوصول.")
            }
            emit(1, "done", 100, "تم استخراج ${frames.size} إطارات بنجاح", 34)

            // Stage 3: Editing & Cut analysis
            emit(2, "running", 40, "كشف القطعات وحساب متوسط طول اللقطة", 44)
            val dummyClip = ClipItem(
                id = item.id, uriString = item.uriString, displayName = item.fileName,
                sizeBytes = item.sizeBytes, durationMs = durMs, width = item.width, height = item.height,
                rotation = 0, fps = item.fps, hasAudio = true, mimeType = "video/mp4",
                thumbnailPath = item.thumbnailPath, userOrder = 1
            )
            val clipA = localAnalyzer.analyzeClip(dummyClip, frames.take(8), EditPacing.BALANCED, ProductionMode.AUTO_DIRECTOR, mutableListOf())

            val cutTimestampsMs = mutableListOf<Long>()
            var totalMotion = 0f; var maxEnergyIdx = 0; var maxEnergy = -1f
            var lumaSum = 0f; var satSum = 0f; var warmSum = 0f; var contrastSum = 0f
            val prevSigs = mutableListOf<IntArray>()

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
                    if (energy > maxEnergy) { maxEnergy = energy; maxEnergyIdx = i }
                }
                prevSigs.add(sig)
            }

            val n = frames.size.coerceAtLeast(1)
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
            emit(2, "done", 100, "${"%.1f".format(avgShotSec)}ث/لقطة • ${cutRatePerMin.roundToInt()} قطع/د", 55)

            // Stage 4: Color & Cinematography
            emit(3, "running", 45, "تحليل الظلال والدفء والتكوين والبشرة", 64)
            val avgLuma = (lumaSum / n).roundToInt().coerceIn(0, 255)
            val avgSat = (satSum / n).roundToInt().coerceIn(0, 100)
            val avgWarm = warmSum / n
            val avgContrast = (contrastSum / n).coerceIn(0.65f, 1.55f)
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
            emit(3, "done", 100, "لون: ${CinematicStyle.fromId(recStyle).labelAr} • تكوين ${clipA.compositionScore}", 75)

            // Stage 5: Audio BPM & Silence breath
            emit(4, "running", 50, "تحليل BPM والديناميكية الصوتية", 83)
            val musicA = runCatching { musicAnalyzer.analyzeTrack(uri, "ref_${item.id}", bpmHint = 96) }.getOrNull()
            val usesSilence = musicA?.quietSectionsMs?.isNotEmpty() == true
            val bpm = musicA?.bpm ?: if (pacingId == EditPacing.DYNAMIC.id) 122 else 86
            emit(4, "done", 100, "إيقاع $bpm BPM${if (usesSilence) " + وقفات هدوء" else ""}", 91)

            // Stage 6: Build Style Profile & Source-linked Rules
            emit(5, "running", 60, "استخلاص القواعد وربطها بالمصدر", 96)
            val transDensity = when (pacingId) { EditPacing.DYNAMIC.id -> 0.42f; EditPacing.CALM.id -> 0.22f; else -> 0.30f }
            val shadowTone = if (avgLuma < 90) "ظلال عميقة مائلة للزرقة" else "ظلال ناعمة متوازنة"
            val highTone = if (avgWarm > 10f) "إضاءة دافئة ذهبية" else "إضاءة نقية حيادية"
            val introStyle = if (clipA.hasVisualDetail) "افتتاحية تفاصيل قريبة (Insert Hook)" else "افتتاحية تأسيسية واسعة"
            val outroStyle = if (avgWarm > 10f) "خاتمة دافئة متلاشية" else "خاتمة هادئة"
            val cleanTitle = item.cleanTitleAr
            val summary = "متوسط اللقطة ${"%.1f".format(avgShotSec)}ث (${cutRatePerMin.roundToInt()} قطع/د) • إيقاع «${EditPacing.entries.first { it.id == pacingId }.labelAr}» • ~$bpm BPM • ${CinematicStyle.fromId(recStyle).labelAr}."

            val profile = ReferenceStyleProfile(
                refId = item.id, title = cleanTitle, school = item.school,
                avgShotLengthSec = avgShotSec, cutRatePerMin = cutRatePerMin, pacingId = pacingId,
                transitionDensity = transDensity, preferredTransitionId = prefTrans,
                introStyleAr = introStyle, climaxPositionRatio = climaxRatio, outroStyleAr = outroStyle,
                dominantShotSizeAr = clipA.shotTypeAr, cameraMotionStyleAr = clipA.cameraMotionDirAr,
                avgCompositionScore = clipA.compositionScore, zoomTendency = if (avgMotionNorm < 25f) 0.42f else 0.22f,
                avgSharpness = clipA.sharpnessScore, avgBrightness = avgLuma, avgSaturation = avgSat,
                avgContrast = avgContrast, warmthBias = avgWarm, shadowToneAr = shadowTone, highlightToneAr = highTone,
                skinTonePresence = if (clipA.faceCount > 0) clipA.skinToneRatio.coerceAtLeast(0.18f) else clipA.skinToneRatio,
                recommendedStyleId = recStyle, estimatedBpm = bpm,
                audioDynamicRange = if (usesSilence) 0.78f else 0.45f, usesSilenceBreath = usesSilence,
                audioSummaryAr = "إيقاع $bpm BPM${if (usesSilence) " مع وقفات هدوء درامية" else ""}",
                emotionalArcSummaryAr = "ذروة عند ${(climaxRatio * 100).roundToInt()}% من مدة الفيلم",
                hookStrength = (65 + (if (clipA.motionScore >= 35) 18 else 6) + (if (clipA.hasVisualDetail) 10 else 0)).coerceAtMost(96),
                reportSummaryAr = summary, analyzedAtMs = System.currentTimeMillis()
            )
            val rules = extractCinemaRules(item.id, cleanTitle, profile, item.userLikedNotes)
            emit(5, "done", 100, "حُفظت ${rules.size} قواعد في ذاكرة المخرج", 100)
            return profile to rules
        } finally {
            frames.forEach { it.bitmap.recycle() }
        }
    }

    private fun extractCinemaRules(refId: String, cleanTitle: String, p: ReferenceStyleProfile, userNotes: String): List<ExtractedCinemaRule> {
        val baseTags = "${p.school.labelAr} ${p.school.shortLabelAr} ${p.recommendedStyleId}"
        val out = mutableListOf(
            ExtractedCinemaRule(
                "rule_${refId}_edit", refId, p.school, cleanTitle, "مونتاج",
                "معدل قص ${"%.1f".format(p.avgShotLengthSec)}ث لكل لقطة (${p.cutRatePerMin.roundToInt()} قطع/دقيقة) يخدم إيقاع ${p.school.labelAr}.",
                "$baseTags مونتاج سرعة قص إيقاع", 88
            ),
            ExtractedCinemaRule(
                "rule_${refId}_color", refId, p.school, cleanTitle, "ألوان",
                "هوية لونية تجمع بين ${p.shadowToneAr} و${p.highlightToneAr} (تشبع ${p.avgSaturation}%، تباين ${"%.2f".format(p.avgContrast)}).",
                "$baseTags ألوان تلوين فلتر ${CinematicStyle.fromId(p.recommendedStyleId).labelAr}", 86
            ),
            ExtractedCinemaRule(
                "rule_${refId}_trans", refId, p.school, cleanTitle, "انتقالات",
                "كثافة انتقالات منضبطة (${(p.transitionDensity * 100).toInt()}%) مع تفضيل «${TransitionKind.fromId(p.preferredTransitionId).labelAr}»؛ انتقالات ناعمة عند تغيّر الإضاءة وقطع مباشر عند التطابق.",
                "$baseTags انتقالات ناعمة قطع مباشر ${TransitionKind.fromId(p.preferredTransitionId).labelAr}", 84
            ),
            ExtractedCinemaRule(
                "rule_${refId}_story", refId, p.school, cleanTitle, "قصة",
                "${p.introStyleAr} ثم تصاعد نحو الذروة عند ${(p.climaxPositionRatio * 100).roundToInt()}% ثم ${p.outroStyleAr}.",
                "$baseTags قصة بناء مقدمة ذروة نهاية", 85
            ),
            ExtractedCinemaRule(
                "rule_${refId}_audio", refId, p.school, cleanTitle, "صوت",
                "${p.audioSummaryAr} — يُنصح بمزامنة القص مع الجمل الموسيقية لا مع كل نبضة.",
                "$baseTags صوت موسيقى إيقاع bpm", 83
            )
        )
        if (userNotes.isNotBlank()) {
            out.add(
                ExtractedCinemaRule("rule_${refId}_note", refId, p.school, cleanTitle, "ملاحظة المصور", userNotes.trim(), "$baseTags ملاحظة", 95)
            )
        }
        return out
    }

    fun findSimilarReferenceTitle(profile: ReferenceStyleProfile, existing: List<ReferenceFilmItem>): String? {
        for (other in existing) {
            val op = other.profile ?: continue
            if (other.id == profile.refId) continue
            if (abs(op.avgShotLengthSec - profile.avgShotLengthSec) <= 0.7f &&
                abs(op.avgBrightness - profile.avgBrightness) <= 22 &&
                abs(op.warmthBias - profile.warmthBias) <= 10f &&
                op.recommendedStyleId == profile.recommendedStyleId
            ) return other.cleanTitleAr
        }
        return null
    }

    // -------------------------------------------------------------------------
    // Pro 7-Slot Mix Cinematic Styles Preview, Conflict Detection & Optimization
    // -------------------------------------------------------------------------
    fun buildMixPreview(
        base: ProjectSettings,
        mix: StyleMixConfig,
        allRefs: List<ReferenceFilmItem>,
        applyAiOptimize: Boolean = false
    ): Pair<ProjectSettings, MixPreviewSummary> {
        val byId = allRefs.filter { it.profile != null }.associateBy { it.id }
        val colorP = byId[mix.colorRefId]?.profile
        val transP = byId[mix.transitionRefId]?.profile
        val pacingP = byId[mix.pacingRefId]?.profile
        val storyP = byId[mix.storyRefId]?.profile
        val audioP = byId[mix.audioRefId]?.profile
        val motionP = byId[mix.motionRefId]?.profile
        val fxP = byId[mix.fxRefId]?.profile

        var style = if (colorP != null && mix.colorWeight > 0.05f) CinematicStyle.fromId(colorP.recommendedStyleId) else base.style
        var pacing = if (pacingP != null && mix.pacingWeight > 0.05f) EditPacing.entries.firstOrNull { it.id == pacingP.pacingId } ?: base.pacing else base.pacing
        var transInt = if (transP != null && mix.transitionWeight > 0.05f) {
            val d = transP.transitionDensity * mix.transitionWeight
            when { d <= 0.08f -> TransitionIntensity.NONE; d <= 0.24f -> TransitionIntensity.LIGHT; d <= 0.44f -> TransitionIntensity.MEDIUM; else -> TransitionIntensity.STRONG }
        } else base.transitionIntensity
        var musicTrack = if (audioP != null && mix.audioWeight > 0.05f) {
            when {
                audioP.estimatedBpm >= 118 -> BuiltinMusicTrack.ADVENTURE_DRIVE
                audioP.school == CinemaSchool.WEDDING -> BuiltinMusicTrack.WEDDING_ROMANCE
                audioP.school == CinemaSchool.NATURE || audioP.school == CinemaSchool.TRAVEL -> BuiltinMusicTrack.NATURE_SERENE
                audioP.estimatedBpm <= 82 -> BuiltinMusicTrack.GOLDEN_DRAMA
                else -> BuiltinMusicTrack.EPIC_HORIZON
            }
        } else base.musicTrack
        var zoom = if (motionP != null && mix.motionWeight > 0.05f) (motionP.zoomTendency * mix.motionWeight * 1.4f).coerceIn(0f, 0.78f) else base.zoomIntensity
        var halation = if (fxP != null && mix.fxWeight > 0.05f) (0.12f + mix.fxWeight * 0.22f).coerceIn(0f, 0.36f) else base.shaderFx.halationAmount
        var bloom = if (fxP != null && mix.fxWeight > 0.05f) (0.10f + mix.fxWeight * 0.18f).coerceIn(0f, 0.32f) else base.shaderFx.bloomAmount
        var bars = base.enableCinemaBars || (storyP != null && (storyP.school == CinemaSchool.HOLLYWOOD || storyP.school == CinemaSchool.LUXURY))
        var smartHook = if (storyP != null && mix.storyWeight > 0.05f) storyP.hookStrength >= 80 else base.smartHook

        // Detect real artistic conflicts between chosen references!
        val conflicts = mutableListOf<MixConflictNote>()
        if (storyP?.school == CinemaSchool.WEDDING && pacing == EditPacing.DYNAMIC) {
            conflicts.add(
                MixConflictNote(
                    "conflict",
                    "تعارض: قصة أعراس هادئة مع إيقاع مونتاج سريع جدًا.",
                    "ننصح بموازنة الإيقاع إلى «سينمائي متوازن» للحفاظ على المشاعر."
                )
            )
            if (applyAiOptimize) pacing = EditPacing.BALANCED
        }
        if (pacingP?.school == CinemaSchool.DOCUMENTARY && (transInt == TransitionIntensity.STRONG)) {
            conflicts.add(
                MixConflictNote(
                    "conflict",
                    "تعارض: إيقاع وثائقي واقعي مع كثافة انتقالات قوية.",
                    "الأسلوب الوثائقي يبرز بالقطع المباشر أو انتقالات خفيفة فقط."
                )
            )
            if (applyAiOptimize) transInt = TransitionIntensity.LIGHT
        }
        if (colorP != null && audioP != null && colorP.recommendedStyleId == CinematicStyle.MOODY_CINEMATIC.id && audioP.estimatedBpm >= 120) {
            conflicts.add(
                MixConflictNote(
                    "conflict",
                    "تباين حاد: ألوان درامية داكنة مع موسيقى سريعة جدًا (${audioP.estimatedBpm} BPM).",
                    "للتناسق، نوصي بطابع «ليل المدينة» أو تهدئة الموسيقى."
                )
            )
            if (applyAiOptimize) style = CinematicStyle.URBAN_NIGHT
        }
        if (fxP != null && mix.fxWeight > 0.78f && storyP?.school == CinemaSchool.WEDDING) {
            conflicts.add(
                MixConflictNote(
                    "tip",
                    "تنبيه: المؤثرات القوية قد تقلل نقاء البشرة في الأعراس.",
                    "تخفيف Halation وBloom إلى مستوى راقٍ وناعم."
                )
            )
            if (applyAiOptimize) { halation = 0.16f; bloom = 0.14f }
        }
        if (conflicts.isEmpty()) {
            conflicts.add(MixConflictNote("ok", "تجانس سينمائي ممتاز بين الاختيارات الحالية.", "لا توجد تعارضات فنية ظاهرة."))
        }

        val blendedAvgShot = if (pacingP != null && mix.pacingWeight > 0.05f) {
            (pacingP.avgShotLengthSec * mix.pacingWeight + base.pacing.minClipSec * (1f - mix.pacingWeight)).coerceIn(1.3f, 7.2f)
        } else 0f
        val blendedTransDensity = if (transP != null && mix.transitionWeight > 0.05f) {
            (transP.transitionDensity * mix.transitionWeight).coerceIn(0f, 0.80f)
        } else -1f
        val blendedPrefTrans = if (transP != null && mix.transitionWeight > 0.05f) transP.preferredTransitionId else null
        val blendedZoom = if (motionP != null && mix.motionWeight > 0.05f) zoom else -1f
        val activeMixLabel = buildList {
            colorP?.let { add("لون:${it.school.shortLabelAr}") }
            transP?.let { add("انتقال:${it.school.shortLabelAr}") }
            pacingP?.let { add("إيقاع:${it.school.shortLabelAr}") }
            storyP?.let { add("قصة:${it.school.shortLabelAr}") }
            audioP?.let { add("صوت:${it.school.shortLabelAr}") }
            motionP?.let { add("حركة:${it.school.shortLabelAr}") }
            fxP?.let { add("مؤثرات:${it.school.shortLabelAr}") }
        }.joinToString(" + ").ifBlank { "دمج مخصص" }

        val updatedSettings = base.copy(
            enableHollywoodEngine = true,
            style = style,
            lutStrength = if (colorP != null) mix.colorWeight.coerceIn(0.25f, 1.0f) else base.lutStrength,
            pacing = pacing,
            transitionIntensity = transInt,
            enableTransitions = transInt != TransitionIntensity.NONE,
            musicTrack = musicTrack,
            musicExplicitlyPinned = false,
            zoomIntensity = zoom,
            enableCameraMotion = zoom > 0.04f,
            enableCinemaBars = bars,
            smartHook = smartHook,
            enableColorGrading = true,
            shaderFx = base.shaderFx.copy(halationAmount = halation, bloomAmount = bloom),
            activeDnaLabel = "دمج الأساليب: $activeMixLabel",
            activeMixStyleSummary = activeMixLabel,
            activeMixAvgShotSec = blendedAvgShot,
            activeMixTransitionDensity = blendedTransDensity,
            activeMixPreferredTransId = blendedPrefTrans,
            activeMixZoomTendency = blendedZoom,
            activeMixMusicId = if (audioP != null && mix.audioWeight > 0.05f) musicTrack.id else null,
            activeMixSilenceBreath = audioP?.usesSilenceBreath ?: storyP?.usesSilenceBreath ?: false
        )
        val summary = "الأسلوب المدمج: ${style.labelAr} • ${pacing.labelAr} • انتقالات: ${transInt.labelAr} • موسيقى: ${musicTrack.labelAr} • زوم ${(zoom * 100).toInt()}%"
        return updatedSettings to MixPreviewSummary(style, pacing, transInt, musicTrack, zoom, halation, bloom, bars, smartHook, conflicts, summary)
    }
}
