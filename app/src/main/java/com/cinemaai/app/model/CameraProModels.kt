package com.cinemaai.app.model

import org.json.JSONObject

/**
 * CINEMA CAMERA PRO (V12.0) — Complete Data Models
 * Every capability flag comes from real Android Camera2 CameraCharacteristics.
 */

enum class CameraMode(val id: String, val labelAr: String, val shortEn: String, val descAr: String) {
    AUTO_CINEMA("auto_cinema", "تلقائي سينمائي", "تلقائي", "تضبط الكاميرا الإعدادات والفلتر تلقائيًا حسب المشهد"),
    PRO_MANUAL("pro_manual", "يدوي احترافي", "يدوي", "تحكم كامل في الحساسية والغالق والتركيز وتوازن الأبيض والعدسة"),
    AI_CINEMATOGRAPHER("ai_cinema", "المساعد السينمائي", "مساعد ذكي", "يحلل المعاينة ويقترح أفضل إعدادات بموافقتك قبل التغيير");

    companion object {
        fun fromId(id: String?): CameraMode = entries.firstOrNull { it.id == id } ?: AUTO_CINEMA
    }
}

enum class CameraLutMode(val id: String, val labelAr: String, val descAr: String) {
    PREVIEW_ONLY("preview_only", "معاينة الفلتر فقط", "تُعرض النتيجة اللونية في المعاينة ويُسجَّل الأصل عبر MediaRecorder بسرعة وثبات"),
    RECORD_WITH_LUT("record_with_lut", "تسجيل مع الفلتر", "يُدمَج الـ 3D LUT وإعدادات الصورة فعليًا في ملف MP4 عبر GPU OpenGL ES + MediaCodec"),
    ORIGINAL_PLUS_METADATA("original_plus_meta", "أصل + بيانات اللون", "يُسجَّل الفيديو الخام دون فقد جودة وتُرفق بيانات الفلتر للمخرج الذكي عند المونتاج");

    companion object {
        fun fromId(id: String?): CameraLutMode = entries.firstOrNull { it.id == id } ?: ORIGINAL_PLUS_METADATA
    }
}

enum class CameraFocusMode(val id: String, val labelAr: String) {
    AUTO("auto", "AF"),
    MANUAL("manual", "MF"),
    LOCKED("locked", "AF-L")
}

enum class CameraWbMode(val id: String, val labelAr: String) {
    AUTO("auto", "AWB"),
    MANUAL("manual", "K"),
    LOCKED("locked", "WB-L")
}

enum class CameraLensCategory(val id: String, val labelAr: String, val badge: String) {
    ULTRA_WIDE("ultra_wide", "عريضة جدًا", "0.6×"),
    WIDE("wide", "واسعة", "1×"),
    TELEPHOTO("telephoto", "تيليفوتو", "3×"),
    FRONT("front", "أمامية", "أمامية")
}

data class CameraSizeOption(
    val width: Int,
    val height: Int
) {
    val label: String
        get() {
            val maxDim = maxOf(width, height)
            return when {
                maxDim >= 3600 -> "4K"
                maxDim >= 1800 -> "1080p"
                maxDim >= 1200 -> "720p"
                else -> "${width}×${height}"
            }
        }
    val detail: String get() = "${width}×${height}"
}

data class CameraLensInfo(
    val cameraId: String,
    val physicalCameraId: String? = null,
    val category: CameraLensCategory,
    val isFront: Boolean,
    val focalLengthMm: Float,
    val equivalent35Mm: Int,
    val minZoom: Float,
    val maxZoom: Float,
    val supportsManualSensor: Boolean,
    val isoMin: Int,
    val isoMax: Int,
    val exposureTimeMinNs: Long,
    val exposureTimeMaxNs: Long,
    val supportsExposureComp: Boolean,
    val aeCompMin: Int,
    val aeCompMax: Int,
    val aeCompStep: Float,
    val supportsAeLock: Boolean,
    val supportsAwbLock: Boolean,
    val supportsManualWbGains: Boolean,
    val supportsManualFocus: Boolean,
    val minFocusDistanceDiopters: Float,
    val supportsFlash: Boolean,
    val supportedVideoSizes: List<CameraSizeOption>,
    val supportedFps: List<Int>,
    val highSpeed120Supported: Boolean,
    val hardwareLevelLabel: String,
    val supportsOis: Boolean = false,
    val supportsEis: Boolean = false,
    val supportsHdr10Bit: Boolean = false,
    val sensorOrientationDeg: Int = 90
) {
    val displayLabelAr: String
        get() = if (equivalent35Mm > 0) "${category.labelAr} (${equivalent35Mm}mm)" else category.labelAr

    val supports4K: Boolean get() = supportedVideoSizes.any { maxOf(it.width, it.height) >= 3600 }
    val supports1080p: Boolean get() = supportedVideoSizes.any { maxOf(it.width, it.height) in 1800..3599 }
    val supports60Fps: Boolean get() = supportedFps.any { it >= 60 }
}

data class CameraImageControls(
    val exposure: Float = 0f,       // -1.0 .. +1.0
    val contrast: Float = 0f,       // -0.5 .. +0.5
    val saturation: Float = 0f,     // -0.8 .. +0.8
    val sharpness: Float = 0.12f,   // 0.0 .. 1.0
    val highlights: Float = 0f,     // -0.5 .. +0.5 (gpuimage-plus cubic spline!)
    val shadows: Float = 0f,        // -0.5 .. +0.5 (gpuimage-plus cubic spline!)
    val temperature: Float = 0f,    // -0.5 .. +0.5
    val tint: Float = 0f,           // -0.5 .. +0.5
    val dehaze: Float = 0f,         // 0.0 .. 0.45 (gpuimage-plus atmospheric dehaze!)
    val denoise: Float = 0f         // 0.0 .. 0.80 (gpuimage-plus bilateral edge-preserving!)
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("exposure", exposure.toDouble())
        put("contrast", contrast.toDouble())
        put("saturation", saturation.toDouble())
        put("sharpness", sharpness.toDouble())
        put("highlights", highlights.toDouble())
        put("shadows", shadows.toDouble())
        put("temperature", temperature.toDouble())
        put("tint", tint.toDouble())
        put("dehaze", dehaze.toDouble())
        put("denoise", denoise.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject?): CameraImageControls {
            if (o == null) return CameraImageControls()
            return CameraImageControls(
                exposure = o.optDouble("exposure", 0.0).toFloat().coerceIn(-1f, 1f),
                contrast = o.optDouble("contrast", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
                saturation = o.optDouble("saturation", 0.0).toFloat().coerceIn(-0.8f, 0.8f),
                sharpness = o.optDouble("sharpness", 0.12).toFloat().coerceIn(0f, 1f),
                highlights = o.optDouble("highlights", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
                shadows = o.optDouble("shadows", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
                temperature = o.optDouble("temperature", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
                tint = o.optDouble("tint", 0.0).toFloat().coerceIn(-0.5f, 0.5f),
                dehaze = o.optDouble("dehaze", 0.0).toFloat().coerceIn(0f, 0.45f),
                denoise = o.optDouble("denoise", 0.0).toFloat().coerceIn(0f, 0.80f)
            )
        }
    }
}

data class CameraManualControls(
    val isoAuto: Boolean = true,
    val iso: Int = 200,
    val shutterAuto: Boolean = true,
    val shutterSpeedNs: Long = 16_666_667L, // 1/60s default
    val exposureCompIndex: Int = 0,
    val aeLock: Boolean = false,
    val focusMode: CameraFocusMode = CameraFocusMode.AUTO,
    val focusDistanceNorm: Float = 0.0f, // 0 = infinity, 1 = macro closest
    val wbMode: CameraWbMode = CameraWbMode.AUTO,
    val kelvin: Int = 5500,
    val wbTint: Float = 0f, // -1.0 .. +1.0
    val zoomRatio: Float = 1.0f,
    val torchEnabled: Boolean = false,
    val stabilizationEnabled: Boolean = true
)

data class CameraMonitoringFlags(
    val histogram: Boolean = true,
    val waveform: Boolean = false,
    val zebraExposure: Boolean = false,
    val falseColor: Boolean = false,
    val focusPeaking: Boolean = false,
    val gridLines: Boolean = true,
    val ruleOfThirds: Boolean = true,
    val centerCrosshair: Boolean = false,
    val safeAreas: Boolean = false,
    val audioMeter: Boolean = true,
    val horizonLevel: Boolean = true
)

enum class CameraBitrateTier(val id: String, val labelAr: String, val factor1080pMbps: Int, val factor4kMbps: Int) {
    EFFICIENT("efficient", "تسجيل موفّر", 14, 34),
    STANDARD("standard", "متوازن احترافي", 22, 52),
    HIGH_QUALITY("high", "جودة عالية", 35, 78)
}

enum class CameraRecordingProfile(
    val id: String,
    val labelAr: String,
    val targetWidth: Int,
    val targetHeight: Int,
    val targetFps: Int,
    val bitrateTier: CameraBitrateTier,
    val descAr: String
) {
    HOLLYWOOD_24("hollywood_24", "هوليوود 24 إطار", 1920, 1080, 24, CameraBitrateTier.HIGH_QUALITY, "إيقاع السينما الكلاسيكي + غالق 1/48 ث"),
    CINEMATIC_25("cinematic_25", "سينمائي 25 إطار", 1920, 1080, 25, CameraBitrateTier.STANDARD, "معيار السينما الأوروبي + غالق 1/50 ث"),
    STANDARD_30("standard_30", "قياسي 30 إطار", 1920, 1080, 30, CameraBitrateTier.STANDARD, "تصوير يومي متوازن + غالق 1/60 ث"),
    SMOOTH_60("smooth_60", "حركة سلسة 60 إطار", 1920, 1080, 60, CameraBitrateTier.HIGH_QUALITY, "حركة فائقة السلاسة وقابلة للتبطيء 2×"),
    SLOW_MO_120("slowmo_120", "بطيئة 120 إطار", 1920, 1080, 120, CameraBitrateTier.HIGH_QUALITY, "حركة بطيئة حقيقية 4× (عند دعم الجهاز)"),
    RES_4K("res_4k", "دقة فائقة 4K", 3840, 2160, 30, CameraBitrateTier.HIGH_QUALITY, "أقصى تفصيل بصري (عند دعم الهاتف)"),
    PRO_1080P("pro_1080", "احترافي 1080p", 1920, 1080, 30, CameraBitrateTier.HIGH_QUALITY, "توازن مثالي بين الجودة والحرارة والبطارية"),
    HIGH_BITRATE("high_bitrate", "معدل بت عالٍ", 1920, 1080, 30, CameraBitrateTier.HIGH_QUALITY, "تدفق بيانات عالٍ لتدرّج ألوان أنقى"),
    EFFICIENT("efficient", "تسجيل موفّر", 1920, 1080, 30, CameraBitrateTier.EFFICIENT, "توفير المساحة والبطارية للمقاطع الطويلة")
}

/**
 * All 20 Requested Cinematic Camera Filters backed by REAL original bundled .cube 3D LUTs!
 */
data class CameraFilterPreset(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val lutAssetRef: String, // asset://luts/<file>.cube OR file:///...
    val mappedStyleId: String,
    val swatchColors: List<Long>,
    val categoryAr: String,
    val isUserImported: Boolean = false
)

object CameraFilterCatalog {
    val builtIn20: List<CameraFilterPreset> = listOf(
        CameraFilterPreset("teal_orange", "Hollywood Teal & Orange", "تيل وأورانج هوليوود", "asset://luts/lut_teal_orange.cube", "teal_orange", listOf(0xFF0B3D4A, 0xFF1E7B78, 0xFFEC7C2E), "سينمائي"),
        CameraFilterPreset("kodak_look", "Kodak Film Look", "مظهر فيلم كوداك", "asset://luts/lut_kodak.cube", "cinematic_warm", listOf(0xFF3B2416, 0xFFB86F34, 0xFFF2BE72), "فيلم"),
        CameraFilterPreset("kodak_2383", "Kodak 2383 Inspired", "مستوحى من 2383", "asset://luts/lut_film_print.cube", "film_look", listOf(0xFF23221F, 0xFF7C6B57, 0xFFDCD3C2), "فيلم"),
        CameraFilterPreset("fuji_look", "Fujifilm Film Look", "مظهر فيلم فوجي", "asset://luts/lut_fuji.cube", "tropical_nature", listOf(0xFF1D352E, 0xFF4F8273, 0xFFE6DEC8), "فيلم"),
        CameraFilterPreset("vintage_cinema", "Vintage Cinema", "سينما عتيقة", "asset://luts/lut_vintage.cube", "vintage_film", listOf(0xFF3E3125, 0xFF9F8467, 0xFFE5D2B5), "كلاسيكي"),
        CameraFilterPreset("warm_sunset", "Warm Sunset", "غروب دافئ", "asset://luts/lut_sunset.cube", "golden_hour", listOf(0xFF5A2A12, 0xFFD97706, 0xFFFDE08D), "طبيعة"),
        CameraFilterPreset("cold_blue", "Cold Blue Cinema", "أزرق سينمائي بارد", "asset://luts/lut_ngt_blue.cube", "moody_cinematic", listOf(0xFF0D111A, 0xFF263348, 0xFF60748E), "ليلي"),
        CameraFilterPreset("dark_moody", "Dark Moody", "دراما داكنة", "asset://luts/lut_trv_moody.cube", "moody_cinematic", listOf(0xFF151C26, 0xFF3D5066, 0xFF9BA8B4), "دراما"),
        CameraFilterPreset("natural_doc", "Natural Documentary", "وثائقي طبيعي", "asset://luts/lut_mountain.cube", "documentary_look", listOf(0xFF1F2B38, 0xFF566B7A, 0xFFC8D3D9), "وثائقي"),
        CameraFilterPreset("luxury_comm", "Luxury Commercial", "إعلانات فاخرة", "asset://luts/lut_com_prod.cube", "clean_natural", listOf(0xFF2B313A, 0xFF6D7A8C, 0xFFE5EAF0), "تجاري"),
        CameraFilterPreset("epic_cine", "Epic Cinematic", "سينمائي ملحمي", "asset://luts/lut_anamorphic.cube", "teal_orange", listOf(0xFF13202E, 0xFF4A6B82, 0xFFE8A838), "سينمائي"),
        CameraFilterPreset("golden_hour", "Golden Hour", "الساعة الذهبية", "asset://luts/lut_wed_gold.cube", "golden_hour", listOf(0xFF4C3319, 0xFFD49B3E, 0xFFFBE8B5), "دافئ"),
        CameraFilterPreset("wedding_film", "Wedding Film", "فيلم أعراس", "asset://luts/lut_wed_lux.cube", "wedding_luxury", listOf(0xFF4A3B32, 0xFFBFA084, 0xFFF8EDE3), "أعراس"),
        CameraFilterPreset("nature_cinema", "Nature Cinema", "سينما الطبيعة", "asset://luts/lut_tropical.cube", "tropical_nature", listOf(0xFF0E3D2E, 0xFF1D8A6B, 0xFF8CD9B7), "طبيعة"),
        CameraFilterPreset("clean_pro", "Clean Professional", "نقي احترافي", "asset://luts/lut_nat_land.cube", "clean_natural", listOf(0xFF34495E, 0xFF6B8E78, 0xFFD8D5C5), "متوازن"),
        CameraFilterPreset("film_noir", "Film Noir", "فيلم نوار أبيض وأسود", "asset://luts/lut_com_bw.cube", "bw_classic", listOf(0xFF070709, 0xFF52525B, 0xFFE4E4E7), "كلاسيكي"),
        CameraFilterPreset("desert_cinema", "Desert Cinema", "سينما الصحراء", "asset://luts/lut_desert.cube", "desert_cinema", listOf(0xFF422917, 0xFFA66F3A, 0xFFEED1A4), "رحلات"),
        CameraFilterPreset("soft_portrait", "Soft Portrait", "بورتريه ناعم", "asset://luts/lut_wed_skin.cube", "wedding_luxury", listOf(0xFF5E473D, 0xFFC9A690, 0xFFF5E6DA), "أشخاص"),
        CameraFilterPreset("rich_contrast", "Rich Contrast", "تباين غني", "asset://luts/lut_com_auto.cube", "teal_orange", listOf(0xFF0E141C, 0xFF3A4F63, 0xFFE07A2E), "سيارات"),
        CameraFilterPreset("neutral_film", "Neutral Film", "فيلم محايد", "asset://luts/lut_ind_white.cube", "indoor_soft_light", listOf(0xFF2D2B2F, 0xFF8C8278, 0xFFEFECE6), "متوازن")
    )

    fun byId(id: String?): CameraFilterPreset =
        builtIn20.firstOrNull { it.id == id } ?: builtIn20.first()
}

/**
 * Editable "My Cinema Shooting Profiles" (6 built-in presets, persisted when customized!)
 */
data class CinemaShootingProfile(
    val id: String,
    val nameAr: String,
    val descAr: String,
    val filterId: String,
    val lutIntensity: Float,
    val recordingProfileId: String,
    val kelvin: Int,
    val mappedProductionModeId: String,
    val imageControls: CameraImageControls
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("nameAr", nameAr)
        put("descAr", descAr)
        put("filterId", filterId)
        put("lutIntensity", lutIntensity.toDouble())
        put("recordingProfileId", recordingProfileId)
        put("kelvin", kelvin)
        put("mappedProductionModeId", mappedProductionModeId)
        put("imageControls", imageControls.toJson())
    }

    companion object {
        val defaults: List<CinemaShootingProfile> = listOf(
            CinemaShootingProfile(
                id = "nature",
                nameAr = "ملف الطبيعة",
                descAr = "ألوان طبيعية، إضاءة متوازنة، تباين سينمائي هادئ",
                filterId = "nature_cinema",
                lutIntensity = 0.78f,
                recordingProfileId = CameraRecordingProfile.HOLLYWOOD_24.id,
                kelvin = 5600,
                mappedProductionModeId = "nature_travel",
                imageControls = CameraImageControls(contrast = 0.06f, saturation = 0.12f, highlights = -0.14f, shadows = 0.10f)
            ),
            CinemaShootingProfile(
                id = "wedding",
                nameAr = "ملف الأعراس",
                descAr = "ألوان دافئة، بشرة طبيعية، إضاءة ناعمة",
                filterId = "wedding_film",
                lutIntensity = 0.72f,
                recordingProfileId = CameraRecordingProfile.SMOOTH_60.id,
                kelvin = 5200,
                mappedProductionModeId = "wedding_events",
                imageControls = CameraImageControls(contrast = -0.04f, saturation = -0.04f, highlights = -0.18f, shadows = 0.14f, temperature = 0.08f)
            ),
            CinemaShootingProfile(
                id = "car",
                nameAr = "ملف السيارات السينمائي",
                descAr = "تباين احترافي، ألوان غنية، حركة سلسة",
                filterId = "rich_contrast",
                lutIntensity = 0.85f,
                recordingProfileId = CameraRecordingProfile.SMOOTH_60.id,
                kelvin = 5000,
                mappedProductionModeId = "adventure_youth",
                imageControls = CameraImageControls(contrast = 0.18f, saturation = 0.10f, sharpness = 0.25f, highlights = -0.12f, shadows = -0.05f)
            ),
            CinemaShootingProfile(
                id = "travel",
                nameAr = "ملف السفر والرحلات",
                descAr = "ألوان نابضة بالحياة، معالجة السماء والطبيعة",
                filterId = "teal_orange",
                lutIntensity = 0.75f,
                recordingProfileId = CameraRecordingProfile.STANDARD_30.id,
                kelvin = 5500,
                mappedProductionModeId = "nature_travel",
                imageControls = CameraImageControls(contrast = 0.08f, saturation = 0.14f, highlights = -0.16f, shadows = 0.10f)
            ),
            CinemaShootingProfile(
                id = "luxury",
                nameAr = "ملف الفخامة",
                descAr = "مظهر راقٍ، ظلال عميقة، إضاءة متوازنة",
                filterId = "luxury_comm",
                lutIntensity = 0.80f,
                recordingProfileId = CameraRecordingProfile.HOLLYWOOD_24.id,
                kelvin = 4900,
                mappedProductionModeId = "luxury_cinema",
                imageControls = CameraImageControls(contrast = 0.12f, saturation = -0.06f, highlights = -0.15f, shadows = -0.08f, sharpness = 0.18f)
            ),
            CinemaShootingProfile(
                id = "night",
                nameAr = "ملف السينما الليلية",
                descAr = "تحكم مناسب بالإضاءة والضوضاء وفق إمكانات الكاميرا",
                filterId = "cold_blue",
                lutIntensity = 0.70f,
                recordingProfileId = CameraRecordingProfile.HOLLYWOOD_24.id,
                kelvin = 4100,
                mappedProductionModeId = "luxury_cinema",
                imageControls = CameraImageControls(exposure = 0.12f, contrast = 0.10f, shadows = 0.18f, sharpness = 0.06f, temperature = -0.08f)
            )
        )

        fun fromJson(o: JSONObject): CinemaShootingProfile = CinemaShootingProfile(
            id = o.optString("id", "nature"),
            nameAr = o.optString("nameAr", "Profile"),
            descAr = o.optString("descAr", ""),
            filterId = o.optString("filterId", "clean_pro"),
            lutIntensity = o.optDouble("lutIntensity", 0.75).toFloat().coerceIn(0f, 1f),
            recordingProfileId = o.optString("recordingProfileId", CameraRecordingProfile.HOLLYWOOD_24.id),
            kelvin = o.optInt("kelvin", 5500).coerceIn(2500, 8500),
            mappedProductionModeId = o.optString("mappedProductionModeId", "auto_director"),
            imageControls = CameraImageControls.fromJson(o.optJSONObject("imageControls"))
        )
    }
}

/**
 * Metadata saved WITH every Camera-recorded clip and consumed directly by Hollywood AI Director Engine!
 */
data class CameraCaptureMetadata(
    val filterId: String,
    val filterName: String,
    val lutRef: String,
    val lutIntensity: Float,
    val lutEnabled: Boolean,
    val lutMode: CameraLutMode,
    val width: Int,
    val height: Int,
    val fps: Int,
    val shutterSpeedNs: Long,
    val iso: Int,
    val wbKelvin: Int,
    val wbTint: Float,
    val lensLabel: String,
    val focalLengthMm: Float,
    val zoomRatio: Float,
    val capturedAtMs: Long,
    val shootingProfileId: String,
    val shootingProfileNameAr: String,
    val imageControls: CameraImageControls = CameraImageControls()
) {
    val shutterLabel: String
        get() = if (shutterSpeedNs > 0L) {
            val denom = (1_000_000_000.0 / shutterSpeedNs.toDouble()).toInt().coerceAtLeast(1)
            "1/${denom}s"
        } else "Auto"

    val summaryAr: String
        get() = buildString {
            append("كاميرا Pro: $lensLabel")
            if (focalLengthMm > 0f) append(" (${"%.1f".format(focalLengthMm)}mm)")
            append(" • ${width}×${height}@${fps}fps • ISO $iso • $shutterLabel • ${wbKelvin}K")
            if (lutEnabled) {
                val modeAr = when (lutMode) {
                    CameraLutMode.RECORD_WITH_LUT -> "مدمج"
                    CameraLutMode.ORIGINAL_PLUS_METADATA -> "بيانات لون"
                    CameraLutMode.PREVIEW_ONLY -> "معاينة فقط"
                }
                append(" • $filterName (${(lutIntensity * 100).toInt()}% $modeAr)")
            }
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("filterId", filterId)
        put("filterName", filterName)
        put("lutRef", lutRef)
        put("lutIntensity", lutIntensity.toDouble())
        put("lutEnabled", lutEnabled)
        put("lutMode", lutMode.id)
        put("width", width)
        put("height", height)
        put("fps", fps)
        put("shutterSpeedNs", shutterSpeedNs)
        put("iso", iso)
        put("wbKelvin", wbKelvin)
        put("wbTint", wbTint.toDouble())
        put("lensLabel", lensLabel)
        put("focalLengthMm", focalLengthMm.toDouble())
        put("zoomRatio", zoomRatio.toDouble())
        put("capturedAtMs", capturedAtMs)
        put("shootingProfileId", shootingProfileId)
        put("shootingProfileNameAr", shootingProfileNameAr)
        put("imageControls", imageControls.toJson())
    }

    companion object {
        fun fromJson(o: JSONObject?): CameraCaptureMetadata? {
            if (o == null) return null
            return CameraCaptureMetadata(
                filterId = o.optString("filterId", "clean_pro"),
                filterName = o.optString("filterName", "Clean Professional"),
                lutRef = o.optString("lutRef", ""),
                lutIntensity = o.optDouble("lutIntensity", 0.0).toFloat(),
                lutEnabled = o.optBoolean("lutEnabled", false),
                lutMode = CameraLutMode.fromId(o.optString("lutMode")),
                width = o.optInt("width", 1920),
                height = o.optInt("height", 1080),
                fps = o.optInt("fps", 30),
                shutterSpeedNs = o.optLong("shutterSpeedNs", 16_666_667L),
                iso = o.optInt("iso", 100),
                wbKelvin = o.optInt("wbKelvin", 5500),
                wbTint = o.optDouble("wbTint", 0.0).toFloat(),
                lensLabel = o.optString("lensLabel", "واسعة"),
                focalLengthMm = o.optDouble("focalLengthMm", 0.0).toFloat(),
                zoomRatio = o.optDouble("zoomRatio", 1.0).toFloat(),
                capturedAtMs = o.optLong("capturedAtMs", System.currentTimeMillis()),
                shootingProfileId = o.optString("shootingProfileId", "nature"),
                shootingProfileNameAr = o.optString("shootingProfileNameAr", ""),
                imageControls = CameraImageControls.fromJson(o.optJSONObject("imageControls"))
            )
        }
    }
}

data class CameraSessionClip(
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val metadata: CameraCaptureMetadata
)

data class CameraTelemetry(
    val storageFreeGb: Float = 0f,
    val batteryPct: Int = 100,
    val batteryTempC: Float = 30f,
    val thermalStatusAr: String = "ممتازة",
    val thermalWarning: Boolean = false,
    val audioDb: Float = -60f,
    val audioPeak01: Float = 0f,
    val horizonRollDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val avgLuma: Float = 128f,
    val avgWarmBias: Float = 0f,
    val highlightClipPct: Int = 0,
    val shadowCrushPct: Int = 0,
    val shakeLevel: Float = 0f,      // 0..1
    val focusScore: Float = 0.7f,    // 0..1 relative sharpness
    val liveIso: Int = 0,
    val liveShutterNs: Long = 0L,
    val histogramBins: List<Float> = List(32) { 0f },
    val waveformMin: List<Float> = List(40) { 0.3f },
    val waveformMax: List<Float> = List(40) { 0.6f },
    val waveformAvg: List<Float> = List(40) { 0.45f }
)

data class AiCinematographerSuggestion(
    val recommendedFilterId: String,
    val recommendedFilterNameAr: String,
    val recommendedFps: Int,
    val recommendedShutterNs: Long,
    val recommendedShutterLabel: String,
    val recommendedKelvin: Int,
    val recommendedLensId: String?,
    val recommendedLensLabelAr: String,
    val suggestedExposureComp: Int,
    val sceneHintAr: String,
    val rationaleAr: String,
    val alertsAr: List<String>
)
