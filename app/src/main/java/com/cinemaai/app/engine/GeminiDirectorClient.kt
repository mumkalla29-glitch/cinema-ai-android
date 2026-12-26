package com.cinemaai.app.engine

import android.graphics.Bitmap
import android.util.Base64
import com.cinemaai.app.data.SampledFrame
import com.cinemaai.app.model.ClipAnalysis
import com.cinemaai.app.model.ClipItem
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/**
 * Optional Gemini Multimodal Director client.
 * STRICT PRIVACY: Called ONLY when allowGeminiAnalysis == true AND the user provided their own API key.
 * Sends ONLY tiny compressed JPEG keyframes (~320px wide, a few KB each) — NEVER full videos!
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
        totalClips: Int
    ): ClipAnalysis? {
        if (apiKey.isBlank() || frames.isEmpty()) return null

        return try {
            val parts = JSONArray()
            parts.put(JSONObject().apply {
                put(
                    "text",
                    """
                    أنت مونتير ومخرج سينمائي محترف. حلّل هذه اللقطات الصغيرة المأخوذة زمنيًا بالترتيب من مقطع فيديو رقم ${clip.userOrder} من أصل $totalClips.
                    الخصائص المحلية للمقطع:
                    - الاسم: ${clip.displayName}
                    - المدة: ${clip.durationMs / 1000.0} ثانية
                    - الدقة: ${clip.width}x${clip.height} (${clip.orientationAr})
                    - الإطارات: ${clip.fps} fps
                    - الإضاءة: ${local.lightingLabelAr} (${local.avgBrightness}/255)
                    - الحركة: ${local.motionScore}/100 (الذروة عند ${local.peakTimeMs / 1000.0}ث)
                    - الوضوح: ${local.sharpnessScore}/100

                    أعد JSON فقط بالحقول التالية بالعربية:
                    {"sceneTypeAr":"","shotTypeAr":"","trimStartSec":0.0,"trimEndSec":${clip.durationMs / 1000.0},"slowMo":false,"fastMo":false,"recommendedStyle":"warm_film","directorNoteAr":""}
                    """.trimIndent()
                )
            })

            for (frame in frames.take(4)) {
                val bos = ByteArrayOutputStream()
                frame.bitmap.compress(Bitmap.CompressFormat.JPEG, 65, bos)
                val b64 = Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
                parts.put(JSONObject().put("text", "إطار عند ${frame.timestampMs / 1000.0}ث:"))
                parts.put(JSONObject().put("inlineData", JSONObject().apply {
                    put("mimeType", "image/jpeg")
                    put("data", b64)
                }))
            }

            val bodyJson = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", parts)
                }))
                put("generationConfig", JSONObject().apply {
                    put("responseMimeType", "application/json")
                    put("temperature", 0.35)
                })
            }

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
            val req = Request.Builder()
                .url(url)
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                val json = JSONObject(raw)
                val text = json.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    .orEmpty()
                if (text.isBlank()) return null

                val parsed = JSONObject(text)
                val startMs = ((parsed.optDouble("trimStartSec", local.suggestedTrimStartMs / 1000.0)) * 1000.0)
                    .toLong().coerceIn(0L, (clip.durationMs - 500L).coerceAtLeast(0L))
                val endMs = ((parsed.optDouble("trimEndSec", local.suggestedTrimEndMs / 1000.0)) * 1000.0)
                    .toLong().coerceIn((startMs + 500L).coerceAtMost(clip.durationMs), clip.durationMs)

                local.copy(
                    sceneTypeAr = parsed.optString("sceneTypeAr").ifBlank { local.sceneTypeAr },
                    shotTypeAr = parsed.optString("shotTypeAr").ifBlank { local.shotTypeAr },
                    suggestedTrimStartMs = startMs,
                    suggestedTrimEndMs = endMs,
                    slowMoCandidate = parsed.optBoolean("slowMo", local.slowMoCandidate),
                    fastMoCandidate = parsed.optBoolean("fastMo", local.fastMoCandidate),
                    recommendedStyleId = parsed.optString("recommendedStyle").ifBlank { local.recommendedStyleId },
                    directorNoteAr = parsed.optString("directorNoteAr").ifBlank { local.directorNoteAr },
                    analyzedBy = "gemini+local"
                )
            }
        } catch (_: Exception) {
            null
        }
    }
}
