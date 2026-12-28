package com.cinemaai.app.model

/**
 * Section 1: 11-Agent Virtual Film Production Crew
 */
enum class AgentRole(val id: String, val labelAr: String, val dutyAr: String) {
    LEAD_DIRECTOR("lead_director", "المخرج الرئيسي", "الرؤية الفنية والهوية السينمائية"),
    STORY_WRITER("story_writer", "كاتب القصة", "استخراج القصة ومنحنى المشاعر"),
    CINEMATOGRAPHER("cinematographer", "مدير التصوير", "التكوين والإضاءة وزوايا اللقطات"),
    SHOT_SELECTOR("shot_selector", "خبير اللقطات", "اللحظات الذهبية واللقطة البطلة"),
    CHIEF_EDITOR("chief_editor", "المونتير", "القص والترتيب وقواعد المونتاج"),
    MUSIC_DIRECTOR("music_director", "المخرج الموسيقي", "المسار الموسيقي والجمل والصمت"),
    SOUND_ENGINEER("sound_engineer", "مهندس الصوت", "المعالجة والمؤثرات والربط الصوتي"),
    COLORIST("colorist", "خبير الألوان", "الهوية اللونية وتوازن المشاهد"),
    MOTION_DESIGNER("motion_designer", "خبير الحركة", "الزوم والسرعات وحركة الكاميرا"),
    FX_SUPERVISOR("fx_supervisor", "خبير المؤثرات", "Halation وBloom والتوهج السينمائي"),
    FILM_CRITIC("film_critic", "ناقد الجودة", "المراجعة الذاتية واكتشاف الضعف"),
    EXECUTIVE_PRODUCER("executive_producer", "المنتج التنفيذي", "إدارة المراحل والتحقق من الجاهزية")
}

data class AgentReport(
    val role: AgentRole,
    val decisionAr: String,
    val rationaleAr: String,
    val confidencePct: Int,
    val metricBadge: String = ""
)

/**
 * Section 3: 12-Criteria Cinematic IQ Artistic Estimation (weights vary by template!)
 */
data class CinematicIqBreakdown(
    val clipId: String,
    val userOrder: Int,
    val composition: Int,
    val lighting: Int,
    val motionPower: Int,
    val emotionalValue: Int,
    val storyImportance: Int,
    val uniqueness: Int,
    val slowMoReadiness: Int,
    val introSuitability: Int,
    val climaxSuitability: Int,
    val outroSuitability: Int,
    val viewerHook: Int,
    val neighborCompatibility: Int,
    val weightedScore: Int,
    val isHeroShot: Boolean = false,
    val heroNoteAr: String = ""
)

/**
 * Section 4: Emotional Arc Timeline Curve
 */
enum class EmotionalBeat(val id: String, val labelAr: String, val targetIntensity: Float, val musicMoodAr: String) {
    MYSTERY("mystery", "بداية غامضة", 0.28f, "همس موسيقي أو أصوات بيئية"),
    CURIOSITY("curiosity", "فضول", 0.40f, "تمهيد ناعم وتفاصيل قريبة"),
    DISCOVERY("discovery", "اكتشاف", 0.54f, "انفتاح تدريجي ولقطة واسعة"),
    BUILD("build", "تصاعد", 0.68f, "ارتفاع الإيقاع والـ Riser"),
    EXCITEMENT("excitement", "حماس", 0.84f, "نبض قوي وقص إيقاعي"),
    CLIMAX("climax", "ذروة سينمائية", 0.98f, "قمة الموسيقى واللقطة البطلة"),
    CALM("calm", "هدوء وتأمل", 0.36f, "انخفاض لطيف لالتقاط الأنفاس"),
    EMOTIONAL_END("emotional_end", "نهاية مؤثرة", 0.48f, "تلاشٍ دافئ وخاتمة راسخة")
}

data class EmotionalArcPoint(
    val positionRatio: Float, // 0..1 across final video
    val beat: EmotionalBeat,
    val intensity: Float, // 0..1 drives music swell & pacing!
    val musicGainMultiplier: Float, // 0.0 (silence) .. 1.15 (climax swell)
    val labelAr: String
)

/**
 * Section 5: 15 Professional Film Editing Rules
 */
enum class EditingRule(val id: String, val labelAr: String, val descAr: String) {
    MATCH_CUT("match_cut", "Match Cut", "تطابق بصري/لوني/شكلي بين لقطتين"),
    J_CUT("j_cut", "J-Cut", "دخول صوت المشهد التالي قبل صورته"),
    L_CUT("l_cut", "L-Cut", "استمرار صوت المشهد الحالي داخل التالي"),
    CUT_ON_ACTION("cut_on_action", "Cut on Action", "قص داخل ذروة الحركة لانسيابية تامة"),
    REACTION_CUT("reaction_cut", "Reaction Cut", "الانتقال إلى رد فعل أو ابتسامة"),
    MOTIVATED_CUT("motivated_cut", "Motivated Cut", "قص مبرر بتغير نظرة أو حدث"),
    MONTAGE_SEQUENCE("montage_sequence", "Montage Sequence", "تتابع سريع يختصر الزمن"),
    VISUAL_CONTINUITY("visual_continuity", "Visual Continuity", "استمرارية الإضاءة واتجاه الكاميرا"),
    EYELINE_MATCH("eyeline_match", "Eyeline Match", "لقطة نظر تتبعها لقطة المنظر"),
    ESTABLISHING_SHOT("establishing_shot", "Establishing Shot", "لقطة واسعة تؤسس المكان"),
    INSERT_SHOT("insert_shot", "Insert Shot", "لقطة تفصيلية صغيرة تزيد التشويق"),
    B_ROLL("b_roll", "B-Roll", "لقطة مساندة ترفع ثراء السرد"),
    SOUND_BRIDGE("sound_bridge", "Sound Bridge", "جسر صوتي يربط مشهدين مختلفين"),
    RHYTHMIC_EDITING("rhythmic_editing", "Rhythmic Editing", "توافق القص مع الجمل والنبضات"),
    PARALLEL_EDITING("parallel_editing", "Parallel Editing", "مناوبة مشاهد لتعزيز التشويق")
}

/**
 * Section 6: Proposed Creative Artistic Visions
 */
enum class CreativeVisionType(
    val id: String,
    val labelAr: String,
    val conceptAr: String,
    val styleId: String,
    val musicId: String,
    val pacingId: String,
    val bars: Boolean
) {
    EPIC("epic", "رؤية ملحمية", "بناء تصاعدي مهيب، أشرطة سينمائية، لقطات بطلة واسعة وذروة قوية", "teal_orange", "epic_horizon", "balanced", true),
    EMOTIONAL("emotional", "رؤية عاطفية", "دفء إنساني، حركة بطيئة ناعمة على الوجوه والابتسامات، ونهاية مؤثرة", "wedding_luxury", "wedding_romance", "calm", false),
    HYPE("hype", "رؤية حماسية", "إيقاع سريع متزامن مع النبضات، خطاف افتتاحي خاطف وانتقالات ديناميكية", "urban_night", "adventure_drive", "dynamic", false),
    LUXURY("luxury", "رؤية فاخرة", "أناقة هادئة، تلوين غني وتوهج Halation ناعم، وحركة كاميرا متزنة", "cinematic_warm", "golden_drama", "calm", true),
    DOCUMENTARY("documentary", "رؤية وثائقية", "صدق سردي، أولوية للصوت الطبيعي والحوار، وقطع مباشر احترافي", "documentary_look", "desert_oriental", "calm", false),
    POETIC("poetic", "رؤية شاعرية", "إيقاع تأملي، لقطات تفاصيل وطبيعة، ضوء ناعم وموسيقى هادئة", "vintage_film", "nature_serene", "calm", true),
    MYSTERIOUS("mysterious", "رؤية غامضة", "افتتاحية تفاصيل صغيرة وصمت مدروس ثم كشف تدريجي للمشهد الكبير", "moody_cinematic", "epic_horizon", "balanced", true),
    ADVENTURE("adventure", "رؤية مغامرات", "انطلاقة حيوية بين المشاهد، تطابق حركة الكاميرا وسرعات Speed Ramp", "desert_cinema", "adventure_drive", "dynamic", false)
}

data class CreativeVisionProposal(
    val type: CreativeVisionType,
    val matchScore: Int,
    val pitchAr: String,
    val musicLabelAr: String,
    val colorLabelAr: String,
    val pacingLabelAr: String,
    val recommendedRule: EditingRule
)

/**
 * Section 7: Detected Visual Relationship between consecutive shots
 */
data class VisualLink(
    val fromOrder: Int,
    val toOrder: Int,
    val relationLabelAr: String,
    val rule: EditingRule,
    val transitionSuggestion: TransitionKind,
    val confidencePct: Int
)

/**
 * Section 9: 16 Global Film Production Templates (philosophy, NOT just filters!)
 */
enum class GlobalFilmTemplate(
    val id: String,
    val labelAr: String,
    val philosophyAr: String,
    val vision: CreativeVisionType,
    val styleId: String,
    val musicId: String,
    val pacing: EditPacing,
    val bars: Boolean,
    val emotionWeight: Float,
    val motionWeight: Float,
    val compWeight: Float,
    val transitionDensity: Float
) {
    HOLLYWOOD_EPIC("hollywood_epic", "Hollywood Epic", "بداية مهيبة + ذروة قوية + تباين سينمائي", CreativeVisionType.EPIC, "teal_orange", "epic_horizon", EditPacing.BALANCED, true, 0.20f, 0.30f, 0.30f, 0.32f),
    LUXURY_WEDDING("luxury_wedding", "Luxury Wedding", "حماية البشرة، مشاعر، تسلسل زمني راقٍ", CreativeVisionType.EMOTIONAL, "wedding_luxury", "wedding_romance", EditPacing.CALM, false, 0.45f, 0.15f, 0.25f, 0.24f),
    ADVENTURE_DOC("adventure_doc", "Adventure Doc", "رحلة بصرية متدرجة وأصوات بيئية", CreativeVisionType.ADVENTURE, "desert_cinema", "desert_oriental", EditPacing.BALANCED, false, 0.25f, 0.35f, 0.25f, 0.22f),
    TRAVEL_CINEMATIC("travel_cinematic", "Travel Cinematic", "افتتاحيات واسعة + Match Cuts + سحر الأماكن", CreativeVisionType.POETIC, "tropical_nature", "nature_serene", EditPacing.BALANCED, true, 0.25f, 0.25f, 0.35f, 0.34f),
    EMOTIONAL_SHORT("emotional_short", "Emotional Short", "تأمل وبطء إيقاعي يركز على القصة", CreativeVisionType.EMOTIONAL, "cinematic_warm", "golden_drama", EditPacing.CALM, true, 0.50f, 0.10f, 0.25f, 0.20f),
    PREMIUM_COMMERCIAL("premium_commercial", "Premium Ad", "تفاصيل دقيقة، إضاءة نظيفة، خطاف فوري", CreativeVisionType.LUXURY, "clean_natural", "epic_horizon", EditPacing.DYNAMIC, false, 0.15f, 0.35f, 0.35f, 0.40f),
    AUTOMOTIVE("automotive", "Automotive Cinema", "زوايا حركة قوية، Speed Ramp وImpact", CreativeVisionType.HYPE, "urban_night", "midnight_pulse", EditPacing.DYNAMIC, true, 0.10f, 0.50f, 0.25f, 0.48f),
    FASHION_FILM("fashion_film", "Fashion Film", "بطء أنيق، Halation، تناسق ألوان", CreativeVisionType.LUXURY, "film_look", "golden_drama", EditPacing.CALM, true, 0.25f, 0.25f, 0.40f, 0.28f),
    MUSIC_VIDEO("music_video", "Music Video", "قص إيقاعي مرتبط بالنبضات والجمل", CreativeVisionType.HYPE, "teal_orange", "midnight_pulse", EditPacing.DYNAMIC, true, 0.15f, 0.45f, 0.25f, 0.52f),
    URBAN_NIGHT("urban_night", "Urban Night", "نيون بارد وتوهج أضواء المدينة ليلًا", CreativeVisionType.MYSTERIOUS, "urban_night", "midnight_pulse", EditPacing.BALANCED, true, 0.20f, 0.30f, 0.35f, 0.36f),
    NATURE_DOC("nature_doc", "Nature Doc", "سكينة، أصوات طبيعة وألوان متوازنة", CreativeVisionType.POETIC, "ocean_blue", "nature_serene", EditPacing.CALM, false, 0.25f, 0.15f, 0.45f, 0.18f),
    SPORTS_ENERGY("sports_energy", "Sports Energy", "سرعة عالية، Cut on Action، طاقة قصوى", CreativeVisionType.HYPE, "teal_orange", "adventure_drive", EditPacing.DYNAMIC, false, 0.10f, 0.55f, 0.20f, 0.56f),
    ARABIAN_CINEMATIC("arabian_cinematic", "Arabian Cinema", "دفء صحراوي وطابع شرقي/يمني أصيل", CreativeVisionType.EPIC, "desert_cinema", "desert_oriental", EditPacing.CALM, true, 0.35f, 0.20f, 0.30f, 0.26f),
    MINIMALIST("minimalist", "Minimalist", "أقل مؤثرات ممكنة وقطع مباشر نقي", CreativeVisionType.DOCUMENTARY, "clean_natural", "rhythm_only", EditPacing.CALM, false, 0.30f, 0.15f, 0.45f, 0.10f),
    NOSTALGIC("nostalgic", "Nostalgic Film", "ذكريات دافئة وحبيبات 35mm عتيقة", CreativeVisionType.POETIC, "vintage_film", "golden_drama", EditPacing.CALM, false, 0.45f, 0.10f, 0.30f, 0.22f),
    YOUTH_ADVENTURE("youth_adventure", "Youth Adventure", "عفوية، ضحكات، انتقالات حركية حيوية", CreativeVisionType.ADVENTURE, "golden_hour", "adventure_drive", EditPacing.DYNAMIC, false, 0.35f, 0.40f, 0.15f, 0.44f);

    companion object {
        fun fromId(id: String?): GlobalFilmTemplate? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Section 10: Real Optical Cinema Shader FX Controls (every knob wired to GLSL!)
 */
data class AdvancedShaderFxConfig(
    val halationAmount: Float = 0.22f,       // warm red-orange film bleed around highlights
    val bloomAmount: Float = 0.18f,          // dreamy highlight diffusion
    val lensFlareAmount: Float = 0.14f,      // subtle horizontal anamorphic flare streak
    val dofSoftness: Float = 0.15f,          // gentle radial edge bokeh keeping focus center sharp
    val selectiveColorBoost: Float = 0.18f,  // subtle accent richness without clipping skin
    val grainAmount: Float = 0.024f,         // organic film grain
    val vignetteAmount: Float = 0.38f,       // cinema corner darkening
    val anamorphicTint: Float = 0.10f,       // subtle cool edge / warm core cinema depth
    val highlightRollOff: Float = 0.38f      // V11.0 DaVinci/OCIO-inspired soft highlight shoulder + shadow toe
)

/**
 * Section 12: Hollywood Trailer Maker Durations
 */
enum class TrailerDurationChoice(val id: String, val labelAr: String, val seconds: Int) {
    OFF("off", "فيلم عادي", 0),
    T15S("15s", "تريلر 15ث", 15),
    T30S("30s", "تريلر 30ث", 30),
    T60S("60s", "تريلر 60ث", 60),
    T90S("90s", "تريلر 90ث", 90)
}

/**
 * Section 16: Production Quality Tiers
 */
enum class HollywoodQualityTier(
    val id: String,
    val labelAr: String,
    val estTimeAr: String,
    val costNoteAr: String,
    val maxRefineRounds: Int,
    val sampleFrames: Int,
    val compareCandidates: Int
) {
    FAST("fast", "إنتاج سريع", "~15–30 ثانية", "مجاني 100% محلي", 0, 4, 1),
    PRO("pro", "إنتاج احترافي", "~30–60 ثانية", "مجاني محلي (Gemini اختياري)", 1, 6, 1),
    ADVANCED("advanced", "سينمائي متقدم", "~1–2 دقيقة", "مجاني محلي (Gemini اختياري)", 2, 7, 2),
    ULTIMATE_CINEMA("ultimate", "فاخر Ultimate Cinema", "~2–4 دقائق", "مجاني محلي • يستهلك بطارية ومعالج أكثر", 3, 8, 3)
}

/**
 * Section 15: Film Critic 13-Question Self-Review & Iteration History
 */
data class CriticQuestionResult(
    val questionAr: String,
    val passed: Boolean,
    val noteAr: String
)

data class CriticIterationLog(
    val round: Int,
    val scoreBefore: Int,
    val scoreAfter: Int,
    val fixSummaryAr: String
)

data class CriticReviewReport(
    val finalScore: Int,
    val verdictAr: String,
    val questions: List<CriticQuestionResult>,
    val iterations: List<CriticIterationLog>,
    val stoppedReasonAr: String,
    val pacingDiversityNoteAr: String
)

/**
 * Section 18: Multiple Photographer Cinematic DNA Profiles
 */
enum class DnaCategory(val id: String, val labelAr: String) {
    WEDDING("wedding", "بصمتي في الأعراس"),
    TRAVEL("travel", "بصمتي في الرحلات"),
    VLOG("vlog", "بصمتي في الفلوقات"),
    YOUTH("youth", "بصمتي في الشبابي"),
    COMMERCIAL("commercial", "بصمتي في الإعلانات")
}

data class CinematicDnaProfile(
    val category: DnaCategory,
    val templateId: String,
    val visionId: String,
    val styleId: String,
    val musicId: String,
    val pacingId: String,
    val zoomIntensity: Float,
    val transitionIntensity: String,
    val cinemaBars: Boolean,
    val halation: Float,
    val bloom: Float,
    val savedCount: Int = 0
)

/**
 * Section 19: Arabic Creative Script clause mapped to REAL clips
 */
data class ScriptClauseMatch(
    val clauseAr: String,
    val matchedClipOrder: Int?, // null if no matching clip exists (honest!)
    val appliedStyleNoteAr: String,
    val missingNoteAr: String? = null
)

/**
 * Bundled result of running Hollywood AI Director Engine
 */
data class HollywoodProductionReport(
    val activeVision: CreativeVisionType,
    val proposedVisions: List<CreativeVisionProposal>,
    val activeTemplate: GlobalFilmTemplate?,
    val trailerDuration: TrailerDurationChoice,
    val qualityTier: HollywoodQualityTier,
    val heroClipOrders: List<Int>,
    val iqScores: List<CinematicIqBreakdown>,
    val emotionalArc: List<EmotionalArcPoint>,
    val visualLinks: List<VisualLink>,
    val appliedRules: List<EditingRule>,
    val agentReports: List<AgentReport>,
    val criticReport: CriticReviewReport,
    val scriptMatches: List<ScriptClauseMatch>,
    val suspenseSilenceAtMs: Long?
)
