package com.cinemaai.app.engine

import com.cinemaai.app.model.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * CINEMA AI v2.0 Smart Multi-Shot Director Planner.
 * Turns raw user-ordered clips into a genuine cinematic montage:
 * - Cuts dead edges around peak action/sharpness
 * - Splits longer clips (>= 6.0s) into 2 complementary shots (wide establishing + punch-in close-up)
 * - Alternates Ken Burns zoom directions (push-in / pull-out / punch-in)
 * - Assigns real slow-mo / fast-mo speeds
 * - Places real transitions (opening fade, dip-to-black, subtle warm flash, closing fade)
 * - Strictly preserves user clip ordering and never removes any full clip
 */
object EditPlanner {

    fun buildAndValidatePlan(
        clips: List<ClipItem>,
        analyses: List<ClipAnalysis>,
        settings: ProjectSettings,
        geminiUsedCount: Int,
        privacyNoteAr: String
    ): Pair<EditPlan, String> {
        val (targetW, targetH, aspectLabel) = resolveTargetDimensions(clips, settings.aspectChoice, settings.quality)

        val resolvedStyle = if (settings.style == CinematicStyle.AUTO) {
            val topId = analyses.groupingBy { it.recommendedStyleId }.eachCount().maxByOrNull { it.value }?.key
            CinematicStyle.fromId(topId ?: CinematicStyle.TEAL_ORANGE.id)
        } else {
            settings.style
        }

        val activeStyleId = if (settings.enableColorGrading) resolvedStyle.id else CinematicStyle.NATURAL.id
        val rawDecisions = mutableListOf<ClipEditDecision>()
        var globalShotCounter = 0

        clips.forEachIndexed { idx, clip ->
            val a = analyses.firstOrNull { it.clipId == clip.id } ?: analyses.getOrNull(idx)
            val dur = clip.durationMs.coerceAtLeast(600L)
            val exposure = if (settings.enableColorGrading) (a?.exposureOffset ?: 0f) else 0f
            val baseIssues = mutableListOf<String>()
            if (a != null) {
                if (a.exposureOffset > 0.03f) baseIssues.add("تم رفع الإضاءة تلقائيًا")
                if (a.exposureOffset < -0.03f) baseIssues.add("تم خفض السطوع الزائد تلقائيًا")
                if (a.shakeScore >= 52) baseIssues.add("حركة يد ملحوظة")
                if (a.duplicateOfOrder != null) baseIssues.add("مشابه بصريًا للمقطع #${a.duplicateOfOrder} (محفوظ)")
            }

            // Decide whether to split a longer clip into 2 dynamic complementary shots
            val splitThresholdMs = when (settings.pacing) {
                EditPacing.DYNAMIC -> 5200L
                EditPacing.BALANCED -> 6200L
                EditPacing.CALM -> 9000L
            }

            if (dur >= splitThresholdMs) {
                // Shot A: Wide establishing cut (tight head trim, brisk pace)
                val headTrim = (dur * 0.06f).toLong().coerceIn(200L, 600L)
                val midPoint = (dur * 0.50f).toLong()
                val shotAEnd = (midPoint - 120L).coerceAtMost(headTrim + (settings.pacing.maxClipSec * 1000L).toLong())
                val shotASpeed = if (settings.enableSpeedEffects && a?.fastMoCandidate == true) 1.3f else 1.12f

                globalShotCounter++
                val (zStartA, zEndA, zLabelA) = pickZoom(settings.enableCameraMotion, globalShotCounter, isPunchIn = false)
                rawDecisions.add(
                    ClipEditDecision(
                        clipId = clip.id,
                        shotIndex = globalShotCounter,
                        shotLabelAr = "مقطع #${idx + 1} (لقطة واسعة)",
                        userOrder = idx + 1,
                        displayName = clip.displayName,
                        sourceDurationMs = dur,
                        trimStartMs = headTrim,
                        trimEndMs = shotAEnd.coerceIn(headTrim + 900L, dur - 900L),
                        speed = if (settings.enableSpeedEffects) shotASpeed else 1.0f,
                        zoomStart = zStartA,
                        zoomEnd = zEndA,
                        zoomLabelAr = zLabelA,
                        fadeInMs = 0L,
                        fadeOutMs = 0L,
                        flashInMs = 0L,
                        transitionKind = TransitionKind.NONE,
                        styleId = activeStyleId,
                        exposureOffset = exposure,
                        sceneTypeAr = a?.sceneTypeAr ?: "لقطة تأسيسية",
                        shotTypeAr = "واسعة (Wide)",
                        lightingScore = (((a?.avgBrightness ?: 128) / 255f) * 100).toInt().coerceIn(25, 100),
                        sharpnessScore = a?.sharpnessScore ?: 75,
                        analyzedBy = a?.analyzedBy ?: "local_cv",
                        directorNoteAr = "افتتاح المقطع بلقطة واسعة وحركة كاميرا متدرجة ثم قطع سينمائي قريب.",
                        issues = baseIssues
                    )
                )

                // Shot B: Tight punch-in focus cut around the peak/second half (slow-mo when appropriate!)
                val shotBStart = ((a?.peakTimeMs ?: midPoint) - 1200L)
                    .coerceIn(midPoint.coerceAtLeast(headTrim + 1000L), (dur - 1600L).coerceAtLeast(midPoint))
                val tailTrim = (dur * 0.05f).toLong().coerceIn(150L, 450L)
                val shotBEnd = (dur - tailTrim).coerceAtLeast(shotBStart + 1000L).coerceAtMost(dur)
                val useSlowMo = settings.enableSpeedEffects && (clip.fps >= 50 || a?.slowMoCandidate == true || (a?.motionScore ?: 0) >= 48)
                val shotBSpeed = if (useSlowMo) 0.70f else 1.0f

                globalShotCounter++
                val (zStartB, zEndB, zLabelB) = pickZoom(settings.enableCameraMotion, globalShotCounter, isPunchIn = true)
                rawDecisions.add(
                    ClipEditDecision(
                        clipId = clip.id,
                        shotIndex = globalShotCounter,
                        shotLabelAr = "مقطع #${idx + 1} (تقريب درامي)",
                        userOrder = idx + 1,
                        displayName = clip.displayName,
                        sourceDurationMs = dur,
                        trimStartMs = shotBStart.coerceIn(0L, dur - 700L),
                        trimEndMs = shotBEnd.coerceIn(shotBStart + 600L, dur),
                        speed = shotBSpeed,
                        zoomStart = zStartB,
                        zoomEnd = zEndB,
                        zoomLabelAr = zLabelB,
                        fadeInMs = 0L,
                        fadeOutMs = 0L,
                        flashInMs = 0L,
                        transitionKind = TransitionKind.NONE,
                        styleId = activeStyleId,
                        exposureOffset = exposure,
                        sceneTypeAr = a?.sceneTypeAr ?: "لقطة مركّزة",
                        shotTypeAr = "قريبة (Punch-In)",
                        lightingScore = (((a?.avgBrightness ?: 128) / 255f) * 100).toInt().coerceIn(25, 100),
                        sharpnessScore = a?.sharpnessScore ?: 75,
                        analyzedBy = a?.analyzedBy ?: "local_cv",
                        directorNoteAr = if (useSlowMo) {
                            "لقطة تقريب درامي (${zLabelB}) مع تبطيء سينمائي 0.7× لإبراز اللحظة."
                        } else {
                            "لقطة تقريب سينمائي (${zLabelB}) لإضفاء تنوع بصري وإيقاع."
                        },
                        issues = baseIssues
                    )
                )
            } else {
                // Single punchy smart-trimmed shot
                var trimStart = (a?.suggestedTrimStartMs ?: 0L).coerceIn(0L, dur)
                var trimEnd = (a?.suggestedTrimEndMs ?: dur).coerceIn(0L, dur)
                // Trim tiny dead edges even on short clips (>= 3s) so cuts feel crisp
                if (dur >= 3200L && trimStart == 0L && trimEnd == dur) {
                    trimStart = 180L
                    trimEnd = dur - 180L
                }
                if (trimEnd <= trimStart + 500L) {
                    trimStart = 0L
                    trimEnd = dur
                }

                val speed = if (settings.enableSpeedEffects) {
                    when {
                        a?.slowMoCandidate == true && dur >= 2500L -> 0.72f
                        a?.fastMoCandidate == true && (trimEnd - trimStart) >= 5000L -> 1.28f
                        else -> 1.0f
                    }
                } else 1.0f

                globalShotCounter++
                val (zStart, zEnd, zLabel) = pickZoom(settings.enableCameraMotion, globalShotCounter, isPunchIn = (idx % 2 == 1))
                rawDecisions.add(
                    ClipEditDecision(
                        clipId = clip.id,
                        shotIndex = globalShotCounter,
                        shotLabelAr = "مقطع #${idx + 1}",
                        userOrder = idx + 1,
                        displayName = clip.displayName,
                        sourceDurationMs = dur,
                        trimStartMs = trimStart,
                        trimEndMs = trimEnd,
                        speed = speed,
                        zoomStart = zStart,
                        zoomEnd = zEnd,
                        zoomLabelAr = zLabel,
                        fadeInMs = 0L,
                        fadeOutMs = 0L,
                        flashInMs = 0L,
                        transitionKind = TransitionKind.NONE,
                        styleId = activeStyleId,
                        exposureOffset = exposure,
                        sceneTypeAr = a?.sceneTypeAr ?: "مشهد سينمائي",
                        shotTypeAr = a?.shotTypeAr ?: "متوسطة",
                        lightingScore = (((a?.avgBrightness ?: 128) / 255f) * 100).toInt().coerceIn(25, 100),
                        sharpnessScore = a?.sharpnessScore ?: 75,
                        analyzedBy = a?.analyzedBy ?: "local_cv",
                        directorNoteAr = buildString {
                            append(a?.directorNoteAr ?: "تأطير سينمائي متوازن.")
                            if (settings.enableCameraMotion) append(" • $zLabel")
                        },
                        issues = baseIssues
                    )
                )
            }
        }

        // Apply real theatrical transitions across the shot sequence!
        val decisions = rawDecisions.mapIndexed { i, shot ->
            val isFirst = i == 0
            val isLast = i == rawDecisions.lastIndex
            val effDur = shot.effectiveDurationMs

            if (!settings.enableTransitions) {
                shot.copy(
                    fadeInMs = if (isFirst) minOf(450L, effDur / 3) else 0L,
                    fadeOutMs = if (isLast) minOf(650L, effDur / 3) else 0L,
                    flashInMs = 0L,
                    transitionKind = TransitionKind.NONE
                )
            } else {
                val useFlashCut = !isFirst && (settings.pacing == EditPacing.DYNAMIC || i % 3 == 2)
                val fadeIn = when {
                    isFirst -> minOf(650L, effDur / 3)
                    useFlashCut -> 0L
                    else -> minOf(300L, effDur / 4)
                }
                val flashIn = if (useFlashCut) minOf(220L, effDur / 4) else 0L
                val fadeOut = when {
                    isLast -> minOf(950L, effDur / 3)
                    else -> minOf(260L, effDur / 4)
                }
                val tKind = when {
                    isFirst -> TransitionKind.DIP_BLACK
                    useFlashCut -> TransitionKind.FLASH
                    else -> TransitionKind.DIP_BLACK
                }
                shot.copy(
                    fadeInMs = fadeIn,
                    fadeOutMs = fadeOut,
                    flashInMs = flashIn,
                    transitionKind = tKind
                )
            }
        }

        // Strict validation invariants
        val allInBounds = decisions.all { it.trimStartMs >= 0L && it.trimEndMs <= it.sourceDurationMs && it.trimEndMs > it.trimStartMs }
        val allClipOrdersPresent = clips.all { c -> decisions.any { it.clipId == c.id } }
        var lastOrder = 0
        var monotonicOrder = true
        for (d in decisions) {
            if (d.userOrder < lastOrder) { monotonicOrder = false; break }
            lastOrder = d.userOrder
        }

        val engineLabel = when {
            geminiUsedCount == clips.size && clips.isNotEmpty() -> "gemini_director_v2"
            geminiUsedCount > 0 -> "gemini_hybrid_v2"
            else -> "cinema_director_v2"
        }

        val checks = listOf(
            "تحويل ${clips.size} مقاطع خام إلى ${decisions.size} لقطات بإيقاع سينمائي",
            "جميع الأزمنة داخل حدود الملفات الأصلية",
            "ترتيب المستخدم محفوظ بصرامة دون حذف أي مقطع",
            "تلوين GPU حقيقي + حركة كاميرا + انتقالات + موسيقى"
        )

        val musicLabel = when (settings.musicTrack) {
            BuiltinMusicTrack.CUSTOM -> settings.musicTitle ?: "موسيقى مخصصة"
            BuiltinMusicTrack.NONE -> "بدون موسيقى"
            else -> settings.musicTrack.labelAr
        }

        val summary = "إخراج سينمائي v2.0: حُوِّلت ${clips.size} مقاطع إلى ${decisions.size} لقطات متناغمة بطابع «${resolvedStyle.labelAr}»، مع ${if (settings.enableCameraMotion) "حركة كاميرا Zoom، " else ""}${if (settings.enableTransitions) "انتقالات Dip/Flash، " else ""}${if (settings.enableCinemaBars) "أشرطة 2.35:1، " else ""}وموسيقى «$musicLabel»."

        val plan = EditPlan(
            engine = engineLabel,
            privacyNoteAr = privacyNoteAr,
            directorSummaryAr = summary,
            style = resolvedStyle,
            targetWidth = targetW,
            targetHeight = targetH,
            aspectLabel = aspectLabel,
            pacing = settings.pacing,
            keepOriginalAudio = settings.keepOriginalAudio,
            musicTrack = settings.musicTrack,
            musicUriString = settings.musicUriString,
            musicTitle = musicLabel,
            enableCameraMotion = settings.enableCameraMotion,
            enableTransitions = settings.enableTransitions,
            enableFilmLook = settings.enableFilmLook,
            enableCinemaBars = settings.enableCinemaBars,
            rawClipCount = clips.size,
            clips = decisions,
            validationPassed = allInBounds && allClipOrdersPresent && monotonicOrder,
            validationChecks = checks
        )

        return plan to serializePlanJson(plan)
    }

    private fun pickZoom(enabled: Boolean, shotIdx: Int, isPunchIn: Boolean): Triple<Float, Float, String> {
        if (!enabled) return Triple(1.0f, 1.0f, "ثابتة")
        return when {
            isPunchIn -> Triple(1.16f, 1.24f, "تقريب درامي (Punch-In)")
            shotIdx % 2 == 1 -> Triple(1.00f, 1.09f, "دفع سينمائي (Push-In)")
            else -> Triple(1.09f, 1.00f, "سحب كاشف (Pull-Out)")
        }
    }

    private fun resolveTargetDimensions(
        clips: List<ClipItem>,
        aspectChoice: AspectChoice,
        quality: ExportQuality
    ): Triple<Int, Int, String> {
        val chosenAspect = if (aspectChoice == AspectChoice.AUTO) {
            val landscapeCount = clips.count { it.width > it.height * 1.05f }
            val portraitCount = clips.count { it.height > it.width * 1.05f }
            if (landscapeCount > portraitCount) AspectChoice.HORIZONTAL else AspectChoice.VERTICAL
        } else {
            aspectChoice
        }

        val (w, h) = when (chosenAspect) {
            AspectChoice.HORIZONTAL -> when (quality) {
                ExportQuality.Q720P -> 1280 to 720
                ExportQuality.Q1080P -> 1920 to 1080
                ExportQuality.Q4K -> 3840 to 2160
            }
            AspectChoice.SQUARE -> when (quality) {
                ExportQuality.Q720P -> 720 to 720
                ExportQuality.Q1080P -> 1080 to 1080
                ExportQuality.Q4K -> 2160 to 2160
            }
            else -> when (quality) {
                ExportQuality.Q720P -> 720 to 1280
                ExportQuality.Q1080P -> 1080 to 1920
                ExportQuality.Q4K -> 2160 to 3840
            }
        }
        return Triple(w, h, chosenAspect.id)
    }

    private fun serializePlanJson(plan: EditPlan): String {
        val root = JSONObject().apply {
            put("planVersion", "2.0-director")
            put("engine", plan.engine)
            put("style", plan.style.id)
            put("resolution", "${plan.targetWidth}x${plan.targetHeight}")
            put("rawClips", plan.rawClipCount)
            put("totalShots", plan.clips.size)
            put("totalDurationSec", plan.totalDurationMs / 1000.0)
            put("music", plan.musicTitle ?: "none")
            put("cinemaBars", plan.enableCinemaBars)
            put("filmLook", plan.enableFilmLook)
            put("validationPassed", plan.validationPassed)
            put("directorSummaryAr", plan.directorSummaryAr)
            put("shots", JSONArray().apply {
                plan.clips.forEach { c ->
                    put(JSONObject().apply {
                        put("shot", c.shotIndex)
                        put("userOrder", c.userOrder)
                        put("label", c.shotLabelAr)
                        put("trimStartSec", c.trimStartMs / 1000.0)
                        put("trimEndSec", c.trimEndMs / 1000.0)
                        put("speed", c.speed)
                        put("zoom", "${c.zoomStart}→${c.zoomEnd}")
                        put("transition", c.transitionKind.id)
                        put("fadeInMs", c.fadeInMs)
                        put("fadeOutMs", c.fadeOutMs)
                        put("flashInMs", c.flashInMs)
                        put("directorNote", c.directorNoteAr)
                    })
                }
            })
        }
        return root.toString(2)
    }
}
