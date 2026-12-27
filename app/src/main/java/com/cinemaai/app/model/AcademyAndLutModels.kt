package com.cinemaai.app.model

/**
 * AI FILM ACADEMY — 10 Independent Cinema Schools
 */
enum class CinemaSchool(val id: String, val labelAr: String, val descAr: String) {
    WEDDING("wedding", "Wedding Cinema School", "مدرسة أفلام الأعراس والمناسبات"),
    NATURE("nature", "Nature Cinema School", "مدرسة الطبيعة والمناظر الخلابة"),
    TRAVEL("travel", "Travel Cinema School", "مدرسة الرحلات والسياحة"),
    ADVENTURE("adventure", "Adventure Cinema School", "مدرسة المغامرات والخرجات الشبابية"),
    HOLLYWOOD("hollywood", "Hollywood Cinema School", "مدرسة السينما الهوليوودية الملحمية"),
    COMMERCIAL("commercial", "Commercial Cinema School", "مدرسة الإعلانات الفاخرة والمنتجات"),
    DOCUMENTARY("documentary", "Documentary Cinema School", "مدرسة الأفلام الوثائقية والسرد الواقعي"),
    AUTOMOTIVE("automotive", "Automotive Cinema School", "مدرسة تصوير السيارات والحركة"),
    LUXURY("luxury", "Luxury Film School", "مدرسة الأفلام الفاخرة والأزياء"),
    EMOTIONAL("emotional", "Emotional Storytelling School", "مدرسة السرد العاطفي والإنساني");

    companion object {
        fun fromId(id: String?): CinemaSchool = entries.firstOrNull { it.id == id } ?: HOLLYWOOD
    }
}

enum class StudyStatus(val id: String, val labelAr: String) {
    QUEUED("queued", "في قائمة الانتظار"),
    STUDYING("studying", "جاري الدراسة..."),
    COMPLETED("completed", "مكتمل ومدروس"),
    PAUSED("paused", "متوقف مؤقتًا"),
    ERROR("error", "تعذّر التحليل")
}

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
    val climaxPositionRatio: Float, // 0..1
    val outroStyleAr: String,
    // 2) Cinematography Style
    val dominantShotSizeAr: String,
    val cameraMotionStyleAr: String,
    val avgCompositionScore: Int,
    val zoomTendency: Float, // 0..1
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

data class ExtractedCinemaRule(
    val id: String,
    val school: CinemaSchool,
    val sourceRefTitle: String,
    val categoryAr: String, // "مونتاج" | "ألوان" | "انتقالات" | "قصة" | "صوت"
    val ruleTextAr: String,
    val confidencePct: Int
)

data class ReferenceFilmItem(
    val id: String,
    val uriString: String,       // local content:// or optional allowed URL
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
    val addedAtMs: Long = System.currentTimeMillis()
)

/**
 * Mix Cinematic Styles (Section 6): pick separate references for Color, Transitions, Pacing, and Story!
 */
data class StyleMixConfig(
    val colorRefId: String? = null,
    val colorWeight: Float = 0.85f,
    val transitionRefId: String? = null,
    val transitionWeight: Float = 0.75f,
    val pacingRefId: String? = null,
    val pacingWeight: Float = 0.80f,
    val storyRefId: String? = null,
    val storyWeight: Float = 0.80f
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
 * Real Structured Knowledge Memory ("MY DIRECTOR'S BRAIN" — zero fake counters!)
 */
data class DirectorsBrainStats(
    val studiedFilmsCount: Int,
    val editingStylesCount: Int,
    val colorFingerprintsCount: Int,
    val transitionRulesCount: Int,
    val storyPatternsCount: Int,
    val importedLutsCount: Int,
    val schoolsWithRefsCount: Int,
    val recentRules: List<ExtractedCinemaRule>,
    val lastStudyUpdateMs: Long,
    val lastLutUpdateMs: Long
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
    val priceLabel: String, // "مجاني" or "مدفوع/حسب المصدر"
    val importedAtMs: Long
)

data class LutLibraryItem(
    val id: String,
    val name: String,
    val category: LutCategory,
    val format: LutFormat,
    val descriptionAr: String,
    val previewColors: List<Long>,
    val mappedStyleId: String, // built-in CinematicStyle id OR "custom_lut"
    val localFilePath: String?, // verified copied file in filesDir/luts/
    val isFavorite: Boolean = false,
    val isImportedByUser: Boolean = false,
    val isGeneratedCustom: Boolean = false,
    val license: LutLicenseInfo
)

/**
 * Trusted legal external LUT discovery sources (NO scraping, official links only!)
 */
data class LutSourceDirectoryEntry(
    val name: String,
    val url: String,
    val descAr: String,
    val licenseSummaryAr: String,
    val supportedFormats: String,
    val hasOfficialFreePack: Boolean
)

/**
 * Parameters for My Custom LUT Generator (exports real valid .cube 3D LUT file!)
 */
data class CustomLutSpec(
    val name: String = "My Cinema Look",
    val promptAr: String = "",
    val warmth: Float = 0.10f,        // -0.35..+0.35
    val contrast: Float = 1.12f,      // 0.85..1.40
    val saturation: Float = 1.06f,    // 0.0..1.45
    val shadowLift: Float = 0.03f,    // 0.0..0.12
    val skyBlueShift: Float = 0.06f,  // -0.25..+0.25
    val greenNatural: Float = 0.04f,  // -0.20..+0.20
    val skinProtect: Boolean = true
)
