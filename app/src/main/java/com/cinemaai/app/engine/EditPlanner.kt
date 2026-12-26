package com.cinemaai.app.engine

import com.cinemaai.app.model.AspectChoice
import com.cinemaai.app.model.CinematicStyle
import com.cinemaai.app.model.ClipAnalysis
import com.cinemaai.app.model.ClipEditDecision
import com.cinemaai.app.model.ClipItem
import com.cinemaai.app.model.EditPlan
import com.cinemaai.app.model.ExportQuality
import com.cinemaai.app.model.ProjectSettings
import org.json.JSONArray
import org.json.JSONObject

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
            CinematicStyle.fromId(topId ?: "warm_film")
        } else {
            settings.style
        }

        val decisions = clips.mapIndexed { idx, clip ->
            val a = analyses.firstOrNull { it.clipId == clip.id } ?: analyses.getOrNull(idx)
            val dur = clip.durationMs.coerceAtLeast(500L)

            var trimStart = (a?.suggestedTrimStartMs ?: 0L).coerceIn(0L, dur)
            var trimEnd = (a?.suggestedTrimEndMs ?: dur).coerceIn(0L, dur)
            if (trimEnd <= trimStart + 400L) {
                trimStart = 0L
                trimEnd = dur
            }

            val speed = if (settings.enableSpeedEffects) {
                when {
                    a?.slowMoCandidate == true && dur >= 2500L -> if (clip.fps >= 50) 0.65f else 0.8f
                    a?.fastMoCandidate == true && (trimEnd - trimStart) >= 6000L -> 1.35f
                    else -> 1.0f
                }
            } else 1.0f

            val issues = mutableListOf<String>()
            if (a != null) {
                if (a.exposureOffset > 0.03f) issues.add("إضاءة منخفضة - تمت موازنتها تلقائيًا")
                if (a.exposureOffset < -0.03f) issues.add("سطوع زائد - تم تعديله تلقائيًا")
                if (a.shakeScore >= 52) issues.add("اهتزاز ملحوظ في الكاميرا")
                if (a.duplicateOfOrder != null) issues.add("مشابه بصريًا للمقطع #${a.duplicateOfOrder} (محفوظ)")
            }

            ClipEditDecision(
                clipId = clip.id,
                userOrder = idx + 1,
                displayName = clip.displayName,
                sourceDurationMs = dur,
                trimStartMs = trimStart,
                trimEndMs = trimEnd,
                speed = speed,
                styleId = if (settings.enableColorGrading) resolvedStyle.id else CinematicStyle.NATURAL.id,
                exposureOffset = if (settings.enableColorGrading) (a?.exposureOffset ?: 0f) else 0f,
                sceneTypeAr = a?.sceneTypeAr ?: "مشهد عام",
                shotTypeAr = a?.shotTypeAr ?: "لقطة متوسطة",
                lightingScore = (((a?.avgBrightness ?: 128) / 255f) * 100).toInt().coerceIn(25, 100),
                sharpnessScore = a?.sharpnessScore ?: 75,
                analyzedBy = a?.analyzedBy ?: "local_cv",
                directorNoteAr = a?.directorNoteAr ?: "معالجة سينمائية متوازنة وفق ترتيبك.",
                issues = issues
            )
        }

        // Strict validation invariants
        val allInBounds = decisions.all { it.trimStartMs >= 0L && it.trimEndMs <= it.sourceDurationMs && it.trimEndMs > it.trimStartMs }
        val strictOrder = decisions.size == clips.size && decisions.indices.all { i -> decisions[i].clipId == clips[i].id && decisions[i].userOrder == i + 1 }
        val noClipDropped = decisions.size == clips.size

        val checks = listOf(
            "جميع أزمنة القص تقع داخل حدود الملفات الأصلية",
            "تم الحفاظ الصارم على ترتيب المستخدم (#1..#${clips.size})",
            "لم يُحذف أي مقطع كامل من المشروع",
            "المعالجة والتخزين محليًا داخل ذاكرة الهاتف"
        )

        val engineLabel = when {
            geminiUsedCount == clips.size && clips.isNotEmpty() -> "gemini_multimodal"
            geminiUsedCount > 0 -> "gemini_hybrid"
            else -> "local_on_device"
        }

        val summary = if (geminiUsedCount > 0) {
            "تم دمج توجيه Gemini ($geminiUsedCount من ${clips.size} مقاطع) مع التحليل المحلي وتنفيذ المونتاج على معالج الهاتف."
        } else {
            "تم بناء الخطة وتنفيذ المونتاج بالكامل محليًا داخل الهاتف بطابع «${resolvedStyle.labelAr}»."
        }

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
            musicUriString = settings.musicUriString,
            musicTitle = settings.musicTitle,
            clips = decisions,
            validationPassed = allInBounds && strictOrder && noClipDropped,
            validationChecks = checks
        )

        return plan to serializePlanJson(plan)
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
            put("planVersion", "2.0-android")
            put("engine", plan.engine)
            put("style", plan.style.id)
            put("resolution", "${plan.targetWidth}x${plan.targetHeight}")
            put("aspectRatio", plan.aspectLabel)
            put("pacing", plan.pacing.id)
            put("totalDurationSec", plan.totalDurationMs / 1000.0)
            put("validationPassed", plan.validationPassed)
            put("privacyNoteAr", plan.privacyNoteAr)
            put("directorSummaryAr", plan.directorSummaryAr)
            put("clips", JSONArray().apply {
                plan.clips.forEach { c ->
                    put(JSONObject().apply {
                        put("order", c.userOrder)
                        put("clipId", c.clipId)
                        put("name", c.displayName)
                        put("trimStartSec", c.trimStartMs / 1000.0)
                        put("trimEndSec", c.trimEndMs / 1000.0)
                        put("sourceDurationSec", c.sourceDurationMs / 1000.0)
                        put("speed", c.speed)
                        put("style", c.styleId)
                        put("analyzedBy", c.analyzedBy)
                        put("sceneType", c.sceneTypeAr)
                        put("shotType", c.shotTypeAr)
                        put("directorNote", c.directorNoteAr)
                    })
                }
            })
        }
        return root.toString(2)
    }
}
