package com.cinemaai.app.model

/**
 * AI FILM ACADEMY — 10 Independent Cinema Schools
 * Includes crisp Arabic shortLabelAr so horizontal chips NEVER truncate on Android phones!
 */
enum class CinemaSchool(
    val id: String,
    val labelAr: String,
    val shortLabelAr: String,
    val descAr: String
) {
    WEDDING("wedding", "مدرسة الأعراس والمناسبات", "الأعراس", "دفء البشرة، المشاعر والتسلسل الزمني"),
    NATURE("nature", "مدرسة الطبيعة والمناظر", "الطبيعة", "لقطات واسعة وألوان طبيعية غنية"),
    TRAVEL("travel", "مدرسة الرحلات والسياحة", "الرحلات", "كشف الأماكن وحركة متدرجة"),
    ADVENTURE("adventure", "مدرسة المغامرات والشباب", "المغامرات", "إيقاع حيوي وحركة ديناميكية"),
    HOLLYWOOD("hollywood", "مدرسة هوليوود الملحمية", "هوليوود", "قصة تصاعدية، ذروة وتباين سينمائي"),
    COMMERCIAL("commercial", "مدرسة الإعلانات التجارية", "الإعلانات", "خطاف فوري وتفاصيل نظيفة"),
    DOCUMENTARY("documentary", "مدرسة الأفلام الوثائقية", "الوثائقي", "سرد واقعي وصوت طبيعي"),
    AUTOMOTIVE("automotive", "مدرسة تصوير السيارات", "السيارات", "حركة سريعة ولمعان معدني"),
    LUXURY("luxury", "مدرسة الأفلام الفاخرة", "الفاخر", "أناقة هادئة وتوهج ناعم"),
    EMOTIONAL("emotional", "مدرسة السرد العاطفي", "العاطفي", "بطء مدروس ولحظات إنسانية");

    companion object {
        fun fromId(id: String?): CinemaSchool = entries.firstOrNull { it.id == id } ?: HOLLYWOOD
    }
}

enum class StudyStatus(val id: String, val labelAr: String) {
    QUEUED("queued", "في الانتظار"),
    STUDYING("studying", "جاري الدراسة..."),
    COMPLETED("completed", "مكتمل ومدروس"),
    PAUSED("paused", "متوقف مؤقتًا"),
    ERROR("error", "تعذّر التحليل")
}

/**
 * 6 Independent Analysis Stages persisted per Reference Film in SQLite
 */
enum class StudyStageId(val id: String, val labelAr: String, val order: Int) {
    INSPECT("inspect", "فحص الفيديو والخصائص", 1),
    SAMPLE("sample", "استخراج الإطارات الزمنية", 2),
    EDITING("editing", "تحليل المونتاج والقص", 3),
    COLOR_CAM("color_cam", "تحليل التصوير والألوان", 4),
    AUDIO("audio", "تحليل الصوت وBPM", 5),
    SAVE_BRAIN("save_brain", "حفظ البصمة والقواعد", 6)
}

data class StudyStageProgress(
    val stage: StudyStageId,
    val status: String, // "pending" | "running" | "done" | "error"
    val progressPct: Int,
    val detailAr: String = ""
)

/**
 * Reusable Quantitative Cinematic Style Profile extracted from a Reference Film
 * (NO copied footage or copyrighted audio — strictly general stylistic values!)
 */
data class ReferenceStyleProfile(
    val refId: String,
    val title: String,
    val school: CinemaSchool,
    // 1) Editing Style
    val avgShotLengthSec: Float,
    val cutRatePerMin: Float,
    val pacingId: String,
    val transitionDensity: Float,
    val preferredTransitionId: String,
    val introStyleAr: String,
    val climaxPositionRatio: Float,
    val outroStyleAr: String,
    // 2) Cinematography Style
    val dominantShotSizeAr: String,
    val cameraMotionStyleAr: String,
    val avgCompositionScore: Int,
    val zoomTendency: Float,
    val avgSharpness: Int,
    // 3) Color Style
    val avgBrightness: Int,
    val avgSaturation: Int,
    val avgContrast: Float,
    val warmthBias: Float,
    val shadowToneAr: String,
    val highlightToneAr: String,
    val skinTonePresence: Float,
    val recommendedStyleId: String,
    // 4) Audio Style
    val estimatedBpm: Int,
    val audioDynamicRange: Float,
    val usesSilenceBreath: Boolean,
    val audioSummaryAr: String,
    // 5) Creative Style
    val emotionalArcSummaryAr: String,
    val hookStrength: Int,
    val reportSummaryAr: String,
    val analyzedAtMs: Long
)

/**
 * Every rule links directly via foreign key (sourceRefId) to its exact Reference Film!
 */
data class ExtractedCinemaRule(
    val id: String,
    val sourceRefId: String,
    val school: CinemaSchool,
    val sourceRefTitle: String,
    val categoryAr: String, // "مونتاج" | "ألوان" | "انتقالات" | "قصة" | "صوت" | "ملاحظة المصور"
    val ruleTextAr: String,
    val tags: String = "",
    val confidencePct: Int
)

data class ReferenceFilmItem(
    val id: String,
    val uriString: String,
    val isExternalLink: Boolean,
    val fileName: String,
    val displayTitle: String,
    val description: String,
    val userLikedNotes: String,
    val school: CinemaSchool,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val fps: Int,
    val thumbnailPath: String?,
    val isFavorite: Boolean = false,
    val status: StudyStatus = StudyStatus.QUEUED,
    val progressPct: Int = 0,
    val errorMsg: String? = null,
    val similarToRefTitle: String? = null,
    val profile: ReferenceStyleProfile? = null,
    val stages: List<StudyStageProgress> = emptyList(),
    val addedAtMs: Long = System.currentTimeMillis()
) {
    /**
     * Never display ugly technical filenames like "mp4.160623" or "VID_20261227_160623.mp4"!
     */
    val cleanTitleAr: String
        get() {
            val raw = displayTitle.trim()
            val looksTechnical = raw.isBlank() ||
                raw.matches(Regex("^(VID|MOV|IMG|PXL|MP4|\\d)[_\\-.\\d\\s]*(\\.mp4|\\.mov|\\.webm)?$", RegexOption.IGNORE_CASE)) ||
                raw.endsWith(".mp4", true) && raw.length <= 16
            return if (!looksTechnical) raw.substringBeforeLast(".") else "فيلم مرجعي • ${school.shortLabelAr}"
        }
}

/**
 * Pro Mix Cinematic Styles (7 independent reference slots + 0..100% weight each!)
 * Leaving any slot null keeps it on Automatic.
 */
data class StyleMixConfig(
    val colorRefId: String? = null,
    val colorWeight: Float = 0.85f,
    val transitionRefId: String? = null,
    val transitionWeight: Float = 0.70f,
    val pacingRefId: String? = null,
    val pacingWeight: Float = 0.80f,
    val storyRefId: String? = null,
    val storyWeight: Float = 0.80f,
    val audioRefId: String? = null,
    val audioWeight: Float = 0.75f,
    val motionRefId: String? = null,
    val motionWeight: Float = 0.65f,
    val fxRefId: String? = null,
    val fxWeight: Float = 0.50f
)

data class MixConflictNote(
    val severity: String, // "conflict" | "tip" | "ok"
    val messageAr: String,
    val suggestionAr: String
)

data class MixPreviewSummary(
    val style: CinematicStyle,
    val pacing: EditPacing,
    val transitionIntensity: TransitionIntensity,
    val musicTrack: BuiltinMusicTrack,
    val zoomIntensity: Float,
    val halationAmount: Float,
    val bloomAmount: Float,
    val cinemaBars: Boolean,
    val smartHook: Boolean,
    val conflicts: List<MixConflictNote>,
    val summaryAr: String
)

data class CinematicPreset(
    val id: String,
    val name: String,
    val descAr: String,
    val mix: StyleMixConfig,
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class AcademyUsageMode(val id: String, val labelAr: String) {
    OFF("off", "بدون مدرسة"),
    AUTO_BEST("auto_best", "أفضل أسلوب مناسب"),
    SCHOOL("school", "مدرسة محددة"),
    SINGLE_REF("single_ref", "مرجع واحد"),
    MIX_STYLES("mix", "دمج عدة أساليب");

    companion object {
        fun fromId(id: String?): AcademyUsageMode = entries.firstOrNull { it.id == id } ?: AUTO_BEST
    }
}

/**
 * 100% REAL counters queried directly from SQLite tables (ZERO fake or double-counted stats!)
 */
data class DirectorsBrainStats(
    val studiedFilmsCount: Int,        // COUNT(*) reference_films WHERE status='completed' AND profile EXISTS
    val editingStylesCount: Int,       // COUNT(*) style_profiles
    val colorFingerprintsCount: Int,   // COUNT(DISTINCT recommended_style_id) from style_profiles
    val transitionRulesCount: Int,     // COUNT(*) cinema_rules WHERE category='انتقالات'
    val storyPatternsCount: Int,       // COUNT(*) cinema_rules WHERE category='قصة'
    val totalRulesCount: Int,          // COUNT(*) cinema_rules
    val builtInLutsCount: Int,         // Real bundled .cube files in assets/luts/
    val userImportedLutsCount: Int,    // COUNT(*) user imported/custom LUTs in SQLite
    val schoolsWithRefsCount: Int,     // COUNT(DISTINCT school_id) studied
    val presetsCount: Int,             // COUNT(*) cinematic_presets
    val recentRules: List<ExtractedCinemaRule>,
    val lastStudyUpdateMs: Long,
    val lastLutUpdateMs: Long
)

data class SchoolReadinessRow(
    val school: CinemaSchool,
    val studiedCount: Int,
    val statusAr: String // "قوية" | "بداية" | "تحتاج مراجع"
)

data class AcademyReadinessReport(
    val learnedAreasAr: List<String>,
    val missingAreasAr: List<String>,
    val schoolRows: List<SchoolReadinessRow>,
    val recommendationAr: String
)

// =====================================================================
// GLOBAL CINEMATIC LUT LIBRARY
// =====================================================================

enum class LutCategory(val id: String, val labelAr: String) {
    CINEMATIC("cinematic", "CINEMATIC"),
    NATURE("nature", "NATURE"),
    WEDDING("wedding", "WEDDING"),
    TRAVEL("travel", "TRAVEL"),
    INDOOR("indoor", "INDOOR"),
    NIGHT("night", "NIGHT"),
    COMMERCIAL("commercial", "COMMERCIAL"),
    CUSTOM("custom", "CUSTOM");

    companion object {
        fun fromId(id: String?): LutCategory = entries.firstOrNull { it.id == id } ?: CINEMATIC
    }
}

enum class LutFormat(val id: String, val ext: String) {
    BUILTIN_SHADER("builtin", "shader"),
    CUBE("cube", "cube"),
    THREEDL("3dl", "3dl")
}

data class LutLicenseInfo(
    val sourceName: String,
    val sourceUrl: String,
    val author: String,
    val licenseType: String,
    val commercialAllowed: Boolean,
    val redistributionAllowed: Boolean,
    val priceLabel: String,
    val importedAtMs: Long
)

data class LutLibraryItem(
    val id: String,
    val name: String,
    val category: LutCategory,
    val format: LutFormat,
    val descriptionAr: String,
    val previewColors: List<Long>,
    val mappedStyleId: String,
    val localFilePath: String?,       // absolute path OR "asset://luts/<id>.cube"
    val isFavorite: Boolean = false,
    val isImportedByUser: Boolean = false,
    val isGeneratedCustom: Boolean = false,
    val license: LutLicenseInfo
)

data class LutSourceDirectoryEntry(
    val name: String,
    val url: String,
    val descAr: String,
    val licenseSummaryAr: String,
    val supportedFormats: String,
    val hasOfficialFreePack: Boolean
)

data class CustomLutSpec(
    val name: String = "My Cinema Look",
    val promptAr: String = "",
    val warmth: Float = 0.10f,
    val contrast: Float = 1.12f,
    val saturation: Float = 1.06f,
    val shadowLift: Float = 0.03f,
    val skyBlueShift: Float = 0.06f,
    val greenNatural: Float = 0.04f,
    val skinProtect: Boolean = true
)
