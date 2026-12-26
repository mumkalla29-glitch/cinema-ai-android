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
        descAr = "يختار التلوين الأنسب بناءً على تحليل الإضاءة",
        gradientColors = listOf(0xFF2C3E50, 0xFFE8A838, 0xFF1F6F78)
    ),
    WARM_FILM(
        id = "warm_film",
        labelAr = "سينمائي دافئ",
        descAr = "دفء فيلمي كلاسيكي وظلال غنية",
        gradientColors = listOf(0xFF3B2416, 0xFFB86F34, 0xFFF0B86E)
    ),
    TEAL_ORANGE(
        id = "teal_orange",
        labelAr = "تيل وأورانج",
        descAr = "طابع أفلام السينما الكبرى بعمق لوني",
        gradientColors = listOf(0xFF0D3B46, 0xFF1D7874, 0xFFE57A34)
    ),
    MOODY_NOIR(
        id = "moody_noir",
        labelAr = "دراما داكنة",
        descAr = "تباين عميق وألوان هادئة درامية",
        gradientColors = listOf(0xFF10141C, 0xFF273245, 0xFF5D6E85)
    ),
    NATURAL(
        id = "natural",
        labelAr = "طبيعي نقي",
        descAr = "تصحيح ألوان متوازن يحافظ على الواقعية",
        gradientColors = listOf(0xFF34495E, 0xFF6B8E78, 0xFFD8D5C5)
    ),
    GOLDEN_HOUR(
        id = "golden_hour",
        labelAr = "ذهبي غروبي",
        descAr = "توهج ذهبي دافئ للسفر واللقطات الخارجية",
        gradientColors = listOf(0xFF5A2A12, 0xFFD97706, 0xFFFDE08D)
    ),
    BW_CLASSIC(
        id = "bw_classic",
        labelAr = "أبيض وأسود",
        descAr = "سينما أحادية اللون عالية التباين",
        gradientColors = listOf(0xFF09090B, 0xFF52525B, 0xFFE4E4E7)
    );

    companion object {
        fun fromId(id: String?): CinematicStyle = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class ExportQuality(val id: String, val labelAr: String, val longEdge: Int) {
    Q720P("720p", "720p (سريع)", 1280),
    Q1080P("1080p", "1080p (احترافي)", 1920),
    Q4K("4k", "4K (فائق الدقة)", 3840)
}

enum class AspectChoice(val id: String, val labelAr: String) {
    AUTO("auto", "تلقائي (حسب الأغلبية)"),
    VERTICAL("9:16", "عمودي 9:16 (Reels)"),
    HORIZONTAL("16:9", "أفقي 16:9 (YouTube)"),
    SQUARE("1:1", "مربع 1:1")
}

enum class EditPacing(val id: String, val labelAr: String, val maxClipSec: Float, val minClipSec: Float) {
    DYNAMIC("dynamic", "ديناميكي سريع", 5.5f, 2.0f),
    BALANCED("balanced", "سينمائي متوازن", 8.5f, 3.0f),
    CALM("calm", "هادئ وتأملي", 12.0f, 4.0f)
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
    val userOrder: Int,
    val displayName: String,
    val sourceDurationMs: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val speed: Float,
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
        get() = ((trimEndMs - trimStartMs) / speed.coerceAtLeast(0.5f)).toLong().coerceAtLeast(400L)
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
    val musicUriString: String?,
    val musicTitle: String?,
    val clips: List<ClipEditDecision>,
    val validationPassed: Boolean,
    val validationChecks: List<String>
) {
    val totalDurationMs: Long
        get() = clips.sumOf { it.effectiveDurationMs }
}

data class ProjectSettings(
    val style: CinematicStyle = CinematicStyle.AUTO,
    val quality: ExportQuality = ExportQuality.Q1080P,
    val aspectChoice: AspectChoice = AspectChoice.AUTO,
    val pacing: EditPacing = EditPacing.BALANCED,
    val keepOriginalAudio: Boolean = true,
    val enableSpeedEffects: Boolean = true,
    val enableColorGrading: Boolean = true,
    val allowGeminiAnalysis: Boolean = false, // Strict privacy opt-in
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
