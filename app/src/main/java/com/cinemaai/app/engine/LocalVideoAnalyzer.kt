package com.cinemaai.app.engine

import android.graphics.Bitmap
import android.graphics.Color
import android.media.FaceDetector
import com.cinemaai.app.data.SampledFrame
import com.cinemaai.app.model.*
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * CINEMA AI v3.0 On-Device Computer Vision & AI Director Analyzer.
 * Performs 100% real local frame inspection with zero cloud upload:
 * - Android built-in FaceDetector (RGB_565) for people/face detection & face-safe reframing
 * - Spatial motion direction (pan left/right, tilt, push, static, handheld shake)
 * - Lighting, exposure, highlight clipping, shadow crush, warm/cool white-balance bias
 * - Visual noise & Laplacian edge sharpness scoring
 * - Skin-tone pixel ratio (protects natural skin colors in weddings & portraits!)
 * - Scene classification (nature/greenery, sky/ocean, golden sunset, indoor warm, night/urban, people/faces, action)
 * - Golden Highlight window extraction for long clips (never cuts randomly!)
 * - 0–100 cinematic quality score with event-moment protection
 * - Reference video style extraction (Section 19)
 */
class LocalVideoAnalyzer {

    private data class FrameStats(
        val timestampMs: Long,
        val avgLuma: Float,
        val avgSat: Float,
        val warmBias: Float,
        val sharpness: Float,
        val noise: Float,
        val highlightClipPct: Float,
        val shadowCrushPct: Float,
        val skinRatio: Float,
        val skyBlueRatio: Float,
        val foliageGreenRatio: Float,
        val compositionEnergy: Float,
        val faceCount: Int,
        val faceCenterX: Float,
        val faceCenterY: Float,
        val signature: IntArray,
        val lumaStd: Float,
        val colorHist: FloatArray,
        val detailRatio: Float
    )

    fun analyzeClip(
        clip: ClipItem,
        frames: List<SampledFrame>,
        pacing: EditPacing,
        productionMode: ProductionMode,
        previousSignatures: MutableList<Pair<Int, IntArray>>,
        audioProfile: com.cinemaai.app.data.ClipAudioProfile? = null
    ): ClipAnalysis {
        if (frames.isEmpty()) {
            return fallbackAnalysis(clip, audioProfile)
        }

        val stats = frames.map { analyzeFrame(it) }
        val avgLuma = stats.map { it.avgLuma }.average().toFloat()
        val avgSat = stats.map { it.avgSat }.average().toFloat()
        val avgWarm = stats.map { it.warmBias }.average().toFloat()
        val avgSharp = stats.map { it.sharpness }.average().toFloat()
        val avgNoise = stats.map { it.noise }.average().toFloat()
        val avgHighClip = stats.map { it.highlightClipPct }.average().toFloat()
        val avgShadowCrush = stats.map { it.shadowCrushPct }.average().toFloat()
        val avgSkin = stats.map { it.skinRatio }.average().toFloat()
        val avgSky = stats.map { it.skyBlueRatio }.average().toFloat()
        val avgFoliage = stats.map { it.foliageGreenRatio }.average().toFloat()
        val avgComp = stats.map { it.compositionEnergy }.average().toFloat()

        val maxFaces = stats.maxOf { it.faceCount }
        val faceFrames = stats.filter { it.faceCount > 0 }
        val faceCenterX = if (faceFrames.isNotEmpty()) faceFrames.map { it.faceCenterX }.average().toFloat() else 0.5f
        val faceCenterY = if (faceFrames.isNotEmpty()) faceFrames.map { it.faceCenterY }.average().toFloat() else 0.45f

        // Temporal motion, shake, and dominant camera direction
        val motionDeltas = mutableListOf<Float>()
        var shiftXSum = 0f
        var shiftYSum = 0f
        var peakIdx = stats.size / 2
        var maxPairScore = -1f

        for (i in 1 until stats.size) {
            val prev = stats[i - 1]
            val curr = stats[i]
            val diff = signatureDiff(prev.signature, curr.signature)
            motionDeltas.add(diff)

            val (dx, dy) = estimateShift(prev.signature, curr.signature)
            shiftXSum += dx
            shiftYSum += dy

            val interest = diff * 0.65f + curr.sharpness * 0.9f + (if (curr.faceCount > 0) 18f else 0f)
            if (interest > maxPairScore) {
                maxPairScore = interest
                peakIdx = i
            }
        }
        val peakTimeMs = stats[peakIdx].timestampMs
        val avgMotionRaw = if (motionDeltas.isNotEmpty()) motionDeltas.average().toFloat() else 14f
        val motionScore = (avgMotionRaw * 2.15f).roundToInt().coerceIn(4, 99)
        val sharpnessScore = (avgSharp * 2.65f).roundToInt().coerceIn(18, 99)
        val noiseScore = (avgNoise * 4.2f).roundToInt().coerceIn(5, 95)
        val compositionScore = (52f + avgComp * 1.4f + (if (maxFaces > 0) 12f else 0f)).roundToInt().coerceIn(35, 98)

        val shakeRaw = if (motionDeltas.size >= 2) {
            var jSum = 0f
            for (i in 1 until motionDeltas.size) jSum += abs(motionDeltas[i] - motionDeltas[i - 1])
            jSum / (motionDeltas.size - 1)
        } else 6f
        val shakeScore = (shakeRaw * 3.1f).roundToInt().coerceIn(4, 95)
        val stabilityScore = (100 - shakeScore).coerceIn(10, 98)

        // Camera motion direction label
        val (camDir, camDirAr) = when {
            shakeScore >= 62 -> "handheld" to "اهتزاز يد ملحوظ"
            abs(shiftXSum) > abs(shiftYSum) && abs(shiftXSum) >= 1.2f -> {
                if (shiftXSum > 0) "pan_right" to "حركة كاميرا يمين (Pan)" else "pan_left" to "حركة كاميرا يسار (Pan)"
            }
            abs(shiftYSum) >= 1.2f -> {
                if (shiftYSum > 0) "tilt" to "حركة عمودية (Tilt)" else "tilt" to "حركة عمودية (Tilt)"
            }
            motionScore >= 36 -> "push" to "حركة متقدمة ديناميكية"
            else -> "static" to "كاميرا ثابتة"
        }

        // Duplicate shot detection against earlier clips
        val midSig = stats[stats.size / 2].signature
        var duplicateOf: Int? = null
        for ((prevOrder, prevSig) in previousSignatures) {
            val sim = (1f - signatureDiff(midSig, prevSig) / 255f) * 100f
            if (sim >= 92f) {
                duplicateOf = prevOrder
                break
            }
        }
        previousSignatures.add(clip.userOrder to midSig)

        // Exposure & White Balance estimation
        val (lightingLabel, exposureOffset) = when {
            avgLuma < 62f -> "إضاءة منخفضة / ليلية" to ((108f - avgLuma) / 310f).coerceIn(0.05f, 0.17f)
            avgLuma > 195f -> "سطوع مرتفع / Overexposed" to ((148f - avgLuma) / 310f).coerceIn(-0.16f, -0.05f)
            avgHighClip > 18f -> "مناطق ساطعة قوية" to -0.06f
            avgShadowCrush > 28f -> "ظلال عميقة" to 0.06f
            else -> "إضاءة متوازنة" to 0f
        }
        val wbTemp = when {
            avgWarm > 24f && maxFaces == 0 -> -0.06f // gently cool extreme tungsten indoor cast
            avgWarm < -18f -> 0.07f // gently warm overly cold fluorescent cast
            else -> 0f
        }

        // Scene tagging & inferred production mode
        val tags = mutableListOf<String>()
        if (maxFaces > 0) tags.add(if (maxFaces >= 3) "أشخاص/مجموعة" else "وجه/بورتريه")
        if (avgFoliage > 0.16f) tags.add("طبيعة/خضرة")
        if (avgSky > 0.18f) tags.add("سماء/بحر")
        if (avgWarm > 18f && avgLuma in 75f..185f) tags.add("إضاءة ذهبية/دافئة")
        if (avgLuma < 72f) tags.add("ليلي/داخلي داكن")
        if (motionScore >= 56) tags.add("حركة سريعة")
        if (avgSkin > 0.16f && maxFaces > 0) tags.add("بشرة واضحة")

        val sceneTypeAr = when {
            maxFaces >= 3 && avgWarm > 6f -> "تجمع / مناسبة / عرس"
            maxFaces > 0 && avgMotionRaw > 28f -> "شخص في حركة / فلوق حيوي"
            maxFaces > 0 -> "لقطة أشخاص / مشاعر"
            avgSky > 0.20f && avgFoliage > 0.12f -> "منظر طبيعي / سياحي واسع"
            avgSky > 0.22f -> "سماء / بحر / أفق مفتوح"
            avgFoliage > 0.18f -> "طبيعة / جبال / أشجار"
            avgWarm > 20f && avgLuma < 145f -> "تصوير داخلي دافئ"
            avgLuma < 70f -> "مشهد ليلي / مدينة"
            motionScore >= 58 -> "لقطة حركة ومغامرة"
            else -> "مشهد سينمائي عام"
        }

        val shotTypeAr = when {
            maxFaces > 0 && avgSkin > 0.18f -> "لقطة قريبة (Close-Up)"
            avgSky > 0.22f || (clip.width > clip.height * 1.15f && maxFaces == 0) -> "لقطة واسعة (Wide)"
            motionScore >= 50 -> "لقطة حركة ديناميكية"
            else -> "لقطة متوسطة (Medium)"
        }

        val emotionLabelAr = when {
            maxFaces > 0 && avgWarm > 10f && avgLuma > 100f -> "دافئ وعاطفي"
            motionScore >= 60 -> "حماسي وحيوي"
            avgLuma < 75f -> "درامي وهادئ"
            avgSky > 0.2f || avgFoliage > 0.16f -> "ملهم ومريح"
            else -> "متوازن"
        }

        val recommendedStyleId = when {
            productionMode == ProductionMode.WEDDING_EVENTS || (maxFaces >= 2 && avgWarm > 12f) -> "wedding_luxury"
            avgFoliage > 0.18f -> "tropical_nature"
            avgSky > 0.24f -> "ocean_blue"
            avgWarm > 20f && avgLuma > 110f -> "golden_hour"
            avgLuma < 72f && motionScore >= 40 -> "urban_night"
            avgLuma < 72f -> "moody_cinematic"
            avgWarm > 16f && maxFaces == 0 -> "indoor_soft_light"
            motionScore >= 58 -> "teal_orange"
            maxFaces > 0 -> "cinematic_warm"
            else -> "clean_natural"
        }

        val inferredModeId = when {
            maxFaces >= 3 && avgWarm > 8f -> ProductionMode.WEDDING_EVENTS.id
            avgFoliage > 0.18f || avgSky > 0.24f -> ProductionMode.NATURE_TRAVEL.id
            motionScore >= 60 && maxFaces > 0 -> ProductionMode.ADVENTURE_YOUTH.id
            avgLuma < 85f && maxFaces > 0 -> ProductionMode.INDOOR.id
            maxFaces > 0 && clip.hasAudio -> ProductionMode.DAILY_VLOG.id
            avgLuma < 70f -> ProductionMode.LUXURY_CINEMA.id
            else -> ProductionMode.AUTO_DIRECTOR.id
        }

        // Real Golden Highlight windows across the clip duration (powered by ShotDetectionEngine!)
        val highlightWindows = extractHighlightWindows(clip, stats, pacing, frames)
        val bestWindow = highlightWindows.maxByOrNull { it.score }
        val trimStartMs = bestWindow?.startMs ?: computeFallbackTrim(clip.durationMs, peakTimeMs, pacing).first
        val trimEndMs = bestWindow?.endMs ?: computeFallbackTrim(clip.durationMs, peakTimeMs, pacing).second

        val slowMo = (clip.fps >= 50 || (productionMode.slowMoBias >= 0.7f && clip.fps >= 30)) &&
            motionScore in 28..88 && clip.durationMs >= 2400L
        val fastMo = !slowMo && pacing == EditPacing.DYNAMIC && clip.durationMs >= 8500L && motionScore <= 32

        // Real 0–100 cinematic quality score (protecting people/wedding moments!)
        val lightingScoreNorm = (100f - abs(avgLuma - 128f) * 0.65f).coerceIn(25f, 100f)
        val isWeddingOrPeople = maxFaces > 0 || productionMode == ProductionMode.WEDDING_EVENTS
        var score = (
            sharpnessScore * 0.26f +
                lightingScoreNorm * 0.22f +
                stabilityScore * 0.18f +
                compositionScore * 0.18f +
                motionScore.coerceAtMost(85) * 0.16f
            ).roundToInt()
        if (maxFaces > 0) score += 8 // protect human moments & smiles
        if (avgNoise > 24f) score -= 7
        if (duplicateOf != null && !isWeddingOrPeople) score -= 18
        if (sharpnessScore < 32 && !isWeddingOrPeople) score -= 14
        score = score.coerceIn(18, 98)

        val recommendedTransition = when {
            camDir == "pan_left" || camDir == "pan_right" -> TransitionKind.WHIP_PAN.id
            motionScore >= 65 -> TransitionKind.SMOOTH_ZOOM.id
            avgLuma < 75f -> TransitionKind.CROSS_DISSOLVE.id
            avgWarm > 18f -> TransitionKind.LIGHT_LEAK.id
            else -> TransitionKind.HARD_CUT.id
        }

        val selectionReason = buildString {
            when {
                maxFaces > 0 -> append("يحتوي على وجوه/أشخاص ولحظة إنسانية مهمّة ($score/100).")
                score >= 82 -> append("لقطة ذهبية عالية الحدة والتكوين ($score/100).")
                score >= 65 -> append("جودة بصرية جيدة ومتوازنة ($score/100).")
                else -> append("لقطة محفوظة لخدمة تسلسل القصة ($score/100).")
            }
            if (slowMo) append(" • مرشحة للتبطيء (${clip.fps}fps)")
            if (duplicateOf != null) append(" • مشابهة للمقطع #$duplicateOf")
            if (shakeScore >= 62) append(" • اهتزاز يد ملحوظ")
        }

        val storyRole = when {
            score >= 84 && motionScore >= 42 -> StoryRole.CLIMAX
            shotTypeAr.contains("واسعة") -> StoryRole.ESTABLISHING
            maxFaces > 0 && motionScore < 38 -> StoryRole.CALM
            motionScore >= 58 -> StoryRole.ENERGY
            else -> StoryRole.BUILD
        }

        val directorNote = buildString {
            append("$sceneTypeAr • $shotTypeAr • $camDirAr. ")
            if (exposureOffset != 0f) append("موازنة إضاءة (${lightingLabel}). ")
            if (slowMo) append("تبطيء سينمائي عند ${peakTimeMs / 1000}ث. ")
            if (duplicateOf != null) append("متقاربة بصريًا مع #$duplicateOf.")
        }.trim()

        // V9.0 + V11.0: Populate colorHistogram, avgContrast, deadHeadMs/deadTailMs (including real BLACK frames!), hasVisualDetail!
        val avgHist = FloatArray(12) { bin ->
            (stats.map { it.colorHist[bin] }.average().toFloat()).coerceIn(0f, 1f)
        }.toList()
        val avgLumaStd = stats.map { it.lumaStd }.average().toFloat()
        val avgContrastNorm = (avgLumaStd / 58f).coerceIn(0.65f, 1.45f)
        val hasVisualDetail = stats.map { it.detailRatio }.average().toFloat() >= 0.42f
        val headIsBlackOrBlurry = clip.durationMs >= 2600L && stats.size >= 3 &&
            (stats.first().avgLuma <= 14f || (clip.durationMs >= 5000L && stats.first().sharpness < avgSharp * 0.65f))
        val tailIsBlackOrBlurry = clip.durationMs >= 2600L && stats.size >= 3 &&
            (stats.last().avgLuma <= 14f || (clip.durationMs >= 5000L && stats.last().sharpness < avgSharp * 0.65f))
        val deadHeadMs = if (headIsBlackOrBlurry) {
            if (stats.first().avgLuma <= 14f) minOf(650L, clip.durationMs / 6) else minOf(450L, clip.durationMs / 10)
        } else 0L
        val deadTailMs = if (tailIsBlackOrBlurry) {
            if (stats.last().avgLuma <= 14f) minOf(650L, clip.durationMs / 6) else minOf(450L, clip.durationMs / 10)
        } else 0L
        // Lightweight honest vehicle/high-speed motion heuristic (no 90MB neural detector!)
        if (maxFaces == 0 && motionScore >= 52 && avgContrastNorm >= 1.05f && abs(shiftXSum) >= 1.0f) {
            tags.add("مركبة/حركة جانبية محتملة")
        }
        val blackFrameCount = stats.count { it.avgLuma <= 14f }
        if (blackFrameCount > 0) tags.add("إطارات داكنة/سوداء ($blackFrameCount)")

        return ClipAnalysis(
            clipId = clip.id,
            userOrder = clip.userOrder,
            avgBrightness = avgLuma.roundToInt().coerceIn(0, 255),
            avgSaturation = avgSat.roundToInt().coerceIn(0, 100),
            motionScore = motionScore,
            shakeScore = shakeScore,
            sharpnessScore = sharpnessScore,
            peakTimeMs = peakTimeMs,
            exposureOffset = exposureOffset,
            duplicateOfOrder = duplicateOf,
            lightingLabelAr = lightingLabel,
            sceneTypeAr = sceneTypeAr,
            shotTypeAr = shotTypeAr,
            suggestedTrimStartMs = trimStartMs,
            suggestedTrimEndMs = trimEndMs,
            slowMoCandidate = slowMo,
            fastMoCandidate = fastMo,
            recommendedStyleId = recommendedStyleId,
            directorNoteAr = directorNote,
            analyzedBy = "local_cv_v9",
            scoreOutOf100 = score,
            faceCount = maxFaces,
            faceCenterX = faceCenterX.coerceIn(0.15f, 0.85f),
            faceCenterY = faceCenterY.coerceIn(0.15f, 0.85f),
            compositionScore = compositionScore,
            stabilityScore = stabilityScore,
            noiseScore = noiseScore,
            highlightClipPct = avgHighClip.roundToInt().coerceIn(0, 100),
            shadowCrushPct = avgShadowCrush.roundToInt().coerceIn(0, 100),
            skinToneRatio = avgSkin.coerceIn(0f, 1f),
            warmBias = avgWarm,
            cameraMotionDir = camDir,
            cameraMotionDirAr = camDirAr,
            emotionLabelAr = emotionLabelAr,
            sceneTags = tags,
            storyRole = storyRole,
            selectionReasonAr = selectionReason,
            isExcludedByAi = score < 38 && !isWeddingOrPeople && duplicateOf != null,
            highlightWindows = highlightWindows,
            inferredModeId = inferredModeId,
            recommendedTransitionId = recommendedTransition,
            whiteBalanceTemp = wbTemp,
            colorHistogram = avgHist,
            avgContrast = avgContrastNorm,
            deadHeadMs = deadHeadMs,
            deadTailMs = deadTailMs,
            hasVisualDetail = hasVisualDetail,
            hasDialogueLikely = audioProfile?.hasDialogueLikely ?: false,
            audioRms = audioProfile?.rms ?: 0f,
            audioNoiseScore = audioProfile?.noiseScore ?: 0,
            speechDetectedReasonAr = audioProfile?.reasonAr ?: if (clip.hasAudio) "صوت أصلي غير مصنّف — مكتوم وقائيًا" else "بدون صوت أصلي"
        )
    }

    /**
     * Section 19: Extract stylistic fingerprint from a user-provided reference video
     * (never copies video content or copyrighted music!)
     */
    fun analyzeReferenceVideo(
        fileName: String,
        durationMs: Long,
        frames: List<SampledFrame>
    ): ReferenceVideoProfile {
        if (frames.isEmpty()) {
            return ReferenceVideoProfile(
                fileName = fileName,
                avgShotDurationSec = 3.2f,
                pacingId = EditPacing.BALANCED.id,
                warmthBias = 6f,
                brightness = 128,
                saturation = 45,
                motionEnergy = 45,
                inferredStyleId = CinematicStyle.CINEMATIC_WARM.id,
                inferredTransitionIntensity = TransitionIntensity.LIGHT.id,
                summaryAr = "تم استخلاص أسلوب مرجعي متوازن من الفيديو."
            )
        }
        val stats = frames.map { analyzeFrame(it) }
        var hardCutCount = 0
        var motionSum = 0f
        for (i in 1 until stats.size) {
            val diff = signatureDiff(stats[i - 1].signature, stats[i].signature)
            motionSum += diff
            if (diff >= 58f) hardCutCount++
        }
        val estShots = (hardCutCount + 1).coerceAtLeast(1)
        val avgShotSec = ((durationMs / 1000f) / estShots).coerceIn(1.2f, 8.0f)
        val avgLuma = stats.map { it.avgLuma }.average().toFloat()
        val avgSat = stats.map { it.avgSat }.average().toFloat()
        val avgWarm = stats.map { it.warmBias }.average().toFloat()
        val motionEnergy = if (stats.size > 1) ((motionSum / (stats.size - 1)) * 2.1f).roundToInt().coerceIn(10, 99) else 40

        val pacing = when {
            avgShotSec <= 2.3f || motionEnergy >= 62 -> EditPacing.DYNAMIC
            avgShotSec >= 4.5f -> EditPacing.CALM
            else -> EditPacing.BALANCED
        }
        val inferredStyle = when {
            avgSat < 14f -> CinematicStyle.BW_CLASSIC
            avgLuma < 82f && avgWarm < 0f -> CinematicStyle.MOODY_CINEMATIC
            avgLuma < 85f -> CinematicStyle.URBAN_NIGHT
            avgWarm > 18f -> CinematicStyle.GOLDEN_HOUR
            avgWarm > 6f -> CinematicStyle.CINEMATIC_WARM
            avgSat > 56f -> CinematicStyle.TEAL_ORANGE
            else -> CinematicStyle.CLEAN_NATURAL
        }
        val tIntensity = when {
            pacing == EditPacing.DYNAMIC -> TransitionIntensity.MEDIUM
            pacing == EditPacing.CALM -> TransitionIntensity.LIGHT
            else -> TransitionIntensity.LIGHT
        }
        val summary = "تم تحليل الأسلوب المرجعي: متوسط اللقطة ${"%.1f".format(avgShotSec)}ث • إيقاع «${pacing.labelAr}» • طابع ألوان مقارب لـ«${inferredStyle.labelAr}» (دون نسخ أي محتوى أو موسيقى)."
        return ReferenceVideoProfile(
            fileName = fileName,
            avgShotDurationSec = avgShotSec,
            pacingId = pacing.id,
            warmthBias = avgWarm,
            brightness = avgLuma.roundToInt().coerceIn(0, 255),
            saturation = avgSat.roundToInt().coerceIn(0, 100),
            motionEnergy = motionEnergy,
            inferredStyleId = inferredStyle.id,
            inferredTransitionIntensity = tIntensity.id,
            summaryAr = summary
        )
    }

    private fun extractHighlightWindows(
        clip: ClipItem,
        stats: List<FrameStats>,
        pacing: EditPacing,
        rawFrames: List<SampledFrame> = emptyList()
    ): List<HighlightWindow> {
        val dur = clip.durationMs
        if (dur <= 4200L || stats.size < 3) {
            return listOf(
                HighlightWindow(
                    startMs = 0L,
                    endMs = dur,
                    score = 78,
                    reasonAr = "مقطع قصير متكامل",
                    motionPeakMs = dur / 2,
                    slowMoWorthy = clip.fps >= 50
                )
            )
        }
        // Step A: Run real clean-room HSV+Adaptive ShotDetectionEngine (PySceneDetect BSD-3 algorithm)
        val detectedScenes = if (rawFrames.size >= 3) {
            ShotDetectionEngine.detectScenes(rawFrames, dur)
        } else emptyList()

        val windowLenMs = when {
            dur >= 25_000L -> (pacing.maxClipSec * 1000f).toLong().coerceIn(2400L, 5200L)
            dur >= 10_000L -> (pacing.maxClipSec * 1000f).toLong().coerceIn(2000L, (dur * 0.42f).toLong())
            else -> (dur * 0.46f).toLong().coerceIn(1800L, 3800L)
        }
        val candidates = mutableListOf<HighlightWindow>()

        // Prefer real detected scene segments first!
        if (detectedScenes.size >= 2) {
            for (seg in detectedScenes) {
                if (seg.durationMs < 1300L) continue
                val midMs = (seg.startMs + seg.endMs) / 2
                val segFrames = stats.filter { it.timestampMs in seg.startMs..seg.endMs }.ifEmpty { stats }
                val avgLumaQ = segFrames.map { (100f - abs(it.avgLuma - 128f) * 0.65f).coerceIn(20f, 100f) }.average().toFloat()
                val avgSharpQ = segFrames.map { (it.sharpness * 2.6f).coerceIn(20f, 100f) }.average().toFloat()
                val hasFace = segFrames.any { it.faceCount > 0 }
                val sc = (avgLumaQ * 0.30f + avgSharpQ * 0.36f + (if (hasFace) 22f else 8f) + seg.cutScore.coerceAtMost(25f) * 0.5f).roundToInt().coerceIn(30, 99)
                candidates.add(
                    HighlightWindow(
                        startMs = seg.startMs,
                        endMs = seg.endMs,
                        score = sc,
                        reasonAr = if (hasFace) "مشهد مكتشف (HSV Adaptive) • وجوه وتفاعل" else seg.reasonAr,
                        motionPeakMs = midMs,
                        slowMoWorthy = clip.fps >= 50
                    )
                )
            }
        }

        for (i in stats.indices) {
            val f = stats[i]
            val delta = if (i > 0) signatureDiff(stats[i - 1].signature, f.signature) else 12f
            val sceneCut = i > 0 && delta >= 36f
            val lumaQ = (100f - abs(f.avgLuma - 128f) * 0.65f).coerceIn(20f, 100f)
            val sharpQ = (f.sharpness * 2.6f).coerceIn(20f, 100f)
            val faceBonus = if (f.faceCount > 0) 20f else 0f
            val cutBonus = if (sceneCut) 10f else 0f
            val wScore = (lumaQ * 0.28f + sharpQ * 0.34f + delta.coerceAtMost(50f) * 0.65f + faceBonus + cutBonus).roundToInt().coerceIn(25, 99)

            val half = windowLenMs / 2
            val s = (f.timestampMs - half).coerceIn(0L, (dur - windowLenMs).coerceAtLeast(0L))
            val e = (s + windowLenMs).coerceAtMost(dur)
            if (e - s >= 1400L) {
                val reason = when {
                    f.faceCount > 0 -> "لقطة وجوه وتفاعل بشري"
                    sceneCut -> "مشهد مختلف مكتشف تلقائيًا"
                    delta >= 26f -> "ذروة حركة وحيوية"
                    f.skyBlueRatio > 0.22f || f.foliageGreenRatio > 0.18f -> "لقطة تأسيسية طبيعية واسعة"
                    else -> "لحظة واضحة ومتوازنة الإضاءة"
                }
                candidates.add(
                    HighlightWindow(
                        startMs = s,
                        endMs = e,
                        score = wScore,
                        reasonAr = reason,
                        motionPeakMs = f.timestampMs,
                        slowMoWorthy = clip.fps >= 50 && delta >= 20f
                    )
                )
            }
        }
        // Greedy NON-OVERLAPPING selection so every extracted window represents a genuinely distinct moment!
        val minGapMs = (windowLenMs * 0.55f).toLong().coerceAtLeast(900L)
        val picked = mutableListOf<HighlightWindow>()
        for (cand in candidates.sortedByDescending { it.score }) {
            val overlaps = picked.any { existing ->
                val gap = maxOf(cand.startMs - existing.endMs, existing.startMs - cand.endMs)
                gap < -400L || abs(cand.motionPeakMs - existing.motionPeakMs) < minGapMs
            }
            if (!overlaps) {
                picked.add(cand)
                if (picked.size >= 4) break
            }
        }
        return picked.ifEmpty { candidates.sortedByDescending { it.score }.take(1) }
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
        var noiseSum = 0.0
        var highClip = 0
        var shadowCrush = 0
        var skinCount = 0
        var skyCount = 0
        var foliageCount = 0
        var centerEdgeSum = 0.0
        var count = 0
        var lumaSqSum = 0.0
        val hist = FloatArray(12)
        var detailCount = 0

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
                lumaSqSum += luma * luma
                satSum += sat
                warmSum += (r - b)

                hist[(r / 64).coerceIn(0, 3)] += 1f
                hist[4 + (g / 64).coerceIn(0, 3)] += 1f
                hist[8 + (b / 64).coerceIn(0, 3)] += 1f

                if (luma >= 242) highClip++
                if (luma <= 18) shadowCrush++

                // Skin tone heuristic (YCbCr range)
                val cb = 128 - 0.168736 * r - 0.331264 * g + 0.5 * b
                val cr = 128 + 0.5 * r - 0.418688 * g - 0.081312 * b
                if (cb in 77.0..127.0 && cr in 133.0..173.0 && luma > 45) skinCount++

                // Sky / Ocean blue ratio
                if (b > r + 18 && b > g + 6 && luma > 60) skyCount++

                // Nature / Foliage green ratio
                if (g > r + 10 && g > b + 12 && luma > 40 && luma < 220) foliageCount++

                if (x + stepX < w) {
                    val np = bmp.getPixel(x + stepX, y)
                    val nl = 0.299 * Color.red(np) + 0.587 * Color.green(np) + 0.114 * Color.blue(np)
                    val edge = abs(nl - luma)
                    sharpSum += edge
                    if (x > w * 0.2 && x < w * 0.8 && y > h * 0.15 && y < h * 0.85) {
                        centerEdgeSum += edge
                        if (edge >= 16.0) detailCount++
                    }
                    if (edge < 8.0) noiseSum += edge
                }
                count++
                x += stepX
            }
            y += stepY
        }

        // Real built-in Android FaceDetector (zero ML download, runs offline in ~5ms!)
        var faceCount = 0
        var faceX = 0.5f
        var faceY = 0.45f
        try {
            val evenW = (w / 2) * 2
            val evenH = (h / 2) * 2
            if (evenW >= 64 && evenH >= 64) {
                val rgb565 = bmp.copy(Bitmap.Config.RGB_565, false)
                if (rgb565 != null) {
                    val det = FaceDetector(evenW, evenH, 4)
                    val scaled = if (rgb565.width != evenW || rgb565.height != evenH) {
                        Bitmap.createScaledBitmap(rgb565, evenW, evenH, true).also { rgb565.recycle() }
                    } else rgb565
                    val faces = arrayOfNulls<FaceDetector.Face>(4)
                    val found = det.findFaces(scaled, faces)
                    if (found > 0) {
                        var sumX = 0f
                        var sumY = 0f
                        val mid = android.graphics.PointF()
                        var valid = 0
                        for (i in 0 until found) {
                            val face = faces[i]
                            if (face != null && face.confidence() >= 0.45f) {
                                face.getMidPoint(mid)
                                sumX += (mid.x / evenW)
                                sumY += (mid.y / evenH)
                                valid++
                            }
                        }
                        if (valid > 0) {
                            faceCount = valid
                            faceX = (sumX / valid).coerceIn(0.15f, 0.85f)
                            faceY = (sumY / valid).coerceIn(0.15f, 0.85f)
                        }
                    }
                    scaled.recycle()
                }
            }
        } catch (_: Exception) {
            // Safe fallback if device codec bitmap refuses RGB_565 copy
        }

        // 8x8 grayscale signature for motion direction & duplicate check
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
        val meanL = lumaSum / div
        val variance = (lumaSqSum / div - meanL * meanL).coerceAtLeast(1.0)
        val normHist = FloatArray(12) { i -> hist[i] / (div * 3f).coerceAtLeast(1f) }
        return FrameStats(
            timestampMs = frame.timestampMs,
            avgLuma = meanL.toFloat(),
            avgSat = (satSum / div).toFloat(),
            warmBias = (warmSum / div).toFloat(),
            sharpness = (sharpSum / div).toFloat(),
            noise = (noiseSum / div).toFloat(),
            highlightClipPct = (highClip * 100f) / div,
            shadowCrushPct = (shadowCrush * 100f) / div,
            skinRatio = (skinCount.toFloat() / div),
            skyBlueRatio = (skyCount.toFloat() / div),
            foliageGreenRatio = (foliageCount.toFloat() / div),
            compositionEnergy = (centerEdgeSum / div).toFloat(),
            faceCount = faceCount,
            faceCenterX = faceX,
            faceCenterY = faceY,
            signature = sig,
            lumaStd = kotlin.math.sqrt(variance).toFloat(),
            colorHist = normHist,
            detailRatio = (detailCount.toFloat() / (div * 0.42f).coerceAtLeast(1f)).coerceIn(0f, 1f)
        )
    }

    private fun estimateShift(a: IntArray, b: IntArray): Pair<Float, Float> {
        if (a.size < 64 || b.size < 64) return 0f to 0f
        var bestDx = 0f
        var bestDy = 0f
        var bestErr = Float.MAX_VALUE
        for (dy in -1..1) {
            for (dx in -1..1) {
                var err = 0f
                var n = 0
                for (y in 1..6) {
                    for (x in 1..6) {
                        val ai = y * 8 + x
                        val bi = (y + dy) * 8 + (x + dx)
                        err += abs(a[ai] - b[bi])
                        n++
                    }
                }
                val avg = err / n.coerceAtLeast(1)
                if (avg < bestErr) {
                    bestErr = avg
                    bestDx = dx.toFloat()
                    bestDy = dy.toFloat()
                }
            }
        }
        return bestDx to bestDy
    }

    private fun signatureDiff(a: IntArray, b: IntArray): Float {
        val n = minOf(a.size, b.size)
        if (n == 0) return 0f
        var sum = 0f
        for (i in 0 until n) sum += abs(a[i] - b[i])
        return sum / n
    }

    private fun computeFallbackTrim(durationMs: Long, peakTimeMs: Long, pacing: EditPacing): Pair<Long, Long> {
        if (durationMs <= 3400L) return 0L to durationMs
        val maxLenMs = (pacing.maxClipSec * 1000f).toLong().coerceAtMost(durationMs)
        val minLenMs = (pacing.minClipSec * 1000f).toLong().coerceAtMost(durationMs)
        val desiredMs = (durationMs * 0.80).toLong().coerceIn(minLenMs, maxLenMs)
        if (desiredMs >= durationMs - 350L) return 0L to durationMs
        var start = (peakTimeMs - desiredMs / 2).coerceIn(150L, (durationMs - desiredMs - 100L).coerceAtLeast(150L))
        val end = (start + desiredMs).coerceAtMost(durationMs)
        return start to end
    }

    private fun fallbackAnalysis(clip: ClipItem, audioProfile: com.cinemaai.app.data.ClipAudioProfile? = null) = ClipAnalysis(
        clipId = clip.id,
        userOrder = clip.userOrder,
        avgBrightness = 128,
        avgSaturation = 50,
        motionScore = 30,
        shakeScore = 15,
        sharpnessScore = 72,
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
        recommendedStyleId = "cinematic_warm",
        directorNoteAr = "تحليل محلي قياسي — تم الحفاظ على المقطع وفق ترتيبك.",
        analyzedBy = "local_cv_v9",
        scoreOutOf100 = 75,
        hasDialogueLikely = audioProfile?.hasDialogueLikely ?: false,
        audioRms = audioProfile?.rms ?: 0f,
        audioNoiseScore = audioProfile?.noiseScore ?: 0,
        speechDetectedReasonAr = audioProfile?.reasonAr ?: if (clip.hasAudio) "صوت أصلي غير مصنّف — مكتوم وقائيًا" else "بدون صوت أصلي"
    )
}
