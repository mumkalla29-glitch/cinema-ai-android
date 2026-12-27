package com.cinemaai.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.cinemaai.app.model.*
import org.json.JSONArray
import org.json.JSONObject

class ProjectRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("cinema_ai_project", Context.MODE_PRIVATE)

    private val securePrefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                "cinema_ai_secure_keys",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            context.getSharedPreferences("cinema_ai_keys_fallback", Context.MODE_PRIVATE)
        }
    }

    fun saveGeminiApiKey(key: String) {
        securePrefs.edit().putString(KEY_GEMINI, key.trim()).apply()
    }

    fun getGeminiApiKey(): String = securePrefs.getString(KEY_GEMINI, "")?.trim().orEmpty()

    fun clearGeminiApiKey() {
        securePrefs.edit().remove(KEY_GEMINI).apply()
    }

    fun saveSettings(settings: ProjectSettings) {
        val obj = JSONObject().apply {
            put("style", settings.style.id)
            put("quality", settings.quality.id)
            put("aspectChoice", settings.aspectChoice.id)
            put("pacing", settings.pacing.id)
            put("musicTrack", settings.musicTrack.id)
            put("keepOriginalAudio", settings.keepOriginalAudio)
            put("enableSpeedEffects", settings.enableSpeedEffects)
            put("enableColorGrading", settings.enableColorGrading)
            put("enableCameraMotion", settings.enableCameraMotion)
            put("enableTransitions", settings.enableTransitions)
            put("enableFilmLook", settings.enableFilmLook)
            put("enableCinemaBars", settings.enableCinemaBars)
            put("allowGeminiAnalysis", settings.allowGeminiAnalysis)
            put("musicUriString", settings.musicUriString ?: JSONObject.NULL)
            put("musicTitle", settings.musicTitle ?: JSONObject.NULL)
        }
        prefs.edit().putString(KEY_SETTINGS, obj.toString()).apply()
    }

    fun loadSettings(): ProjectSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return ProjectSettings()
        return try {
            val o = JSONObject(raw)
            ProjectSettings(
                style = CinematicStyle.fromId(o.optString("style", "teal_orange")),
                quality = ExportQuality.entries.firstOrNull { it.id == o.optString("quality") }
                    ?: ExportQuality.Q1080P,
                aspectChoice = AspectChoice.entries.firstOrNull { it.id == o.optString("aspectChoice") }
                    ?: AspectChoice.AUTO,
                pacing = EditPacing.entries.firstOrNull { it.id == o.optString("pacing") }
                    ?: EditPacing.BALANCED,
                musicTrack = BuiltinMusicTrack.fromId(o.optString("musicTrack", "epic_horizon")),
                keepOriginalAudio = o.optBoolean("keepOriginalAudio", true),
                enableSpeedEffects = o.optBoolean("enableSpeedEffects", true),
                enableColorGrading = o.optBoolean("enableColorGrading", true),
                enableCameraMotion = o.optBoolean("enableCameraMotion", true),
                enableTransitions = o.optBoolean("enableTransitions", true),
                enableFilmLook = o.optBoolean("enableFilmLook", true),
                enableCinemaBars = o.optBoolean("enableCinemaBars", false),
                allowGeminiAnalysis = o.optBoolean("allowGeminiAnalysis", false),
                musicUriString = if (o.isNull("musicUriString")) null else o.optString("musicUriString"),
                musicTitle = if (o.isNull("musicTitle")) null else o.optString("musicTitle")
            )
        } catch (_: Exception) {
            ProjectSettings()
        }
    }

    fun saveClips(clips: List<ClipItem>) {
        val arr = JSONArray()
        clips.forEachIndexed { idx, c ->
            arr.put(JSONObject().apply {
                put("id", c.id)
                put("uriString", c.uriString)
                put("displayName", c.displayName)
                put("sizeBytes", c.sizeBytes)
                put("durationMs", c.durationMs)
                put("width", c.width)
                put("height", c.height)
                put("rotation", c.rotation)
                put("fps", c.fps)
                put("hasAudio", c.hasAudio)
                put("mimeType", c.mimeType)
                put("thumbnailPath", c.thumbnailPath ?: JSONObject.NULL)
                put("userOrder", idx + 1)
            })
        }
        prefs.edit().putString(KEY_CLIPS, arr.toString()).apply()
    }

    fun loadClips(): List<ClipItem> {
        val raw = prefs.getString(KEY_CLIPS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        ClipItem(
                            id = o.getString("id"),
                            uriString = o.getString("uriString"),
                            displayName = o.optString("displayName", "فيديو ${i + 1}"),
                            sizeBytes = o.optLong("sizeBytes", 0L),
                            durationMs = o.optLong("durationMs", 0L),
                            width = o.optInt("width", 1080),
                            height = o.optInt("height", 1920),
                            rotation = o.optInt("rotation", 0),
                            fps = o.optInt("fps", 30),
                            hasAudio = o.optBoolean("hasAudio", true),
                            mimeType = o.optString("mimeType", "video/mp4"),
                            thumbnailPath = if (o.isNull("thumbnailPath")) null else o.optString("thumbnailPath"),
                            userOrder = i + 1
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveLastPlanJson(json: String) {
        prefs.edit().putString(KEY_LAST_PLAN, json).apply()
    }

    fun getLastPlanJson(): String = prefs.getString(KEY_LAST_PLAN, "").orEmpty()

    fun clearProject() {
        prefs.edit().remove(KEY_CLIPS).remove(KEY_LAST_PLAN).apply()
    }

    companion object {
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_CLIPS = "clips_json"
        private const val KEY_LAST_PLAN = "last_plan_json"
    }
}
