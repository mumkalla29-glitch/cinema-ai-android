package com.cinemaai.app.engine

import android.graphics.Bitmap
import android.util.Base64
import com.cinemaai.app.data.SampledFrame
import com.cinemaai.app.model.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

data class CommandParseResult(
    val updatedSettings: ProjectSettings,
    val summaryAr: String,
    val appliedBy: String, // "gemini" | "local_nlp"
    val targetSlowMoClipOrder: Int? = null,
    val targetExcludeClipOrder: Int? = null,
    val action: CommandIntentAction = CommandIntentAction.APPLY_EDIT,
    val changesAr: List<String> = emptyList(),
    val requiresPreview: Boolean = false,
    val clarificationOptions: List<String> = emptyList()
)

/**
 * Optional Gemini Multimodal Director & Arabic Natural Language Command Editor.
 * STRICT PRIVACY:
 * - Called ONLY when allowGeminiAnalysis == true AND user provided their own encrypted API key.
 * - Sends ONLY tiny compressed JPEG keyframes (~320px wide, a few KB each) — NEVER full videos!
 * - Always provides a full deterministic offline Arabic NLP parser fallback for commands.
 */
class GeminiDirectorClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    fun enhanceClipAnalysis(
        apiKey: String,
        clip: ClipItem,
        local: ClipAnalysis,
        frames: List<SampledFrame>,
        totalClips: Int,
        productionMode: ProductionMode
    ): ClipAnalysis? {
        if (apiKey.isBlank() || frames.isEmpty()) return null

        return try {
            val parts = JSONArray()
            parts.put(JSONObject().apply {
                put(
                    "text",
                    """
                    أنت مخرج ومونتير سينمائي محترف (AI Director). حلّل هذه اللقطات الصغيرة المأخوذة زمنيًا من المقطع رقم ${clip.userOrder} من أصل $totalClips في مشروع بنمط «${productionMode.labelAr}».
                    القياسات المحلية:
                    - الاسم: ${clip.displayName}
                    - المدة: ${clip.durationMs / 1000.0}ث • ${clip.width}x${clip.height} • ${clip.fps}fps
                    - الإضاءة: ${local.lightingLabelAr} (${local.avgBrightness}/255) • الحدة: ${local.sharpnessScore}/100 • الثبات: ${local.stabilityScore}/100
                    - الحركة: ${local.motionScore}/100 (${local.cameraMotionDirAr}) • الوجوه المكتشفة: ${local.faceCount}

                    قيّم اللقطة كـ مخرج سينمائي محترف، واكتشف الأشخاص والمشاعر والضحكات والمناظر السياحية وأفضل لحظة بداية ونهاية.
                    أعد JSON فقط بالعربية:
                    {"sceneTypeAr":"","shotTypeAr":"","emotionLabelAr":"","scoreOutOf100":82,"trimStartSec":0.0,"trimEndSec":${clip.durationMs / 1000.0},"slowMo":false,"fastMo":false,"recommendedStyle":"cinematic_warm","storyRole":"build","selectionReasonAr":"","directorNoteAr":""}
                    """.trimIndent()
                )
            })

            for (frame in frames.take(4)) {
                val bos = ByteArrayOutputStream()
                frame.bitmap.compress(Bitmap.CompressFormat.JPEG, 62, bos)
                val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                parts.put(JSONObject().put("text", "إطار عند ${frame.timestampMs / 1000.0}ث:"))
                parts.put(JSONObject().put("inlineData", JSONObject().apply {
                    put("mimeType", "image/jpeg")
                    put("data", b64)
                }))
            }

            val rawText = callGemini(apiKey, parts, temperature = 0.30) ?: return null
            val parsed = JSONObject(rawText)
            val startMs = (parsed.optDouble("trimStartSec", local.suggestedTrimStartMs / 1000.0) * 1000.0)
                .toLong().coerceIn(0L, (clip.durationMs - 500L).coerceAtLeast(0L))
            val endMs = (parsed.optDouble("trimEndSec", local.suggestedTrimEndMs / 1000.0) * 1000.0)
                .toLong().coerceIn((startMs + 500L).coerceAtMost(clip.durationMs), clip.durationMs)
            val roleId = parsed.optString("storyRole", local.storyRole.id)
            val role = StoryRole.entries.firstOrNull { it.id == roleId } ?: local.storyRole

            local.copy(
                sceneTypeAr = parsed.optString("sceneTypeAr").ifBlank { local.sceneTypeAr },
                shotTypeAr = parsed.optString("shotTypeAr").ifBlank { local.shotTypeAr },
                emotionLabelAr = parsed.optString("emotionLabelAr").ifBlank { local.emotionLabelAr },
                scoreOutOf100 = parsed.optInt("scoreOutOf100", local.scoreOutOf100).coerceIn(15, 99),
                suggestedTrimStartMs = startMs,
                suggestedTrimEndMs = endMs,
                slowMoCandidate = parsed.optBoolean("slowMo", local.slowMoCandidate),
                fastMoCandidate = parsed.optBoolean("fastMo", local.fastMoCandidate),
                recommendedStyleId = parsed.optString("recommendedStyle").ifBlank { local.recommendedStyleId },
                storyRole = role,
                selectionReasonAr = parsed.optString("selectionReasonAr").ifBlank { local.selectionReasonAr },
                directorNoteAr = parsed.optString("directorNoteAr").ifBlank { local.directorNoteAr },
                analyzedBy = "gemini+local"
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Conversational Arabic AI Director Assistant (v6.0):
     * - Reads current project state AND recent conversation history before acting
     * - Supports relative incremental tweaks ("خفف التأثير"، "زد الزوم"، "قلل الموسيقى")
     * - Handles meta commands ("تراجع"، "أعد التعديل"، "ارجع للألوان السابقة"، "استبدل الموسيقى")
     * - Asks clarifying questions when a command is ambiguous/vague instead of blindly mutating
     * - Flags major multi-field or destructive changes for Preview confirmation before commit
     */
    fun parseArabicCommand(
        command: String,
        current: ProjectSettings,
        clipCount: Int,
        allowGemini: Boolean,
        apiKey: String,
        recentHistory: List<CommandHistoryEntry> = emptyList(),
        previousStyle: CinematicStyle? = null,
        previousLutStrength: Float? = null,
        previousMusic: BuiltinMusicTrack? = null
    ): CommandParseResult {
        val trimmed = command.trim()
        // Always handle instant deterministic meta commands locally (zero latency!)
        val localPre = checkMetaCommands(trimmed, current, previousStyle, previousLutStrength, previousMusic)
        if (localPre != null) return localPre

        if (allowGemini && apiKey.isNotBlank()) {
            try {
                val histText = recentHistory.take(5).joinToString(" | ") { "${it.commandText} -> ${it.summaryAr}" }
                val prompt = """
                    أنت مساعد مونتاج سينمائي محادثي. اقرأ حالة المشروع وسجل الأوامر السابقة قبل تنفيذ الأمر الجديد.
                    الأمر الجديد: "$trimmed"
                    عدد المقاطع: $clipCount
                    سجل الأوامر الأخيرة: "$histText"
                    الحالة الحالية: نمط=${current.productionMode.id}, فلتر=${current.style.id}, قوة_الفلتر=${current.lutStrength}, إيقاع=${current.pacing.id}, انتقالات=${current.transitionIntensity.id}, زوم=${current.zoomIntensity}, أشرطة_سينما=${current.enableCinemaBars}, صوت_أصلي=${current.originalVolume}, موسيقى=${current.musicTrack.id}, حجم_موسيقى=${current.musicVolume}, مدة_مستهدفة=${current.targetDurationSec}.

                    إذا كان الأمر غامضاً جداً (مثل "حسنه" أو "عدله" أو "غير كل شيء" بدون تفاصيل)، اضبط needsClarification=true وضع سؤالاً واضحاً في summaryAr وخيارات قصيرة في clarificationOptions.
                    الخيارات المتاحة:
                    - style: auto, cinematic_warm, teal_orange, wedding_luxury, golden_hour, tropical_nature, ocean_blue, desert_cinema, moody_cinematic, film_look, vintage_film, urban_night, clean_natural, indoor_soft_light, documentary_look, bw_classic
                    - productionMode: auto_director, nature_travel, wedding_events, adventure_youth, indoor, daily_vlog, luxury_cinema, beat_sync, documentary, custom
                    - pacing: dynamic, balanced, calm
                    - transitionIntensity: auto, none, light, medium, strong
                    - musicTrack: epic_horizon, golden_drama, wedding_romance, nature_serene, desert_oriental, adventure_drive, midnight_pulse, rhythm_only, none

                    أعد JSON فقط:
                    {"needsClarification":false,"clarificationOptions":[],"style":"","lutStrength":null,"productionMode":"","pacing":"","transitionIntensity":"","musicTrack":"","musicVolume":null,"zoomIntensity":null,"targetDurationSec":null,"enableCinemaBars":null,"smartHook":null,"originalVolume":null,"slowMoClipOrder":null,"excludeClipOrder":null,"changesAr":[],"summaryAr":""}
                """.trimIndent()
                val parts = JSONArray().put(JSONObject().put("text", prompt))
                val respText = callGemini(apiKey, parts, temperature = 0.15)
                if (!respText.isNullOrBlank()) {
                    val o = JSONObject(respText)
                    if (o.optBoolean("needsClarification", false)) {
                        val optsArr = o.optJSONArray("clarificationOptions")
                        val opts = if (optsArr != null) List(optsArr.length()) { optsArr.optString(it) }.filter { it.isNotBlank() } else listOf("اجعله أكثر سينمائية", "خفف الألوان", "قلل الانتقالات", "استبدل الموسيقى")
                        return CommandParseResult(
                            updatedSettings = current,
                            summaryAr = o.optString("summaryAr").ifBlank { "هل يمكنك توضيح أي جزء تريد تعديله تحديدًا؟" },
                            appliedBy = "gemini",
                            action = CommandIntentAction.CLARIFY,
                            clarificationOptions = opts
                        )
                    }
                    var next = current
                    val diff = mutableListOf<String>()
                    o.optString("productionMode").takeIf { it.isNotBlank() }?.let {
                        val m = ProductionMode.fromId(it)
                        if (m != current.productionMode) diff.add("النمط: ${current.productionMode.labelAr} ← ${m.labelAr}")
                        next = next.copy(productionMode = m)
                    }
                    o.optString("style").takeIf { it.isNotBlank() }?.let {
                        val st = CinematicStyle.fromId(it)
                        if (st != current.style) diff.add("الألوان: ${current.style.labelAr} ← ${st.labelAr}")
                        next = next.copy(style = st, enableColorGrading = true)
                    }
                    if (!o.isNull("lutStrength")) {
                        val v = o.optDouble("lutStrength", current.lutStrength.toDouble()).toFloat().coerceIn(0.1f, 1f)
                        diff.add("قوة الفلتر: ${(current.lutStrength * 100).toInt()}% ← ${(v * 100).toInt()}%")
                        next = next.copy(lutStrength = v, enableColorGrading = true)
                    }
                    o.optString("pacing").takeIf { it.isNotBlank() }?.let { pId ->
                        EditPacing.entries.firstOrNull { it.id == pId }?.let {
                            if (it != current.pacing) diff.add("الإيقاع: ${current.pacing.labelAr} ← ${it.labelAr}")
                            next = next.copy(pacing = it)
                        }
                    }
                    o.optString("transitionIntensity").takeIf { it.isNotBlank() }?.let {
                        val ti = TransitionIntensity.fromId(it)
                        if (ti != current.transitionIntensity) diff.add("الانتقالات: ${current.transitionIntensity.labelAr} ← ${ti.labelAr}")
                        next = next.copy(transitionIntensity = ti, enableTransitions = ti != TransitionIntensity.NONE)
                    }
                    o.optString("musicTrack").takeIf { it.isNotBlank() }?.let {
                        val tr = BuiltinMusicTrack.fromId(it)
                        if (tr != current.musicTrack) diff.add("الموسيقى: ${current.musicTrack.labelAr} ← ${tr.labelAr}")
                        next = next.copy(musicTrack = tr)
                    }
                    if (!o.isNull("musicVolume")) {
                        val mv = o.optDouble("musicVolume", current.musicVolume.toDouble()).toFloat().coerceIn(0f, 1f)
                        diff.add("صوت الموسيقى: ${(current.musicVolume * 100).toInt()}% ← ${(mv * 100).toInt()}%")
                        next = next.copy(musicVolume = mv)
                    }
                    if (!o.isNull("zoomIntensity")) {
                        val zv = o.optDouble("zoomIntensity", current.zoomIntensity.toDouble()).toFloat().coerceIn(0f, 1f)
                        diff.add("الزوم: ${(current.zoomIntensity * 100).toInt()}% ← ${(zv * 100).toInt()}%")
                        next = next.copy(zoomIntensity = zv, enableCameraMotion = zv > 0.02f)
                    }
                    if (!o.isNull("targetDurationSec")) {
                        val ds = o.optInt("targetDurationSec", 0).coerceIn(0, 600)
                        if (ds != current.targetDurationSec) diff.add("المدة: ${if (ds == 0) "تلقائي" else "${ds}ث"}")
                        next = next.copy(targetDurationSec = ds)
                    }
                    if (!o.isNull("enableCinemaBars")) next = next.copy(enableCinemaBars = o.optBoolean("enableCinemaBars"))
                    if (!o.isNull("smartHook")) next = next.copy(smartHook = o.optBoolean("smartHook"))
                    if (!o.isNull("originalVolume")) {
                        val ov = o.optDouble("originalVolume", current.originalVolume.toDouble()).toFloat().coerceIn(0f, 1f)
                        diff.add("الصوت الأصلي: ${(current.originalVolume * 100).toInt()}% ← ${(ov * 100).toInt()}%")
                        next = next.copy(originalVolume = ov, keepOriginalAudio = true)
                    }
                    val slowIdx = if (o.isNull("slowMoClipOrder")) null else o.optInt("slowMoClipOrder").takeIf { it in 1..clipCount }
                    val exclIdx = if (o.isNull("excludeClipOrder")) null else o.optInt("excludeClipOrder").takeIf { it in 1..clipCount }
                    val jChanges = o.optJSONArray("changesAr")
                    val finalChanges = if (diff.isNotEmpty()) diff else if (jChanges != null) List(jChanges.length()) { jChanges.optString(it) } else emptyList()
                    val isMajor = finalChanges.size >= 3 || exclIdx != null || (next.productionMode != current.productionMode && next.musicTrack != current.musicTrack)
                    return CommandParseResult(
                        updatedSettings = next.copy(customPromptAr = trimmed),
                        summaryAr = o.optString("summaryAr").ifBlank { "تم تطبيق أمرك بواسطة Gemini AI." },
                        appliedBy = "gemini",
                        targetSlowMoClipOrder = slowIdx,
                        targetExcludeClipOrder = exclIdx,
                        changesAr = finalChanges,
                        requiresPreview = isMajor
                    )
                }
            } catch (_: Exception) {
                // Fall back to deterministic Arabic NLP parser below
            }
        }
        return parseArabicCommandLocally(trimmed, current, clipCount, previousStyle, previousLutStrength, previousMusic)
    }

    private fun checkMetaCommands(
        cmd: String,
        current: ProjectSettings,
        previousStyle: CinematicStyle?,
        previousLutStrength: Float?,
        previousMusic: BuiltinMusicTrack?
    ): CommandParseResult? {
        val lower = cmd.lowercase().trim()
        if (listOf("تراجع", "ارجع خطوة", "الغي التعديل", "ألغ التعديل", "undo").any { lower == it || lower.startsWith("$it ") }) {
            return CommandParseResult(current, "تراجع عن آخر تعديل...", "local_nlp", action = CommandIntentAction.UNDO)
        }
        if (listOf("أعد التعديل", "اعد التعديل", "أعد التغيير", "اعد التغيير", "أعده", "redo").any { lower == it || lower.startsWith("$it ") }) {
            return CommandParseResult(current, "إعادة تطبيق التعديل المتراجَع عنه...", "local_nlp", action = CommandIntentAction.REDO)
        }
        if (listOf("ارجع للألوان السابقة", "ارجع للالوان السابقة", "استرجع الألوان", "استرجع الالوان", "الألوان القديمة", "الالوان القديمة").any { lower.contains(it) }) {
            return if (previousStyle != null) {
                val restored = current.copy(style = previousStyle, lutStrength = previousLutStrength ?: current.lutStrength, enableColorGrading = true)
                CommandParseResult(
                    restored,
                    "استعادة الألوان السابقة (${previousStyle.labelAr})",
                    "local_nlp",
                    action = CommandIntentAction.RESTORE_PREV_COLORS,
                    changesAr = listOf("الألوان: ${current.style.labelAr} ← ${previousStyle.labelAr}")
                )
            } else {
                CommandParseResult(
                    current,
                    "لا توجد ألوان سابقة محفوظة بعد قبل التعديل الحالي.",
                    "local_nlp",
                    action = CommandIntentAction.CLARIFY,
                    clarificationOptions = listOf("ألوان دافئة", "ألوان طبيعية", "تراجع")
                )
            }
        }
        if (listOf("ارجع للموسيقى السابقة", "استرجع الموسيقى", "الموسيقى القديمة").any { lower.contains(it) }) {
            return if (previousMusic != null) {
                CommandParseResult(
                    current.copy(musicTrack = previousMusic),
                    "استعادة الموسيقى السابقة (${previousMusic.labelAr})",
                    "local_nlp",
                    action = CommandIntentAction.RESTORE_PREV_MUSIC,
                    changesAr = listOf("الموسيقى: ${current.musicTrack.labelAr} ← ${previousMusic.labelAr}")
                )
            } else null
        }
        return null
    }

    private fun parseArabicCommandLocally(
        cmd: String,
        current: ProjectSettings,
        clipCount: Int,
        previousStyle: CinematicStyle?,
        previousLutStrength: Float?,
        previousMusic: BuiltinMusicTrack?
    ): CommandParseResult {
        var next = current
        val changes = mutableListOf<String>()
        var slowClip: Int? = null
        var excludeClip: Int? = null
        val lower = cmd.lowercase().trim()

        // Ambiguity detection BEFORE touching the project!
        val vagueOnly = listOf("عدله", "عدّله", "حسنه", "حسّنه", "ضبطه", "ظبطه", "غير كل شيء", "غيّر كل شيء", "اجعله أفضل", "اجعله افضل", "صلحه", "اعد ضبطه", "ابدأ من جديد").any {
            lower == it || lower == "من فضلك $it"
        }
        if (vagueOnly) {
            return CommandParseResult(
                updatedSettings = current,
                summaryAr = "أمرك عام قليلًا — أي جانب تريد أن أعدّل أولًا قبل تغيير المشروع؟",
                appliedBy = "local_nlp",
                action = CommandIntentAction.CLARIFY,
                clarificationOptions = listOf("اجعل الفيديو أكثر سينمائية", "خفف التأثير والألوان", "قلل الانتقالات", "استبدل الموسيقى")
            )
        }

        // Delete/Remove without specifying which clip -> ask!
        val wantsDelete = listOf("أزل", "ازل", "احذف", "استبعد").any { lower.contains(it) }
        val mentionedClip = Regex("(مقطع|لقطة|فيديو)\\s*#?(\\d{1,2})").find(lower)?.groupValues?.getOrNull(2)?.toIntOrNull()
            ?.takeIf { it in 1..clipCount }
        if (wantsDelete && mentionedClip == null && !lower.contains("موسيقى")) {
            val opts = (1..clipCount.coerceAtMost(4)).map { "استبعد المقطع #$it" }.ifEmpty { listOf("تراجع") }
            return CommandParseResult(
                updatedSettings = current,
                summaryAr = "أي مقطع تحديدًا تريد استبعاده من خطة المونتاج؟",
                appliedBy = "local_nlp",
                action = CommandIntentAction.CLARIFY,
                clarificationOptions = opts
            )
        }

        // Duration extraction (e.g., "اختصر إلى 30 ثانية" / "15 ث")
        Regex("(\\d{1,3})\\s*(ثانية|ثوان|ث|sec|s)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { sec ->
            val clamped = sec.coerceIn(5, 600)
            next = next.copy(targetDurationSec = clamped)
            changes.add("المدة المستهدفة: ${if (current.targetDurationSec == 0) "تلقائي" else "${current.targetDurationSec}ث"} ← ${clamped}ث")
        }

        // Incremental effect softening ("خفف التأثير" / "خفف الفلتر" / "قلل المؤثرات")
        if (listOf("خفف التأثير", "خفف التاثير", "خفف الفلتر", "خفف الالوان", "خفف الألوان", "قلل المؤثرات").any { lower.contains(it) }) {
            val newLut = (current.lutStrength - 0.20f).coerceAtLeast(0.20f)
            val newHal = (current.shaderFx.halationAmount - 0.08f).coerceAtLeast(0f)
            val newBloom = (current.shaderFx.bloomAmount - 0.06f).coerceAtLeast(0f)
            next = next.copy(
                lutStrength = newLut,
                shaderFx = current.shaderFx.copy(halationAmount = newHal, bloomAmount = newBloom)
            )
            changes.add("قوة الفلتر: ${(current.lutStrength * 100).toInt()}% ← ${(newLut * 100).toInt()}%")
            if (current.shaderFx.halationAmount > 0f || current.shaderFx.bloomAmount > 0f) {
                changes.add("تخفيف التوهج البصري (Halation/Bloom)")
            }
        }
        if (listOf("قوي الفلتر", "زد التأثير", "زد التاثير", "قوي الالوان", "قوي الألوان").any { lower.contains(it) }) {
            val newLut = (current.lutStrength + 0.18f).coerceAtMost(1.0f)
            next = next.copy(lutStrength = newLut, enableColorGrading = true)
            changes.add("قوة الفلتر: ${(current.lutStrength * 100).toInt()}% ← ${(newLut * 100).toInt()}%")
        }

        // Incremental Zoom controls ("زد الزوم" / "خفف الزوم" / "بدون زوم")
        if (listOf("زد الزوم", "زود الزوم", "قوي الزوم", "قرب أكثر", "قرّب أكثر", "قرب اكثر").any { lower.contains(it) }) {
            val nz = (current.zoomIntensity + 0.18f).coerceAtMost(0.95f)
            next = next.copy(enableCameraMotion = true, zoomIntensity = nz)
            changes.add("الزوم: ${(current.zoomIntensity * 100).toInt()}% ← ${(nz * 100).toInt()}%")
        } else if (listOf("خفف الزوم", "قلل الزوم", "بدون زوم", "حركة أنعم", "حركة انعم").any { lower.contains(it) }) {
            val noZoom = lower.contains("بدون زوم")
            val nz = if (noZoom) 0f else (current.zoomIntensity - 0.18f).coerceAtLeast(0.10f)
            next = next.copy(enableCameraMotion = !noZoom, zoomIntensity = nz)
            changes.add("الزوم: ${(current.zoomIntensity * 100).toInt()}% ← ${(nz * 100).toInt()}%")
        }

        // Replace music ("استبدل الموسيقى" / "غير الموسيقى") -> smartly picks next fitting offline track!
        if (listOf("استبدل الموسيقى", "غير الموسيقى", "غيّر الموسيقى", "بدل الموسيقى").any { lower.contains(it) }) {
            val cycle = BuiltinMusicTrack.entries.filter { it != BuiltinMusicTrack.CUSTOM && it != BuiltinMusicTrack.NONE }
            val idx = cycle.indexOf(current.musicTrack)
            val nextTrack = cycle[(idx + 1) % cycle.size]
            next = next.copy(musicTrack = nextTrack, musicUriString = null, musicTitle = nextTrack.labelAr, musicLicenseAr = nextTrack.licenseInfoAr)
            changes.add("الموسيقى: ${current.musicTrack.labelAr} ← ${nextTrack.labelAr}")
        }

        // Incremental music volume tweaks
        if (listOf("خفض الموسيقى", "وطي الموسيقى", "قلل صوت الموسيقى").any { lower.contains(it) }) {
            val nv = (current.musicVolume - 0.15f).coerceAtLeast(0.10f)
            next = next.copy(musicVolume = nv)
            changes.add("صوت الموسيقى: ${(current.musicVolume * 100).toInt()}% ← ${(nv * 100).toInt()}%")
        } else if (listOf("ارفع الموسيقى", "علي الموسيقى", "زد صوت الموسيقى").any { lower.contains(it) }) {
            val nv = (current.musicVolume + 0.15f).coerceAtMost(1.0f)
            next = next.copy(musicVolume = nv)
            changes.add("صوت الموسيقى: ${(current.musicVolume * 100).toInt()}% ← ${(nv * 100).toInt()}%")
        }

        if (listOf("اكثر سينمائ", "أكثر سينمائ", "سينمائي فاخر", "هوليوود", "فيلمي").any { lower.contains(it) }) {
            next = next.copy(
                productionMode = ProductionMode.LUXURY_CINEMA,
                style = CinematicStyle.CINEMATIC_WARM,
                enableCinemaBars = true,
                enableFilmLook = true,
                pacing = EditPacing.CALM
            )
            changes.add("النمط: سينمائي فاخر + أشرطة 2.35:1")
        }
        if (listOf("دافئ", "دافئه", "دافئة", "عرس", "أعراس", "اعراس", "زواج", "عريس", "عروس").any { lower.contains(it) }) {
            val st = CinematicStyle.WEDDING_LUXURY
            next = next.copy(style = st, enableColorGrading = true)
            if (lower.contains("عرس") || lower.contains("زواج") || lower.contains("عريس")) {
                next = next.copy(productionMode = ProductionMode.WEDDING_EVENTS, musicTrack = BuiltinMusicTrack.WEDDING_ROMANCE)
                changes.add("النمط والموسيقى: أعراس رومانسية")
            }
            changes.add("الألوان: ${current.style.labelAr} ← ${st.labelAr}")
        }
        if (listOf("رحلات", "سفر", "طبيعة", "سياح", "جبال", "بحر").any { lower.contains(it) }) {
            val st = if (lower.contains("بحر")) CinematicStyle.OCEAN_BLUE else CinematicStyle.TROPICAL_NATURE
            next = next.copy(
                productionMode = ProductionMode.NATURE_TRAVEL,
                style = st,
                musicTrack = BuiltinMusicTrack.NATURE_SERENE
            )
            changes.add("النمط والألوان: ${st.labelAr} (طبيعة ورحلات)")
        }
        if (listOf("قلل الانتقالات", "خفف الانتقالات", "بدون انتقالات", "قطع مباشر").any { lower.contains(it) }) {
            val ti = if (lower.contains("بدون")) TransitionIntensity.NONE else TransitionIntensity.LIGHT
            next = next.copy(transitionIntensity = ti, enableTransitions = ti != TransitionIntensity.NONE)
            changes.add("الانتقالات: ${current.transitionIntensity.labelAr} ← ${ti.labelAr}")
        } else if (listOf("زد الانتقالات", "قوي الانتقالات", "انتقالات حماسية").any { lower.contains(it) }) {
            next = next.copy(transitionIntensity = TransitionIntensity.STRONG, enableTransitions = true)
            changes.add("الانتقالات: ${current.transitionIntensity.labelAr} ← ${TransitionIntensity.STRONG.labelAr}")
        }
        if (listOf("حماسي", "سريع", "مغامرة", "مغامرات", "شباب", "إيقاع", "ايقاع").any { lower.contains(it) }) {
            next = next.copy(pacing = EditPacing.DYNAMIC, musicTrack = BuiltinMusicTrack.ADVENTURE_DRIVE, enableBeatSync = true)
            changes.add("الإيقاع: حماسي متزامن مع النبضات")
        }
        if (listOf("هادي", "هادئ", "هادئه", "هادئة", "رومانسي", "عاطفي").any { lower.contains(it) }) {
            next = next.copy(pacing = EditPacing.CALM, musicTrack = BuiltinMusicTrack.GOLDEN_DRAMA)
            changes.add("الإيقاع والموسيقى: هادئ وعاطفي")
        }
        if (listOf("بدون موسيقى", "أوقف الموسيقى", "احذف الموسيقى").any { lower.contains(it) }) {
            next = next.copy(musicTrack = BuiltinMusicTrack.NONE)
            changes.add("الموسيقى: إزالة الموسيقى")
        }
        if (listOf("بدون آلات", "بدون الات", "إيقاع فقط", "ايقاع فقط").any { lower.contains(it) }) {
            next = next.copy(musicTrack = BuiltinMusicTrack.RHYTHM_ONLY)
            changes.add("الموسيقى: إيقاعات بدون آلات لحنية")
        }
        if (listOf("استخدم موسيقى واحدة", "موسيقى موحدة", "موسيقى واحدة للفيلم", "وحد الموسيقى", "وحّد الموسيقى").any { lower.contains(it) }) {
            val chosen = if (current.musicTrack == BuiltinMusicTrack.NONE) BuiltinMusicTrack.EPIC_HORIZON else current.musicTrack
            next = next.copy(musicTrack = chosen, musicExplicitlyPinned = true, enableBeatSync = true)
            changes.add("توحيد الموسيقى المستمرة للفيلم كاملًا (${chosen.labelAr})")
        }
        if (listOf("احذف اللقطات الضعيفة", "ازل اللقطات الضعيفة", "أزل اللقطات الضعيفة", "اختر الأفضل فقط", "اللقطات الضعيفة").any { lower.contains(it) }) {
            val nextRet = (current.retentionPercent - 20).coerceIn(50, 75)
            next = next.copy(retentionPercent = nextRet)
            changes.add("تشديد تصفية اللقطات الضعيفة (الاحتفاظ بأفضل ${nextRet}%)")
        }
        if (listOf("أعد ترتيب المشاهد", "اعد ترتيب المشاهد", "رتب المشاهد", "رتّب المشاهد", "ترتيب سينمائي").any { lower.contains(it) }) {
            next = next.copy(preserveChronology = false, smartHook = true, enableMultiShotSplitting = true)
            changes.add("إعادة ترتيب المشاهد تلقائيًا حسب القصة وتقطيع اللقطات الطويلة")
        }
        if (listOf("النهاية أكثر تأثير", "النهاية اكثر تاثير", "خاتمة مؤثرة", "نهاية مؤثرة").any { lower.contains(it) }) {
            next = next.copy(enableSpeedEffects = true, enableFilmLook = true, enableCinemaBars = true)
            changes.add("تعزيز الخاتمة بتبطيء ناعم وتلاشٍ سينمائي")
        }
        if (listOf("استخدم البصمة الإخراجية", "البصمة الإخراجية المحفوظة", "بصمتي الإخراجية", "بصمتي المحفوظة").any { lower.contains(it) }) {
            return CommandParseResult(
                updatedSettings = current,
                summaryAr = "جارٍ استدعاء بصمتك الإخراجية المحفوظة وتطبيقها فعليًا...",
                appliedBy = "local_nlp",
                action = CommandIntentAction.APPLY_SAVED_DNA,
                changesAr = listOf("تطبيق البصمة الإخراجية المحفوظة")
            )
        }
        if (listOf("بداية أقوى", "بداية اقوى", "أكثر تشويق", "اكثر تشويق", "خطاف", "أول ثلاث", "اول ثلاث", "hook").any { lower.contains(it) }) {
            next = next.copy(smartHook = true, preserveChronology = false)
            changes.add("Smart Hook: تقديم أقوى لحظة مشوّقة في افتتاحية الفيلم")
        }
        if (listOf("صوت الشباب", "ضحكات", "حوار", "الصوت الأصلي", "الصوت الاصلي", "كلام").any { lower.contains(it) }) {
            next = next.copy(keepOriginalAudio = true, originalVolume = 0.85f, musicVolume = 0.42f, enableAudioDucking = true)
            changes.add("الصوت الأصلي: 85% + خفض تلقائي للموسيقى")
        }
        if (listOf("حركة بطيئة", "بطيء", "سلو موشن", "slow").any { lower.contains(it) }) {
            next = next.copy(enableSpeedEffects = true)
            if (mentionedClip != null) {
                slowClip = mentionedClip
                changes.add("تبطيء المقطع #$mentionedClip إلى 0.65×")
            } else {
                changes.add("تفعيل الحركة البطيئة الذكية على اللقطات المؤهلة")
            }
        }
        if (wantsDelete && mentionedClip != null) {
            excludeClip = mentionedClip
            changes.add("استبعاد المقطع #$mentionedClip من خطة المونتاج")
        }

        if (changes.isEmpty()) {
            return CommandParseResult(
                updatedSettings = current,
                summaryAr = "لم أفهم التعديل المطلوب بدقة من «$cmd». هل تقصد أحد الخيارات التالية؟",
                appliedBy = "local_nlp",
                action = CommandIntentAction.CLARIFY,
                clarificationOptions = listOf("زد الزوم", "خفف التأثير", "استبدل الموسيقى", "اجعله أكثر سينمائية")
            )
        }

        // Flag MAJOR changes for interactive Preview before applying!
        val isMajor = excludeClip != null ||
            (next.productionMode != current.productionMode && next.style != current.style) ||
            (next.targetDurationSec != current.targetDurationSec && current.targetDurationSec == 0) ||
            changes.size >= 3

        val summary = if (isMajor) {
            "معاينة تعديل كبير (${changes.size} تغييرات) — اضغط اعتماد للتنفيذ:"
        } else {
            "تم تنفيذ: " + changes.joinToString(" • ")
        }
        return CommandParseResult(
            updatedSettings = next.copy(customPromptAr = cmd),
            summaryAr = summary,
            appliedBy = "local_nlp",
            targetSlowMoClipOrder = slowClip,
            targetExcludeClipOrder = excludeClip,
            changesAr = changes,
            requiresPreview = isMajor
        )
    }

    private fun callGemini(apiKey: String, parts: JSONArray, temperature: Double): String? {
        val bodyJson = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("parts", parts)
            }))
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
                put("temperature", temperature)
            })
        }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string().orEmpty()
            val json = JSONObject(raw)
            json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
        }
    }
}
