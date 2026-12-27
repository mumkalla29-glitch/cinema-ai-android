package com.cinemaai.app.model

enum class CinematicStyle(
    val id: String,
    val labelAr: String,
    val descAr: String,
    val gradientColors: List<Long>
) {
    AUTO(
        id = "auto",
        labelAr = "تلقائي ذكي",
        descAr = "يختار التلوين الأنسب لكل مشروع",
        gradientColors = listOf(0xFF0D3B46, 0xFFE8A838, 0xFF3B2416)
    ),
    TEAL_ORANGE(
        id = "teal_orange",
        labelAr = "تيل وأورانج",
        descAr = "طابع أفلام هوليوود (ظلال زرقاء/هايلايت دافئ)",
        gradientColors = listOf(0xFF0B3D4A, 0xFF1E7B78, 0xFFEC7C2E)
    ),
    WARM_FILM(
        id = "warm_film",
        labelAr = "كوداك دافئ",
        descAr = "دفء فيلمي كلاسيكي وظلال مرفوعة",
        gradientColors = listOf(0xFF3B2416, 0xFFB86F34, 0xFFF2BE72)
    ),
    MOODY_NOIR(
        id = "moody_noir",
        labelAr = "دراما داكنة",
        descAr = "ظلال عميقة وتباين سينمائي جريء",
        gradientColors = listOf(0xFF0D111A, 0xFF263348, 0xFF60748E)
    ),
    GOLDEN_HOUR(
        id = "golden_hour",
        labelAr = "ذهبي غروبي",
        descAr = "توهج ذهبي للسفر واللقطات الخارجية",
        gradientColors = listOf(0xFF5A2A12, 0xFFD97706, 0xFFFDE08D)
    ),
    BW_CLASSIC(
        id = "bw_classic",
        labelAr = "أبيض وأسود",
        descAr = "سينما كلاسيكية عالية التباين",
        gradientColors = listOf(0xFF070709, 0xFF52525B, 0xFFE4E4E7)
    ),
    NATURAL(
        id = "natural",
        labelAr = "طبيعي احترافي",
        descAr = "تباين نقي وألوان متوازنة",
        gradientColors = listOf(0xFF34495E, 0xFF6B8E78, 0xFFD8D5C5)
    );

    companion object {
        fun fromId(id: String?): CinematicStyle = entries.firstOrNull { it.id == id } ?: TEAL_ORANGE
    }
}

enum class BuiltinMusicTrack(
    val id: String,
    val labelAr: String,
    val moodAr: String,
    val rawResName: String
) {
    EPIC_HORIZON("epic_horizon", "أفق ملحمي", "ملهم وواسع", "track_epic_horizon"),
    GOLDEN_DRAMA("golden_drama", "دراما ذهبية", "دافئ وعاطفي", "track_golden_drama"),
    MIDNIGHT_PULSE("midnight_pulse", "نبض سريع", "حماسي للحركة", "track_midnight_pulse"),
    CUSTOM("custom", "من جهازي", "موسيقى مخصصة", ""),
    NONE("none", "بدون موسيقى", "صوت أصلي فقط", "");

    companion object {
        fun fromId(id: String?): BuiltinMusicTrack = entries.firstOrNull { it.id == id } ?: EPIC_HORIZON
    }
}

enum class TransitionKind(val id: String, val labelAr: String) {
    DIP_BLACK("dip_black", "تلاشي عبر الأسود"),
    FLASH("flash", "وميض سينمائي"),
    NONE("none", "قطع مباشر")
}

enum class ExportQuality(val id: String, val labelAr: String, val longEdge: Int) {
    Q720P("720p", "720p (سريع)", 1280),
    Q1080P("1080p", "1080p (احترافي)", 1920),
    Q4K("4k", "4K (فائق الدقة)", 3840)
}

enum class AspectChoice(val id: String, val labelAr: String) {
    AUTO("auto", "تلقائي"),
    VERTICAL("9:16", "عمودي 9:16"),
    HORIZONTAL("16:9", "أفقي 16:9"),
    SQUARE("1:1", "مربع 1:1")
}

enum class EditPacing(val id: String, val labelAr: String, val maxClipSec: Float, val minClipSec: Float) {
    DYNAMIC("dynamic", "حماسي سريع", 4.2f, 1.8f),
    BALANCED("balanced", "سينمائي متوازن", 6.2f, 2.5f),
    CALM("calm", "هادئ وتأملي", 9.0f, 3.5f)
}

data class ClipItem(
    val id: String,
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotation: Int,
    val fps: Int,
    val hasAudio: Boolean,
    val mimeType: String,
    val thumbnailPath: String?,
    val userOrder: Int
) {
    val orientationAr: String
        get() = when {
            width > height * 1.05f -> "أفقي"
            height > width * 1.05f -> "عمودي"
            else -> "مربع"
        }

    val resolutionLabel: String
        get() {
            val maxDim = maxOf(width, height)
            return when {
                maxDim >= 3600 -> "4K"
                maxDim >= 1800 -> "1080p"
                maxDim >= 1200 -> "720p"
                else -> "SD"
            }
        }
}

data class ClipAnalysis(
    val clipId: String,
    val userOrder: Int,
    val avgBrightness: Int,
    val avgSaturation: Int,
    val motionScore: Int,
    val shakeScore: Int,
    val sharpnessScore: Int,
    val peakTimeMs: Long,
    val exposureOffset: Float,
    val duplicateOfOrder: Int?,
    val lightingLabelAr: String,
    val sceneTypeAr: String,
    val shotTypeAr: String,
    val suggestedTrimStartMs: Long,
    val suggestedTrimEndMs: Long,
    val slowMoCandidate: Boolean,
    val fastMoCandidate: Boolean,
    val recommendedStyleId: String,
    val directorNoteAr: String,
    val analyzedBy: String
)

data class ClipEditDecision(
    val clipId: String,
    val shotIndex: Int,
    val shotLabelAr: String,
    val userOrder: Int,
    val displayName: String,
    val sourceDurationMs: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val speed: Float,
    val zoomStart: Float,
    val zoomEnd: Float,
    val zoomLabelAr: String,
    val fadeInMs: Long,
    val fadeOutMs: Long,
    val flashInMs: Long,
    val transitionKind: TransitionKind,
    val styleId: String,
    val exposureOffset: Float,
    val sceneTypeAr: String,
    val shotTypeAr: String,
    val lightingScore: Int,
    val sharpnessScore: Int,
    val analyzedBy: String,
    val directorNoteAr: String,
    val issues: List<String> = emptyList()
) {
    val effectiveDurationMs: Long
        get() = ((trimEndMs - trimStartMs) / speed.coerceAtLeast(0.5f)).toLong().coerceAtLeast(450L)
}

data class EditPlan(
    val engine: String,
    val privacyNoteAr: String,
    val directorSummaryAr: String,
    val style: CinematicStyle,
    val targetWidth: Int,
    val targetHeight: Int,
    val aspectLabel: String,
    val pacing: EditPacing,
    val keepOriginalAudio: Boolean,
    val musicTrack: BuiltinMusicTrack,
    val musicUriString: String?,
    val musicTitle: String?,
    val enableCameraMotion: Boolean,
    val enableTransitions: Boolean,
    val enableFilmLook: Boolean,
    val enableCinemaBars: Boolean,
    val rawClipCount: Int,
    val clips: List<ClipEditDecision>,
    val validationPassed: Boolean,
    val validationChecks: List<String>
) {
    val totalDurationMs: Long
        get() = clips.sumOf { it.effectiveDurationMs }
}

data class ProjectSettings(
    val style: CinematicStyle = CinematicStyle.TEAL_ORANGE,
    val quality: ExportQuality = ExportQuality.Q1080P,
    val aspectChoice: AspectChoice = AspectChoice.AUTO,
    val pacing: EditPacing = EditPacing.BALANCED,
    val musicTrack: BuiltinMusicTrack = BuiltinMusicTrack.EPIC_HORIZON,
    val keepOriginalAudio: Boolean = true,
    val enableSpeedEffects: Boolean = true,
    val enableColorGrading: Boolean = true,
    val enableCameraMotion: Boolean = true,
    val enableTransitions: Boolean = true,
    val enableFilmLook: Boolean = true,
    val enableCinemaBars: Boolean = false,
    val allowGeminiAnalysis: Boolean = false,
    val musicUriString: String? = null,
    val musicTitle: String? = null
)

data class ExportResult(
    val galleryUriString: String,
    val fileName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val plan: EditPlan
)

sealed interface PipelineState {
    data object Idle : PipelineState
    data class Running(
        val stageLabelAr: String,
        val progressPercent: Int,
        val detailAr: String = ""
    ) : PipelineState
    data class Success(val result: ExportResult) : PipelineState
    data class Error(val messageAr: String, val canRetryWithSavedPlan: Boolean = false) : PipelineState
}
