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
    val targetExcludeClipOrder: Int? = null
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
     * Section 15: Parse Arabic natural-language editing command into REAL project mutations.
     * Uses Gemini if consented + key available; falls back seamlessly to local Arabic NLP parser.
     */
    fun parseArabicCommand(
        command: String,
        current: ProjectSettings,
        clipCount: Int,
        allowGemini: Boolean,
        apiKey: String
    ): CommandParseResult {
        val trimmed = command.trim()
        if (allowGemini && apiKey.isNotBlank()) {
            try {
                val prompt = """
                    أنت مساعد مونتاج سينمائي. حوّل أمر المستخدم العربي إلى تعديلات JSON حقيقية على إعدادات المشروع.
                    الأمر: "$trimmed"
                    عدد المقاطع: $clipCount
                    الإعدادات الحالية: نمط=${current.productionMode.id}, فلتر=${current.style.id}, إيقاع=${current.pacing.id}, انتقالات=${current.transitionIntensity.id}, زوم=${current.zoomIntensity}, أشرطة_سينما=${current.enableCinemaBars}, صوت_أصلي=${current.originalVolume}, موسيقى=${current.musicTrack.id}, مدة_مستهدفة=${current.targetDurationSec}.

                    الخيارات المتاحة:
                    - style: auto, cinematic_warm, teal_orange, wedding_luxury, golden_hour, tropical_nature, ocean_blue, desert_cinema, moody_cinematic, film_look, vintage_film, urban_night, clean_natural, indoor_soft_light, documentary_look, bw_classic
                    - productionMode: auto_director, nature_travel, wedding_events, adventure_youth, indoor, daily_vlog, luxury_cinema, beat_sync, documentary, custom
                    - pacing: dynamic, balanced, calm
                    - transitionIntensity: auto, none, light, medium, strong
                    - musicTrack: epic_horizon, golden_drama, wedding_romance, nature_serene, desert_oriental, adventure_drive, midnight_pulse, rhythm_only, none

                    أعد JSON فقط بالحقول الاختيارية (احذف غير المطلوب):
                    {"style":"","productionMode":"","pacing":"","transitionIntensity":"","musicTrack":"","zoomIntensity":null,"targetDurationSec":null,"enableCinemaBars":null,"smartHook":null,"originalVolume":null,"slowMoClipOrder":null,"excludeClipOrder":null,"summaryAr":""}
                """.trimIndent()
                val parts = JSONArray().put(JSONObject().put("text", prompt))
                val respText = callGemini(apiKey, parts, temperature = 0.15)
                if (!respText.isNullOrBlank()) {
                    val o = JSONObject(respText)
                    var next = current
                    o.optString("productionMode").takeIf { it.isNotBlank() }?.let { next = next.copy(productionMode = ProductionMode.fromId(it)) }
                    o.optString("style").takeIf { it.isNotBlank() }?.let { next = next.copy(style = CinematicStyle.fromId(it), enableColorGrading = true) }
                    o.optString("pacing").takeIf { it.isNotBlank() }?.let { pId ->
                        EditPacing.entries.firstOrNull { it.id == pId }?.let { next = next.copy(pacing = it) }
                    }
                    o.optString("transitionIntensity").takeIf { it.isNotBlank() }?.let {
                        val ti = TransitionIntensity.fromId(it)
                        next = next.copy(transitionIntensity = ti, enableTransitions = ti != TransitionIntensity.NONE)
                    }
                    o.optString("musicTrack").takeIf { it.isNotBlank() }?.let { next = next.copy(musicTrack = BuiltinMusicTrack.fromId(it)) }
                    if (!o.isNull("zoomIntensity")) next = next.copy(zoomIntensity = o.optDouble("zoomIntensity", next.zoomIntensity.toDouble()).toFloat().coerceIn(0f, 1f), enableCameraMotion = true)
                    if (!o.isNull("targetDurationSec")) next = next.copy(targetDurationSec = o.optInt("targetDurationSec", 0).coerceIn(0, 600))
                    if (!o.isNull("enableCinemaBars")) next = next.copy(enableCinemaBars = o.optBoolean("enableCinemaBars"))
                    if (!o.isNull("smartHook")) next = next.copy(smartHook = o.optBoolean("smartHook"))
                    if (!o.isNull("originalVolume")) next = next.copy(originalVolume = o.optDouble("originalVolume", next.originalVolume.toDouble()).toFloat().coerceIn(0f, 1f), keepOriginalAudio = true)

                    val slowIdx = if (o.isNull("slowMoClipOrder")) null else o.optInt("slowMoClipOrder").takeIf { it in 1..clipCount }
                    val exclIdx = if (o.isNull("excludeClipOrder")) null else o.optInt("excludeClipOrder").takeIf { it in 1..clipCount }
                    return CommandParseResult(
                        updatedSettings = next.copy(customPromptAr = trimmed),
                        summaryAr = o.optString("summaryAr").ifBlank { "تم تطبيق أمرك بواسطة Gemini AI." },
                        appliedBy = "gemini",
                        targetSlowMoClipOrder = slowIdx,
                        targetExcludeClipOrder = exclIdx
                    )
                }
            } catch (_: Exception) {
                // Fall back to deterministic Arabic NLP parser below
            }
        }
        return parseArabicCommandLocally(trimmed, current, clipCount)
    }

    private fun parseArabicCommandLocally(cmd: String, current: ProjectSettings, clipCount: Int): CommandParseResult {
        var next = current
        val changes = mutableListOf<String>()
        var slowClip: Int? = null
        var excludeClip: Int? = null

        val lower = cmd.lowercase()
        // Duration extraction (e.g., "اختصر إلى 30 ثانية" / "15 ث")
        Regex("(\\d{1,3})\\s*(ثانية|ثوان|ث|sec|s)").find(lower)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { sec ->
            next = next.copy(targetDurationSec = sec.coerceIn(5, 600))
            changes.add("ضبط المدة المستهدفة إلى $sec ثانية")
        }

        // Clip number extraction (for slow-mo or remove)
        val mentionedClip = Regex("(مقطع|لقطة|فيديو)\\s*#?(\\d{1,2})").find(lower)?.groupValues?.getOrNull(2)?.toIntOrNull()
            ?.takeIf { it in 1..clipCount }

        if (listOf("اكثر سينمائ", "أكثر سينمائ", "سينمائي فاخر", "هوليوود", "فيلمي").any { lower.contains(it) }) {
            next = next.copy(
                productionMode = ProductionMode.LUXURY_CINEMA,
                style = CinematicStyle.CINEMATIC_WARM,
                enableCinemaBars = true,
                enableFilmLook = true,
                pacing = EditPacing.CALM
            )
            changes.add("تفعيل الأسلوب السينمائي الفاخر مع أشرطة 2.35:1")
        }
        if (listOf("دافئ", "دافئه", "دافئة", "عرس", "أعراس", "اعراس", "زواج", "عريس", "عروس").any { lower.contains(it) }) {
            next = next.copy(style = CinematicStyle.WEDDING_LUXURY, enableColorGrading = true)
            if (lower.contains("عرس") || lower.contains("زواج") || lower.contains("عريس")) {
                next = next.copy(productionMode = ProductionMode.WEDDING_EVENTS, musicTrack = BuiltinMusicTrack.WEDDING_ROMANCE)
            }
            changes.add("تحويل الألوان إلى دافئة وراقية تحمي البشرة")
        }
        if (listOf("رحلات", "سفر", "طبيعة", "سياح", "جبال", "بحر").any { lower.contains(it) }) {
            next = next.copy(
                productionMode = ProductionMode.NATURE_TRAVEL,
                style = if (lower.contains("بحر")) CinematicStyle.OCEAN_BLUE else CinematicStyle.TROPICAL_NATURE,
                musicTrack = BuiltinMusicTrack.NATURE_SERENE
            )
            changes.add("تفعيل نمط الطبيعة والرحلات بألوان غنية")
        }
        if (listOf("قلل الانتقالات", "خفف الانتقالات", "بدون انتقالات", "قطع مباشر").any { lower.contains(it) }) {
            val ti = if (lower.contains("بدون")) TransitionIntensity.NONE else TransitionIntensity.LIGHT
            next = next.copy(transitionIntensity = ti, enableTransitions = ti != TransitionIntensity.NONE)
            changes.add("تقليل الانتقالات إلى «${ti.labelAr}»")
        } else if (listOf("زد الانتقالات", "قوي الانتقالات", "انتقالات حماسية").any { lower.contains(it) }) {
            next = next.copy(transitionIntensity = TransitionIntensity.STRONG, enableTransitions = true)
            changes.add("تعزيز قوة الانتقالات")
        }
        if (listOf("حماسي", "سريع", "مغامرة", "مغامرات", "شباب", "إيقاع", "ايقاع").any { lower.contains(it) }) {
            next = next.copy(
                pacing = EditPacing.DYNAMIC,
                musicTrack = BuiltinMusicTrack.ADVENTURE_DRIVE,
                enableBeatSync = true
            )
            changes.add("تحويل الإيقاع والموسيقى إلى حماسي متزامن مع النبضات")
        }
        if (listOf("هادي", "هادئ", "هادئه", "هادئة", "رومانسي", "عاطفي").any { lower.contains(it) }) {
            next = next.copy(pacing = EditPacing.CALM, musicTrack = BuiltinMusicTrack.GOLDEN_DRAMA)
            changes.add("تحويل الإيقاع والموسيقى إلى هادئ وعاطفي")
        }
        if (listOf("بدون موسيقى", "أوقف الموسيقى", "احذف الموسيقى").any { lower.contains(it) }) {
            next = next.copy(musicTrack = BuiltinMusicTrack.NONE)
            changes.add("إزالة الموسيقى والاعتماد على الصوت الأصلي")
        }
        if (listOf("بدون آلات", "بدون الات", "إيقاع فقط", "ايقاع فقط").any { lower.contains(it) }) {
            next = next.copy(musicTrack = BuiltinMusicTrack.RHYTHM_ONLY)
            changes.add("اختيار مسار إيقاعات بدون آلات لحنية")
        }
        if (listOf("بداية أقوى", "بداية اقوى", "خطاف", "أول ثلاث", "اول ثلاث", "hook").any { lower.contains(it) }) {
            next = next.copy(smartHook = true)
            changes.add("تفعيل Smart Hook لاختيار أقوى افتتاحية في أول 3 ثوانٍ")
        }
        if (listOf("صوت الشباب", "ضحكات", "حوار", "الصوت الأصلي", "الصوت الاصلي", "كلام").any { lower.contains(it) }) {
            next = next.copy(keepOriginalAudio = true, originalVolume = 0.85f, musicVolume = 0.42f, enableAudioDucking = true)
            changes.add("رفع الصوت الأصلي والحوارات مع خفض الموسيقى تلقائيًا")
        }
        if (listOf("خفف الزوم", "بدون زوم", "حركة أنعم", "حركة انعم", "ناعم").any { lower.contains(it) }) {
            val noZoom = lower.contains("بدون زوم")
            next = next.copy(enableCameraMotion = !noZoom, zoomIntensity = if (noZoom) 0f else 0.30f)
            changes.add(if (noZoom) "إيقاف الزوم" else "تخفيف الزوم لجعل حركة الكاميرا أكثر نعومة")
        }
        if (listOf("حركة بطيئة", "بطيء", "سلو موشن", "slow").any { lower.contains(it) }) {
            next = next.copy(enableSpeedEffects = true)
            if (mentionedClip != null) {
                slowClip = mentionedClip
                changes.add("تفعيل حركة بطيئة على المقطع #$mentionedClip")
            } else {
                changes.add("تفعيل الحركة البطيئة الذكية على اللقطات المؤهلة")
            }
        }
        if (listOf("أزل", "ازل", "احذف", "استبعد").any { lower.contains(it) } && mentionedClip != null) {
            excludeClip = mentionedClip
            changes.add("استبعاد المقطع #$mentionedClip من التجميع")
        }

        val summary = if (changes.isEmpty()) {
            "تم حفظ توجيهك «$cmd» في سياق النمط المخصص."
        } else {
            "تم تنفيذ: " + changes.joinToString(" • ")
        }
        return CommandParseResult(
            updatedSettings = next.copy(customPromptAr = cmd),
            summaryAr = summary,
            appliedBy = "local_nlp",
            targetSlowMoClipOrder = slowClip,
            targetExcludeClipOrder = excludeClip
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
