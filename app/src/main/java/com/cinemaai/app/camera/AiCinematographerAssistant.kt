package com.cinemaai.app.camera

import com.cinemaai.app.model.*

/**
 * Smart Shooting Assistant ("AI Cinematographer"):
 * Analyzes real live preview metrics (luma, warm bias, clipping, shadow crush, focus sharpness, shake)
 * and suggests optimal filter, FPS, 180-degree shutter speed, Kelvin WB, lens, and live alerts.
 * NEVER alters manual camera controls unless user explicitly clicks "تطبيق الاقتراح" or uses AUTO_CINEMA!
 */
object AiCinematographerAssistant {

    fun analyze(
        telemetry: CameraTelemetry,
        lenses: List<CameraLensInfo>,
        activeLens: CameraLensInfo?,
        activeProfile: CinemaShootingProfile?
    ): AiCinematographerSuggestion {
        val luma = telemetry.avgLuma
        val warm = telemetry.avgWarmBias
        val alerts = mutableListOf<String>()

        if (telemetry.shakeLevel >= 0.42f) alerts.add("تنبيه اهتزاز: ثبّت الهاتف أو استخدم حاملًا.")
        if (telemetry.highlightClipPct >= 14) alerts.add("تعريض زائد: خفّض الحساسية أو سرعة الغالق (${telemetry.highlightClipPct}% مناطق محروقة).")
        if (telemetry.shadowCrushPct >= 45 || luma < 42f) alerts.add("إضاءة منخفضة جدًا: افتح التعريض أو انتقل لعدسة أوسع.")
        if (telemetry.focusScore < 0.14f) alerts.add("ضعف تركيز محتمل: اضغط للتركيز أو فعّل تحديد التركيز.")
        if (telemetry.thermalWarning) alerts.add("تنبيه حرارة (${telemetry.thermalStatusAr}): خفّض الدقة أو معدل الإطارات.")

        val (sceneHint, filterId, fps, kelvin, rationale) = when {
            luma < 65f -> Quint("مشهد ليلي / إضاءة منخفضة", "cold_blue", 24, 4100, "24 إطار مع غالق 1/48 ث لالتقاط أكبر قدر من الضوء وتقليل الضوضاء.")
            warm > 22f && luma in 75f..185f -> Quint("غروب / ساعة ذهبية", "warm_sunset", 24, 5800, "دفء الغروب مناسب لفلتر الغروب الدافئ وسرعة سينمائية 24 إطار.")
            activeProfile?.id == "wedding" -> Quint("أعراس ومناسبات", "wedding_film", if (activeLens?.supports60Fps == true) 60 else 30, 5200, "60 إطار تتيح حركة بطيئة رومانسية مع حماية ألوان البشرة.")
            activeProfile?.id == "car" -> Quint("تصوير سيارات / حركة", "rich_contrast", if (activeLens?.supports60Fps == true) 60 else 30, 5000, "تباين غني مع 60 إطار لسلاسة تتبع المركبة وإمكانية التبطيء.")
            luma > 180f -> Quint("نهار ساطع / سماء مفتوحة", "teal_orange", 30, 5600, "إضاءة قوية؛ فلتر تيل وأورانج يوازن السماء والظلال مع غالق أسرع.")
            warm < -10f -> Quint("أجواء باردة / ظل / بحر", "natural_doc", 24, 6200, "موازنة برودة الظل إلى 6200 كلفن تعيد دفء الألوان الطبيعية.")
            else -> Quint("مشهد متوازن / طبيعة ورحلات", "nature_cinema", 24, 5500, "إعدادات سينمائية متوازنة (24 إطار / 1/48 ث / 5500K) لصورة فيلمية نقية.")
        }

        val chosenLens = when {
            luma < 65f -> lenses.firstOrNull { !it.isFront && it.category == CameraLensCategory.WIDE } ?: activeLens
            luma > 160f && telemetry.shakeLevel < 0.25f -> activeLens ?: lenses.firstOrNull { !it.isFront && it.category == CameraLensCategory.WIDE }
            else -> activeLens ?: lenses.firstOrNull { !it.isFront }
        }

        val shutterNs = (1_000_000_000L / (fps * 2L)).coerceAtLeast(1_000_000L)
        val evStep = when {
            telemetry.highlightClipPct >= 14 -> -2
            luma > 190f -> -1
            luma < 50f -> 2
            luma < 75f -> 1
            else -> 0
        }

        val filterPreset = CameraFilterCatalog.byId(filterId)
        return AiCinematographerSuggestion(
            recommendedFilterId = filterPreset.id,
            recommendedFilterNameAr = filterPreset.nameAr,
            recommendedFps = fps,
            recommendedShutterNs = shutterNs,
            recommendedShutterLabel = "1/${fps * 2} ث",
            recommendedKelvin = kelvin,
            recommendedLensId = chosenLens?.cameraId,
            recommendedLensLabelAr = chosenLens?.displayLabelAr ?: "واسعة",
            suggestedExposureComp = evStep,
            sceneHintAr = sceneHint,
            rationaleAr = rationale,
            alertsAr = alerts
        )
    }

    private data class Quint<A, B, C, D, E>(val first: A, val second: B, val third: C, val fourth: D, val fifth: E)
}
