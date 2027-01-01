package com.cinemaai.app.model

/**
 * Top-level navigation hubs inside CINEMA AI Studio v3.0
 */
enum class StudioTab(val id: String, val labelAr: String) {
    PROJECT("project", "المشروع"),
    CAMERA("camera", "الكاميرا"),
    DIRECTOR("director", "المخرج"),
    HOLLYWOOD("hollywood", "هوليوود"),
    ACADEMY("academy", "المدرسة"),
    COLOR_AUDIO("color_audio", "الألوان"),
    TIMELINE("timeline", "تايم لاين"),
    EXPORT("export", "التصدير")
}

/**
 * Section 4: 10 real AI Production Modes tailored to photographer workflows
 */
enum class ProductionMode(
    val id: String,
    val labelAr: String,
    val descAr: String,
    val defaultStyleId: String,
    val defaultPacingId: String,
    val defaultMusicId: String,
    val defaultMusicVol: Float,
    val defaultOriginalVol: Float,
    val defaultSfxVol: Float,
    val preserveChronology: Boolean,
    val smartHookDefault: Boolean,
    val transitionDensity: Float, // 0..1 restraint factor (lower = more hard cuts!)
    val zoomIntensity: Float,
    val slowMoBias: Float,
    val enableCinemaBars: Boolean
) {
    AUTO_DIRECTOR(
        id = "auto_director",
        labelAr = "تلقائي AI Director",
        descAr = "يحلل اللقطات ويختار بنفسه الأسلوب والألوان والموسيقى والإيقاع",
        defaultStyleId = "auto",
        defaultPacingId = "balanced",
        defaultMusicId = "epic_horizon",
        defaultMusicVol = 0.72f,
        defaultOriginalVol = 0.38f,
        defaultSfxVol = 0.45f,
        preserveChronology = true,
        smartHookDefault = false,
        transitionDensity = 0.35f,
        zoomIntensity = 0.55f,
        slowMoBias = 0.55f,
        enableCinemaBars = false
    ),
    NATURE_TRAVEL(
        id = "nature_travel",
        labelAr = "الطبيعة والسياحة",
        descAr = "ألوان غنية للسماء والبحر والجبال، لقطات واسعة وحركة بطيئة ملهمة",
        defaultStyleId = "tropical_nature",
        defaultPacingId = "calm",
        defaultMusicId = "nature_serene",
        defaultMusicVol = 0.78f,
        defaultOriginalVol = 0.30f,
        defaultSfxVol = 0.35f,
        preserveChronology = false,
        smartHookDefault = true,
        transitionDensity = 0.32f,
        zoomIntensity = 0.65f,
        slowMoBias = 0.75f,
        enableCinemaBars = true
    ),
    WEDDING_EVENTS(
        id = "wedding_events",
        labelAr = "الأعراس والمناسبات",
        descAr = "ألوان دافئة تحمي البشرة، إبراز الابتسامات والمشاعر وتسلسل زمني راقٍ",
        defaultStyleId = "wedding_luxury",
        defaultPacingId = "calm",
        defaultMusicId = "wedding_romance",
        defaultMusicVol = 0.68f,
        defaultOriginalVol = 0.52f,
        defaultSfxVol = 0.20f,
        preserveChronology = true,
        smartHookDefault = false,
        transitionDensity = 0.28f,
        zoomIntensity = 0.40f,
        slowMoBias = 0.85f,
        enableCinemaBars = false
    ),
    ADVENTURE_YOUTH(
        id = "adventure_youth",
        labelAr = "الخرجات والمغامرات",
        descAr = "مونتاج سريع وحماسي، مزامنة مع الإيقاع، زوم ديناميكي وانتقالات حركية",
        defaultStyleId = "teal_orange",
        defaultPacingId = "dynamic",
        defaultMusicId = "adventure_drive",
        defaultMusicVol = 0.80f,
        defaultOriginalVol = 0.45f,
        defaultSfxVol = 0.65f,
        preserveChronology = false,
        smartHookDefault = true,
        transitionDensity = 0.58f,
        zoomIntensity = 0.85f,
        slowMoBias = 0.45f,
        enableCinemaBars = false
    ),
    INDOOR(
        id = "indoor",
        labelAr = "التصوير الداخلي",
        descAr = "تصحيح الإضاءة وتوازن الأبيض، تقليل الضوضاء وتحسين الظلال بهدوء",
        defaultStyleId = "indoor_soft_light",
        defaultPacingId = "balanced",
        defaultMusicId = "golden_drama",
        defaultMusicVol = 0.60f,
        defaultOriginalVol = 0.58f,
        defaultSfxVol = 0.22f,
        preserveChronology = true,
        smartHookDefault = false,
        transitionDensity = 0.22f,
        zoomIntensity = 0.35f,
        slowMoBias = 0.35f,
        enableCinemaBars = false
    ),
    DAILY_VLOG(
        id = "daily_vlog",
        labelAr = "الفلوقات اليومية",
        descAr = "الحفاظ على الحوار والأصوات الطبيعية، حذف الفترات المملة وموسيقى خفيفة",
        defaultStyleId = "clean_natural",
        defaultPacingId = "balanced",
        defaultMusicId = "nature_serene",
        defaultMusicVol = 0.32f,
        defaultOriginalVol = 0.92f,
        defaultSfxVol = 0.25f,
        preserveChronology = true,
        smartHookDefault = true,
        transitionDensity = 0.18f,
        zoomIntensity = 0.35f,
        slowMoBias = 0.20f,
        enableCinemaBars = false
    ),
    LUXURY_CINEMA(
        id = "luxury_cinema",
        labelAr = "سينمائي فاخر",
        descAr = "تلوين فيلمي عميق، بناء قصة متدرج، أشرطة سينمائية وحركة مدروسة",
        defaultStyleId = "cinematic_warm",
        defaultPacingId = "calm",
        defaultMusicId = "epic_horizon",
        defaultMusicVol = 0.76f,
        defaultOriginalVol = 0.32f,
        defaultSfxVol = 0.55f,
        preserveChronology = false,
        smartHookDefault = true,
        transitionDensity = 0.30f,
        zoomIntensity = 0.55f,
        slowMoBias = 0.80f,
        enableCinemaBars = true
    ),
    BEAT_SYNC(
        id = "beat_sync",
        labelAr = "الإنتاج الإيقاعي",
        descAr = "ربط القص والزوم والانتقالات والسرعات بنبضات الموسيقى والذروة Drop",
        defaultStyleId = "urban_night",
        defaultPacingId = "dynamic",
        defaultMusicId = "midnight_pulse",
        defaultMusicVol = 0.88f,
        defaultOriginalVol = 0.20f,
        defaultSfxVol = 0.65f,
        preserveChronology = false,
        smartHookDefault = true,
        transitionDensity = 0.52f,
        zoomIntensity = 0.85f,
        slowMoBias = 0.40f,
        enableCinemaBars = false
    ),
    DOCUMENTARY(
        id = "documentary",
        labelAr = "النمط الوثائقي",
        descAr = "التركيز على القصة والأصوات الحقيقية والقطع المباشر الاحترافي",
        defaultStyleId = "documentary_look",
        defaultPacingId = "calm",
        defaultMusicId = "desert_oriental",
        defaultMusicVol = 0.44f,
        defaultOriginalVol = 0.86f,
        defaultSfxVol = 0.25f,
        preserveChronology = true,
        smartHookDefault = false,
        transitionDensity = 0.14f,
        zoomIntensity = 0.30f,
        slowMoBias = 0.30f,
        enableCinemaBars = false
    ),
    CUSTOM(
        id = "custom",
        labelAr = "نمط مخصص",
        descAr = "تحكم كامل بجميع العناصر أو وجّه المونتاج بأوامر عربية مباشرة",
        defaultStyleId = "cinematic_warm",
        defaultPacingId = "balanced",
        defaultMusicId = "epic_horizon",
        defaultMusicVol = 0.72f,
        defaultOriginalVol = 0.42f,
        defaultSfxVol = 0.45f,
        preserveChronology = true,
        smartHookDefault = false,
        transitionDensity = 0.35f,
        zoomIntensity = 0.55f,
        slowMoBias = 0.55f,
        enableCinemaBars = false
    );

    companion object {
        fun fromId(id: String?): ProductionMode = entries.firstOrNull { it.id == id } ?: AUTO_DIRECTOR
    }
}

/**
 * Section 13: 3 Control Levels
 */
enum class ControlLevel(val id: String, val labelAr: String, val descAr: String) {
    FULL_AUTO("full_auto", "تلقائي بالكامل", "المخرج الذكي يتخذ جميع القرارات عنك"),
    SMART_ASSIST("smart_assist", "ذكي مع تحكم جزئي", "قرارات ذكية مع تعديل النمط والموسيقى والألوان"),
    PRO_MANUAL("pro_manual", "احترافي يدوي", "تحكم كامل في كل إعداد ومسار ولقطة")
}

/**
 * Section 8: 14 Cinematic Color Looks + Auto + Custom .cube LUT + Classic B&W
 */
enum class CinematicStyle(
    val id: String,
    val labelAr: String,
    val descAr: String,
    val gradientColors: List<Long>
) {
    AUTO("auto", "تلقائي ذكي", "يختار الهوية اللونية الأنسب للمشاهد", listOf(0xFF0D3B46, 0xFFE8A838, 0xFF3B2416)),
    CINEMATIC_WARM("cinematic_warm", "سينمائي دافئ", "تباين فيلمي غني وظلال دافئة أنيقة", listOf(0xFF2B1C14, 0xFF9C6032, 0xFFF4C989)),
    TEAL_ORANGE("teal_orange", "تيل وأورانج", "طابع أفلام هوليوود الشهير", listOf(0xFF0B3D4A, 0xFF1E7B78, 0xFFEC7C2E)),
    WEDDING_LUXURY("wedding_luxury", "فخامة الأعراس", "بشرة ناعمة، إضاءة عاجية دافئة وراقية", listOf(0xFF4A3B32, 0xFFBFA084, 0xFFF8EDE3)),
    GOLDEN_HOUR("golden_hour", "الساعة الذهبية", "توهج شمس الغروب للرحلات والذكريات", listOf(0xFF5A2A12, 0xFFD97706, 0xFFFDE08D)),
    TROPICAL_NATURE("tropical_nature", "طبيعة استوائية", "خضرة نضرة وسماء مشرقة متوازنة", listOf(0xFF0E3D2E, 0xFF1D8A6B, 0xFF8CD9B7)),
    OCEAN_BLUE("ocean_blue", "أزرق المحيط", "إبراز البحر والسماء بعمق سينمائي", listOf(0xFF0A243F, 0xFF1A659E, 0xFF7FD1EC)),
    DESERT_CINEMA("desert_cinema", "سينما الصحراء", "درجات رملية وبرونزية مهيبة للجبال والوديان", listOf(0xFF422917, 0xFFA66F3A, 0xFFEED1A4)),
    MOODY_CINEMATIC("moody_cinematic", "دراما داكنة", "ظلال عميقة وأجواء مشحونة بالغموض", listOf(0xFF0D111A, 0xFF263348, 0xFF60748E)),
    FILM_LOOK("film_look", "مظهر فيلم 35mm", "حبيبات ناعمة وتدرج ألوان كلاسيكي", listOf(0xFF23221F, 0xFF7C6B57, 0xFFDCD3C2)),
    VINTAGE_FILM("vintage_film", "فيلم عتيق", "ذكريات دافئة بلمسة باهتة أنيقة", listOf(0xFF3E3125, 0xFF9F8467, 0xFFE5D2B5)),
    URBAN_NIGHT("urban_night", "ليل المدينة", "نيون بارد وتباين حاد للقطات المسائية", listOf(0xFF0A0F24, 0xFF2D4696, 0xFFCE5A8E)),
    CLEAN_NATURAL("clean_natural", "طبيعي نقي", "وضوح متوازن للفلوقات والحوارات", listOf(0xFF34495E, 0xFF6B8E78, 0xFFD8D5C5)),
    INDOOR_SOFT_LIGHT("indoor_soft_light", "إضاءة داخلية ناعمة", "تصحيح اصفرار القاعات وإبراز الظلال", listOf(0xFF2D2B2F, 0xFF8C8278, 0xFFEFECE6)),
    DOCUMENTARY_LOOK("documentary_look", "طابع وثائقي", "ألوان واقعية عميقة عالية المصداقية", listOf(0xFF1F262A, 0xFF56656E, 0xFFBAC4C8)),
    BW_CLASSIC("bw_classic", "أبيض وأسود", "سينما كلاسيكية عالية التباين", listOf(0xFF070709, 0xFF52525B, 0xFFE4E4E7)),
    CUSTOM_LUT("custom_lut", "ملف LUT (.cube)", "استخدم ملف التلوين الخاص بك", listOf(0xFF1B1933, 0xFF7C4DFF, 0xFFE8A838));

    companion object {
        fun fromId(id: String?): CinematicStyle = when (id) {
            "warm_film" -> CINEMATIC_WARM
            "moody_noir" -> MOODY_CINEMATIC
            "natural" -> CLEAN_NATURAL
            else -> entries.firstOrNull { it.id == id } ?: CINEMATIC_WARM
        }
    }
}

/**
 * V12.2: 6 Organized Music Library Categories (all tracks 100% original & commercially licensed offline!)
 */
enum class MusicCategory(val id: String, val labelAr: String) {
    ALL("all", "الكل"),
    WEDDINGS("weddings", "زواجات"),
    NATURE("nature", "طبيعة"),
    TRAVEL("travel", "سفر"),
    ENERGETIC("energetic", "حماسي"),
    CALM("calm", "هادئ"),
    TURKISH("turkish", "تركي"),
    FAVORITES("favorites", "المفضلة")
}

/**
 * Section 9 + V12.2: Rich 19-Track Built-in Offline Library across 6 Categories + Phone File Picker + Online Licensed API
 */
enum class BuiltinMusicTrack(
    val id: String,
    val labelAr: String,
    val moodAr: String,
    val bpmHint: Int,
    val rawResName: String,
    val licenseInfoAr: String,
    val category: MusicCategory = MusicCategory.ENERGETIC,
    val durationHintSec: Int = 32
) {
    // 1. زواجات (Weddings — 3 مقاطع)
    WEDDING_ROMANCE("wedding_romance", "رومانسية الأعراس", "رومانسي دافئ", 72, "track_wedding_romance", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.WEDDINGS, 28),
    WEDDING_ROYAL("wedding_royal", "زفة ملكية ناعمة", "وتريات وهارب فخم", 76, "track_wedding_royal", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.WEDDINGS, 32),
    WEDDING_WHITE_DREAM("wedding_white_dream", "حلم أبيض", "بيانو ووتريات حالمة", 70, "track_wedding_white_dream", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.WEDDINGS, 32),

    // 2. طبيعة (Nature — 3 مقاطع)
    NATURE_SERENE("nature_serene", "سكينة الطبيعة", "هادئ للطبيعة والسياحة", 68, "track_nature_serene", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.NATURE, 28),
    NATURE_MORNING_MIST("nature_morning_mist", "ضباب الصباح الجبلي", "ناي هادئ وقمم مفتوحة", 66, "track_nature_morning_mist", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.NATURE, 32),
    NATURE_OCEAN_BREEZE("nature_ocean_breeze", "نسيم البحر والغابات", "أمواج ناعمة وهارب", 72, "track_nature_ocean_breeze", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.NATURE, 32),

    // 3. سفر (Travel — 3 مقاطع)
    DESERT_ORIENTAL("desert_oriental", "شرقي وصحراوي", "شرقي وتراثي ملهم", 84, "track_desert_oriental", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.TRAVEL, 28),
    TRAVEL_HORIZON_ROAD("travel_horizon_road", "طريق الأفق المفتوح", "إيقاع رحلات متفائل", 108, "track_travel_horizon_road", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.TRAVEL, 32),
    TRAVEL_GOLDEN_COAST("travel_golden_coast", "الساحل الذهبي", "غيتار مشمس وسفر", 100, "track_travel_golden_coast", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.TRAVEL, 32),

    // 4. حماسي (Energetic — 4 مقاطع)
    EPIC_HORIZON("epic_horizon", "أفق ملحمي", "سينمائي ملهم", 96, "track_epic_horizon", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.ENERGETIC, 30),
    ADVENTURE_DRIVE("adventure_drive", "انطلاقة مغامرة", "حماسي شبابي", 122, "track_adventure_drive", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.ENERGETIC, 26),
    MIDNIGHT_PULSE("midnight_pulse", "نبض ليلي", "إلكتروني وإيقاعي", 128, "track_midnight_pulse", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.ENERGETIC, 30),
    RHYTHM_ONLY("rhythm_only", "إيقاع بدون آلات", "دقات وإيقاع فقط", 100, "track_rhythm_only", "مدمج بدون آلات لحنية — مرخّص", MusicCategory.ENERGETIC, 26),

    // 5. هادئ (Calm — 3 مقاطع)
    GOLDEN_DRAMA("golden_drama", "دراما ذهبية", "عاطفي دافئ", 78, "track_golden_drama", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.CALM, 30),
    CALM_TWILIGHT_PIANO("calm_twilight_piano", "بيانو الغسق الهادئ", "بيانو دافئ وتأملي", 62, "track_calm_twilight_piano", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.CALM, 32),
    CALM_SOFT_MEMORIES("calm_soft_memories", "ذكريات هادئة", "مفاتيح ناعمة ووتريات", 68, "track_calm_soft_memories", "مؤلَّف أصلي مرخّص للاستخدام التجاري", MusicCategory.CALM, 32),

    // 6. تركي (Turkish Maqam — 3 مقاطع أصلية)
    TURKISH_HICAZ_NIGHT("turkish_hicaz_night", "ليل إسطنبول (حجاز)", "عود تركي ودربكة هادئة", 88, "track_turkish_hicaz_night", "مؤلَّف أصلي بمقام حجاز — مرخّص", MusicCategory.TURKISH, 32),
    TURKISH_BAHAR_NEY("turkish_bahar_ney", "ناي الربيع (نهاوند)", "ناي تركي وقانون شاعري", 76, "track_turkish_bahar_ney", "مؤلَّف أصلي بمقام نهاوند — مرخّص", MusicCategory.TURKISH, 32),
    TURKISH_ANATOLIA_SAZ("turkish_anatolia_saz", "أوتار الأناضول (كرد)", "ساز تركي وإيقاع دافئ", 94, "track_turkish_anatolia_saz", "مؤلَّف أصلي بمقام كرد — مرخّص", MusicCategory.TURKISH, 32),

    CUSTOM("custom", "ملف صوت من جهازي", "ملف مخصص أو مرخّص", 0, "", "المصدر حسب اختيار المستخدم", MusicCategory.ALL, 0),
    NONE("none", "بدون موسيقى", "صوت أصلي فقط", 0, "", "لا توجد موسيقى", MusicCategory.ALL, 0);

    companion object {
        fun fromId(id: String?): BuiltinMusicTrack = entries.firstOrNull { it.id == id } ?: EPIC_HORIZON
    }
}

data class OnlineMusicItem(
    val id: String,
    val title: String,
    val artist: String,
    val source: String, // "Jamendo" | "Pixabay" | "Freesound"
    val mood: String,
    val durationSec: Int,
    val streamUrl: String,
    val licenseLabel: String,
    val commercialAllowed: Boolean
)

/**
 * Section 5: Transition Intensity + Full Smart Transition Library
 */
enum class TransitionIntensity(val id: String, val labelAr: String, val factor: Float) {
    AUTO("auto", "تلقائية", -1f),
    NONE("none", "بدون", 0f),
    LIGHT("light", "خفيفة", 0.20f),
    MEDIUM("medium", "متوسطة", 0.45f),
    STRONG("strong", "قوية", 0.80f);

    companion object {
        fun fromId(id: String?): TransitionIntensity = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class TransitionKind(val id: String, val labelAr: String) {
    HARD_CUT("hard_cut", "قطع مباشر ذكي"),
    SMOOTH_ZOOM("smooth_zoom", "Smooth Zoom"),
    ZOOM_IN("zoom_in", "Zoom In"),
    ZOOM_OUT("zoom_out", "Zoom Out"),
    WHIP_PAN("whip_pan", "Whip Pan"),
    MOTION_BLUR("motion_blur", "Motion Blur"),
    MATCH_CUT("match_cut", "Match Cut"),
    CROSS_DISSOLVE("cross_dissolve", "Cross Dissolve"),
    FADE_BLACK("fade_black", "Fade In / Out"),
    LIGHT_LEAK("light_leak", "Light Leak"),
    FLASH("flash", "Flash Transition"),
    MASK_WIPE("mask_wipe", "Mask Transition"),
    SEAMLESS_PUSH("seamless_push", "Seamless Push");

    companion object {
        fun fromId(id: String?): TransitionKind = when (id) {
            "none" -> HARD_CUT
            "dip_black" -> FADE_BLACK
            else -> entries.firstOrNull { it.id == id } ?: HARD_CUT
        }
    }
}

enum class ExportQuality(val id: String, val labelAr: String, val longEdge: Int) {
    Q720P("720p", "720p (سريع)", 1280),
    Q1080P("1080p", "1080p (احترافي)", 1920),
    Q4K("4k", "4K (فائق الدقة)", 3840)
}

enum class ExportFpsChoice(val id: String, val labelAr: String, val fps: Int) {
    AUTO("auto", "تلقائي", 30),
    FPS_24("24", "24 fps سينمائي", 24),
    FPS_30("30", "30 fps قياسي", 30),
    FPS_60("60", "60 fps فائق السلاسة", 60)
}

enum class AspectChoice(val id: String, val labelAr: String) {
    AUTO("auto", "تلقائي"),
    VERTICAL("9:16", "ريلز 9:16"),
    HORIZONTAL("16:9", "يوتيوب 16:9"),
    PORTRAIT_4_5("4:5", "إنستغرام 4:5"),
    SQUARE("1:1", "مربع 1:1")
}

enum class EditPacing(val id: String, val labelAr: String, val maxClipSec: Float, val minClipSec: Float) {
    DYNAMIC("dynamic", "حماسي سريع", 3.6f, 1.4f),
    BALANCED("balanced", "سينمائي متوازن", 5.8f, 2.2f),
    CALM("calm", "هادئ وتأملي", 8.5f, 3.2f)
}

/**
 * Section 14: Multi-Version Production Presets
 */
enum class ExportVersionPreset(
    val id: String,
    val labelAr: String,
    val descAr: String,
    val targetDurationSec: Int, // 0 = full natural length
    val aspectOverride: AspectChoice?,
    val pacingOverride: EditPacing?,
    val musicOverride: BuiltinMusicTrack?,
    val smartHook: Boolean,
    val preserveChronology: Boolean
) {
    MAIN_DIRECTOR("main", "النسخة الرئيسية", "المونتاج الكامل حسب اختيارك", 0, null, null, null, false, true),
    CALM_CINEMATIC("calm_cinema", "سينمائية هادئة", "إيقاع بطيء وألوان دافئة وحركة ناعمة", 0, null, EditPacing.CALM, BuiltinMusicTrack.NATURE_SERENE, false, true),
    FAST_HYPE("fast_hype", "حماسية سريعة", "قص سريع متزامن مع النبضات وزوم ديناميكي", 45, AspectChoice.VERTICAL, EditPacing.DYNAMIC, BuiltinMusicTrack.ADVENTURE_DRIVE, true, false),
    EMOTIONAL_CUT("emotional", "نسخة عاطفية", "تركيز على المشاعر والابتسامات والحركة البطيئة", 60, null, EditPacing.CALM, BuiltinMusicTrack.WEDDING_ROMANCE, false, true),
    SHORT_REEL_30S("reel_30s", "ريلز 30 ثانية", "Smart Hook قوي وإيقاع خاطف للنشر", 30, AspectChoice.VERTICAL, EditPacing.DYNAMIC, BuiltinMusicTrack.MIDNIGHT_PULSE, true, false),
    YOUTUBE_LONG("youtube", "يوتيوب 16:9", "بناء قصة كاملة بنسبة عريضة", 0, AspectChoice.HORIZONTAL, EditPacing.BALANCED, BuiltinMusicTrack.EPIC_HORIZON, false, true),
    TEASER_15S("teaser_15s", "تشويقية 15ث", "أقوى اللقطات الذهبية فقط مع ذروة", 15, AspectChoice.VERTICAL, EditPacing.DYNAMIC, BuiltinMusicTrack.EPIC_HORIZON, true, false),
    STORY_15S("story_15s", "ستوري 15ث", "بداية جذابة سريعة لستوري إنستغرام/واتساب", 15, AspectChoice.VERTICAL, EditPacing.DYNAMIC, BuiltinMusicTrack.ADVENTURE_DRIVE, true, false)
}

/**
 * Section 2 & 3: Story roles & User keep/exclude pin states
 */
enum class StoryRole(val id: String, val labelAr: String) {
    HOOK("hook", "افتتاحية خاطفة"),
    ESTABLISHING("establishing", "تعريفية بالمكان"),
    BUILD("build", "تصاعد الأحداث"),
    CALM("calm", "لحظة هادئة/عاطفية"),
    ENERGY("energy", "لحظة حماسية"),
    CLIMAX("climax", "ذروة سينمائية"),
    OUTRO("outro", "خاتمة مؤثرة")
}

enum class ClipKeepPriority(val id: String, val labelAr: String) {
    AUTO("auto", "تلقائي"),
    MUST_KEEP("must_keep", "مثبّت (لا يُحذف)"),
    EXCLUDED("excluded", "مستبعد")
}

data class HighlightWindow(
    val startMs: Long,
    val endMs: Long,
    val score: Int,
    val reasonAr: String,
    val motionPeakMs: Long,
    val slowMoWorthy: Boolean,
    val motionEnergy: Float = 0f,
    val humanProminence: Float = 0f,
    val localBrightness: Float = -1f,
    val localWarmBias: Float = 0f,
    val localSaturation: Float = -1f,
    val localFocusX: Float = 0.5f,
    val localFocusY: Float = 0.5f
)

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
    val userOrder: Int,
    val keepPriority: ClipKeepPriority = ClipKeepPriority.AUTO,
    val cameraMeta: CameraCaptureMetadata? = null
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
    val analyzedBy: String,
    // v3.0 AI Director enrichment
    val scoreOutOf100: Int = 75,
    val faceCount: Int = 0,
    val faceCenterX: Float = 0.5f,
    val faceCenterY: Float = 0.45f,
    val compositionScore: Int = 70,
    val stabilityScore: Int = 75,
    val noiseScore: Int = 20,
    val highlightClipPct: Int = 0,
    val shadowCrushPct: Int = 0,
    val skinToneRatio: Float = 0f,
    val warmBias: Float = 0f,
    val cameraMotionDir: String = "static", // static | pan_left | pan_right | tilt | push | handheld
    val cameraMotionDirAr: String = "كاميرا ثابتة",
    val emotionLabelAr: String = "متوازن",
    val sceneTags: List<String> = emptyList(),
    val storyRole: StoryRole = StoryRole.BUILD,
    val selectionReasonAr: String = "لقطة متوازنة صالحة للمونتاج",
    val isExcludedByAi: Boolean = false,
    val highlightWindows: List<HighlightWindow> = emptyList(),
    val inferredModeId: String = "auto_director",
    val recommendedTransitionId: String = "hard_cut",
    val whiteBalanceTemp: Float = 0f, // -0.25..+0.25 correction
    // v4.0 deep matching & temporal understanding fields
    val colorHistogram: List<Float> = emptyList(), // normalized 12-bin RGB distribution
    val avgContrast: Float = 1.0f,
    val deadHeadMs: Long = 0L,
    val deadTailMs: Long = 0L,
    val hasVisualDetail: Boolean = false,
    // v9.0 real on-device clip audio analysis for smart muting & speech ducking
    val hasDialogueLikely: Boolean = false,
    val audioRms: Float = 0f,
    val audioNoiseScore: Int = 0,
    val speechDetectedReasonAr: String = "لم يُفحص الصوت"
)

data class MusicAnalysis(
    val uriKey: String,
    val bpm: Int,
    val durationMs: Long,
    val beatTimestampsMs: List<Long>,
    val downbeatTimestampsMs: List<Long>,
    val dropTimestampMs: Long,
    val quietSectionsMs: List<Pair<Long, Long>>,
    val waveformPeaks: List<Float>, // normalized 0..1 bars for Timeline
    val analyzedRealPcm: Boolean
)

data class SfxCue(
    val timestampMs: Long,
    val sfxType: String, // "whoosh" | "riser" | "impact"
    val labelAr: String,
    val volume: Float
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
    val issues: List<String> = emptyList(),
    // v3.0 real GPU & director fields
    val scoreOutOf100: Int = 78,
    val storyRole: StoryRole = StoryRole.BUILD,
    val selectionReasonAr: String = "",
    val focusX: Float = 0.5f,
    val focusY: Float = 0.45f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val whiteBalanceTemp: Float = 0f,
    val denoiseStrength: Float = 0f,
    val sharpenStrength: Float = 0.15f,
    val protectSkinTones: Boolean = false,
    val speedRampLabelAr: String = "سرعة ثابتة",
    val transitionDurationMs: Long = 280L,
    val beatSynced: Boolean = false,
    val lutStrength: Float = 0.85f,
    val thumbnailPath: String? = null,
    val userLockedTrim: Boolean = false,
    // v4.0 Hollywood shot-matching & editing rule justification fields
    val saturationTrim: Float = 0f,
    val contrastTrim: Float = 0f,
    val isHeroShot: Boolean = false,
    val zoomJustified: Boolean = false,
    val zoomReasonAr: String = "ثابتة — لا حاجة لحركة مصطنعة",
    val editingRule: String = "visual_continuity",
    val audioBridgeAr: String = "",
    val transitionReasonAr: String = "قطع مباشر أنظف سينمائيًا",
    val emotionalBeatAr: String = "تصاعد",
    val musicSegmentGain: Float = 1.0f,
    // v7.0 Executable EDL exact timeline positions & multi-shot source index
    val timelineStartMs: Long = 0L,
    val timelineEndMs: Long = 0L,
    val subShotIndex: Int = 1,
    // v9.0 real executed two-sided transition + smart per-clip audio muting/gain
    val outgoingTransitionKind: TransitionKind = TransitionKind.HARD_CUT,
    val outgoingTransitionDurationMs: Long = 0L,
    val originalAudioMuted: Boolean = true,
    val originalAudioGain: Float = 0f,
    val originalAudioReasonAr: String = "مكتوم تلقائيًا لإبراز الموسيقى السينمائية",
    val speedRamp: List<Float> = emptyList()
) {
    val effectiveDurationMs: Long
        get() = ((trimEndMs - trimStartMs) / speed.coerceAtLeast(0.45f)).toLong().coerceAtLeast(450L)
}

/**
 * Section 17: Arabic RTL Title & Watermark overlay settings
 */
data class TitleOverlayConfig(
    val enabled: Boolean = false,
    val introTitle: String = "",
    val introSubtitle: String = "",
    val outroText: String = "",
    val watermarkText: String = "",
    val introDurationSec: Float = 3.0f,
    val showDateOrLocationBadge: Boolean = false
)

/**
 * Section 18: Persistent "My Editing Style" profile
 */
data class UserEditingStyleProfile(
    val learningEnabled: Boolean = true,
    val sampleCount: Int = 0,
    val preferredStyleId: String = "cinematic_warm",
    val preferredModeId: String = "auto_director",
    val preferredTransitionIntensity: String = "auto",
    val preferredPacingId: String = "balanced",
    val preferredZoomIntensity: Float = 0.55f,
    val preferredCinemaBars: Boolean = false,
    val preferredMusicId: String = "epic_horizon",
    val avgShotLengthSec: Float = 3.8f,
    val preferredLutStrength: Float = 0.85f
)

/**
 * Section 19: Analyzed Reference Video Style (no content or copyrighted audio copied)
 */
data class ReferenceVideoProfile(
    val fileName: String,
    val avgShotDurationSec: Float,
    val pacingId: String,
    val warmthBias: Float,
    val brightness: Int,
    val saturation: Int,
    val motionEnergy: Int,
    val inferredStyleId: String,
    val inferredTransitionIntensity: String,
    val summaryAr: String
)

/**
 * Section 20: Pre-export AI Quality Control report
 */
data class QualityIssue(
    val id: String,
    val severity: String, // "warning" | "info" | "fixed"
    val categoryAr: String,
    val shotIndex: Int?,
    val messageAr: String,
    val autoFixable: Boolean,
    val fixed: Boolean = false
)

data class QualityCheckReport(
    val passed: Boolean,
    val scoreOutOf100: Int,
    val summaryAr: String,
    val issues: List<QualityIssue>
)

data class EditPlan(
    val engine: String,
    val privacyNoteAr: String,
    val directorSummaryAr: String,
    val style: CinematicStyle,
    val targetWidth: Int,
    val targetHeight: Int,
    val targetFps: Int,
    val aspectLabel: String,
    val pacing: EditPacing,
    val keepOriginalAudio: Boolean,
    val musicTrack: BuiltinMusicTrack,
    val musicUriString: String?,
    val musicTitle: String?,
    val musicLicenseAr: String,
    val enableCameraMotion: Boolean,
    val enableTransitions: Boolean,
    val enableFilmLook: Boolean,
    val enableCinemaBars: Boolean,
    val rawClipCount: Int,
    val clips: List<ClipEditDecision>,
    val validationPassed: Boolean,
    val validationChecks: List<String>,
    // v3.0 studio fields
    val productionMode: ProductionMode = ProductionMode.AUTO_DIRECTOR,
    val versionPreset: ExportVersionPreset = ExportVersionPreset.MAIN_DIRECTOR,
    val transitionIntensity: TransitionIntensity = TransitionIntensity.AUTO,
    val musicVolume: Float = 0.72f,
    val originalVolume: Float = 0.40f,
    val sfxVolume: Float = 0.45f,
    val enableBeatSync: Boolean = true,
    val musicBpm: Int = 0,
    val beatTimestampsMs: List<Long> = emptyList(),
    val waveformPeaks: List<Float> = emptyList(),
    val sfxCues: List<SfxCue> = emptyList(),
    val lutPath: String? = null,
    val lutStrength: Float = 0.85f,
    val titleOverlay: TitleOverlayConfig = TitleOverlayConfig(),
    val enableAudioEnhance: Boolean = true,
    val enableAudioDucking: Boolean = true,
    val enableWindReduction: Boolean = true,
    val enableStabilizeHint: Boolean = true,
    val enableDenoise: Boolean = false,
    val enableSharpen: Boolean = true,
    val qualityReport: QualityCheckReport? = null,
    val excludedClips: List<Pair<Int, String>> = emptyList(), // (userOrder, reasonAr)
    // v4.0 Hollywood AI Director Engine
    val shaderFx: AdvancedShaderFxConfig = AdvancedShaderFxConfig(),
    val hollywoodReport: HollywoodProductionReport? = null,
    val comparisonReport: EngineComparisonReport? = null,
    // v7.0 Executable EDL Proof & Unified Music / DNA / Multi-Shot Metadata
    val appliedDnaLabelAr: String = "المخرج الذكي التلقائي",
    val appliedAcademySourcesAr: List<String> = emptyList(),
    val reorderedFromImport: Boolean = false,
    val multiShotCount: Int = 0,
    val musicContinuous: Boolean = true,
    val musicLoopModeAr: String = "مقطوعة موحدة مستمرة",
    val edlHash: String = "",
    // v9.0 exact .cube LUT file ref actually burned into the exported MP4 frames
    val lutRefUsed: String? = null
) {
    val totalDurationMs: Long
        get() = clips.sumOf { it.effectiveDurationMs }
}

data class ComparisonMetricRow(
    val labelAr: String,
    val v3BaselineValue: String,
    val v4DirectorValue: String,
    val improved: Boolean
)

data class EngineComparisonReport(
    val summaryAr: String,
    val rows: List<ComparisonMetricRow>,
    val overallScoreV3: Int,
    val overallScoreV4: Int
)

data class ProjectSettings(
    val productionMode: ProductionMode = ProductionMode.AUTO_DIRECTOR,
    val controlLevel: ControlLevel = ControlLevel.SMART_ASSIST,
    val style: CinematicStyle = CinematicStyle.AUTO,
    val lutStrength: Float = 0.85f,
    val customLutUriString: String? = null,
    val customLutName: String? = null,
    val quality: ExportQuality = ExportQuality.Q1080P,
    val fpsChoice: ExportFpsChoice = ExportFpsChoice.AUTO,
    val aspectChoice: AspectChoice = AspectChoice.AUTO,
    val pacing: EditPacing = EditPacing.BALANCED,
    val targetDurationSec: Int = 0, // 0 = auto
    val retentionPercent: Int = 85, // 40..100% Smart Highlights retention
    val smartHook: Boolean = true, // v7.0: Content-driven hook by default (no blind 1->2->3!)
    val preserveChronology: Boolean = false, // v7.0: Reorder by story arc by default unless Wedding/user pins it
    val musicTrack: BuiltinMusicTrack = BuiltinMusicTrack.EPIC_HORIZON,
    val musicUriString: String? = null,
    val musicTitle: String? = null,
    val musicLicenseAr: String = "مدمج مرخّص للاستخدام التجاري",
    val musicVolume: Float = 0.80f,
    val originalVolume: Float = 0.36f,
    val sfxVolume: Float = 0.48f,
    val keepOriginalAudio: Boolean = true,
    val autoMuteNonDialogue: Boolean = true, // v9.0: Auto-mute noisy/non-dialogue clips so unified music stays smooth!
    val enableBeatSync: Boolean = true,
    val enableAudioEnhance: Boolean = true,
    val enableAudioDucking: Boolean = true,
    val enableWindReduction: Boolean = true,
    val enableSpeedEffects: Boolean = true,
    val enableColorGrading: Boolean = true,
    val enableCameraMotion: Boolean = true,
    val zoomIntensity: Float = 0.55f,
    val enableTransitions: Boolean = true,
    val transitionIntensity: TransitionIntensity = TransitionIntensity.AUTO,
    val enableFilmLook: Boolean = true,
    val enableCinemaBars: Boolean = false,
    val enableStabilize: Boolean = true,
    val enableDenoise: Boolean = true,
    val enableSharpen: Boolean = true,
    val allowGeminiAnalysis: Boolean = false,
    val customPromptAr: String = "",
    val versionPreset: ExportVersionPreset = ExportVersionPreset.MAIN_DIRECTOR,
    val titleOverlay: TitleOverlayConfig = TitleOverlayConfig(),
    val referenceProfile: ReferenceVideoProfile? = null,
    // v4.0 Hollywood Director preferences (now 100% persisted in ProjectRepository!)
    val enableHollywoodEngine: Boolean = true,
    val globalTemplateId: String? = null,
    val preferredVisionId: String? = null,
    val trailerDuration: TrailerDurationChoice = TrailerDurationChoice.OFF,
    val qualityTier: HollywoodQualityTier = HollywoodQualityTier.PRO,
    val creativeScriptAr: String = "",
    val shaderFx: AdvancedShaderFxConfig = AdvancedShaderFxConfig(),
    val surpriseSeed: Int = 0,
    // v7.0 Real Wired DNA / Academy / Mix / Multi-Shot Execution Params
    val enableMultiShotSplitting: Boolean = true,
    val musicExplicitlyPinned: Boolean = false,
    val activeDnaLabel: String? = null,
    val activeSchoolId: String? = null,
    val activeMixStyleSummary: String? = null,
    val activeMixAvgShotSec: Float = 0f,
    val activeMixTransitionDensity: Float = -1f,
    val activeMixPreferredTransId: String? = null,
    val activeMixZoomTendency: Float = -1f,
    val activeMixMusicId: String? = null,
    val activeMixSilenceBreath: Boolean = false
)

data class ProjectMeta(
    val id: String,
    val name: String,
    val updatedAtMs: Long,
    val clipCount: Int,
    val modeLabelAr: String
)

data class ExportVerificationReport(
    val verified: Boolean,
    val actualDurationMs: Long,
    val expectedDurationMs: Long,
    val durationDeltaMs: Long,
    val hasAudioTrack: Boolean,
    val actualWidth: Int,
    val actualHeight: Int,
    val summaryAr: String,
    // v9.0 real runtime proof measured on device from raw clips vs exported MP4
    val musicTrackUsedAr: String = "",
    val mutedShotsCount: Int = 0,
    val keptDialogueShotsCount: Int = 0,
    val lutRefUsed: String? = null,
    val rawAvgLuma: Float = -1f,
    val exportAvgLuma: Float = -1f,
    val rawAvgSat: Float = -1f,
    val exportAvgSat: Float = -1f,
    val colorDeltaMeasured: Float = -1f,
    val renderAuditLogAr: String = "",
    // v10.0 real final-MP4 audio removal & 3-point continuity RMS verification
    val originalAudioTrackRemoved: Boolean = false,
    val exportAudioRmsStart: Float = -1f,
    val exportAudioRmsMid: Float = -1f,
    val exportAudioRmsEnd: Float = -1f,
    val exportAudioContinuousVerified: Boolean = false,
    val actualFps: Float = -1f,
    val targetFps: Int = 0
)

data class ExportResult(
    val galleryUriString: String,
    val fileName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val isProxy: Boolean = false,
    val plan: EditPlan,
    val verificationReport: ExportVerificationReport? = null
)

enum class CommandIntentAction {
    APPLY_EDIT,
    UNDO,
    REDO,
    RESTORE_PREV_COLORS,
    RESTORE_PREV_MUSIC,
    APPLY_SAVED_DNA,
    CLARIFY
}

data class CommandHistoryEntry(
    val commandText: String,
    val summaryAr: String,
    val timestampMs: Long,
    val previousSettings: ProjectSettings,
    val changesAr: List<String> = emptyList(),
    val appliedBy: String = "local_nlp",
    val previousPlanJson: String? = null,
    val isClarification: Boolean = false
)

data class PendingCommandProposal(
    val commandText: String,
    val summaryAr: String,
    val changesAr: List<String>,
    val proposedSettings: ProjectSettings,
    val appliedBy: String,
    val isClarificationOnly: Boolean = false,
    val clarificationOptions: List<String> = emptyList(),
    val targetSlowMoClipOrder: Int? = null,
    val targetExcludeClipOrder: Int? = null,
    val isMajorChange: Boolean = false
)

sealed interface PipelineState {
    data object Idle : PipelineState
    data class Running(
        val stageIndex: Int,
        val totalStages: Int,
        val stageLabelAr: String,
        val progressPercent: Int,
        val detailAr: String = ""
    ) : PipelineState
    data class Success(val result: ExportResult) : PipelineState
    data class Error(val messageAr: String, val canRetryWithSavedPlan: Boolean = false) : PipelineState
}
