package com.cinemaai.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.cinemaai.app.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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

    // ---- Encrypted optional API Keys ----
    fun saveGeminiApiKey(key: String) = securePrefs.edit().putString(KEY_GEMINI, key.trim()).apply()
    fun getGeminiApiKey(): String = securePrefs.getString(KEY_GEMINI, "")?.trim().orEmpty()
    fun clearGeminiApiKey() = securePrefs.edit().remove(KEY_GEMINI).apply()

    fun saveApiKey(slot: String, key: String) = securePrefs.edit().putString("api_$slot", key.trim()).apply()
    fun getApiKey(slot: String): String = securePrefs.getString("api_$slot", "")?.trim().orEmpty()
    fun clearApiKey(slot: String) = securePrefs.edit().remove("api_$slot").apply()

    // ---- Multi-project management ----
    fun getActiveProjectId(): String {
        val existing = prefs.getString(KEY_ACTIVE_PROJECT, null)
        if (!existing.isNullOrBlank()) return existing
        val id = "proj_default"
        prefs.edit().putString(KEY_ACTIVE_PROJECT, id).apply()
        ensureProjectInIndex(id, "مشروع رئيسي", 0, ProductionMode.AUTO_DIRECTOR.labelAr)
        return id
    }

    fun listProjects(): List<ProjectMeta> {
        val raw = prefs.getString(KEY_PROJECT_INDEX, null)
        if (raw.isNullOrBlank()) {
            val active = getActiveProjectId()
            return listOf(ProjectMeta(active, "مشروع رئيسي", System.currentTimeMillis(), loadClips().size, ProductionMode.AUTO_DIRECTOR.labelAr))
        }
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        ProjectMeta(
                            id = o.getString("id"),
                            name = o.optString("name", "مشروع"),
                            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                            clipCount = o.optInt("clipCount", 0),
                            modeLabelAr = o.optString("modeLabelAr", ProductionMode.AUTO_DIRECTOR.labelAr)
                        )
                    )
                }
            }.sortedByDescending { it.updatedAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun createNewProject(name: String = "مشروع جديد"): ProjectMeta {
        val id = "proj_${UUID.randomUUID().toString().take(8)}"
        val meta = ProjectMeta(id, name, System.currentTimeMillis(), 0, ProductionMode.AUTO_DIRECTOR.labelAr)
        prefs.edit().putString(KEY_ACTIVE_PROJECT, id).apply()
        ensureProjectInIndex(id, name, 0, ProductionMode.AUTO_DIRECTOR.labelAr)
        return meta
    }

    fun switchProject(projectId: String) {
        prefs.edit().putString(KEY_ACTIVE_PROJECT, projectId).apply()
    }

    fun deleteProject(projectId: String) {
        val list = listProjects().filterNot { it.id == projectId }
        saveProjectIndex(list)
        prefs.edit()
            .remove(scopedKey(projectId, KEY_CLIPS))
            .remove(scopedKey(projectId, KEY_SETTINGS))
            .remove(scopedKey(projectId, KEY_LAST_PLAN))
            .remove(scopedKey(projectId, KEY_ANALYSES))
            .apply()
        if (prefs.getString(KEY_ACTIVE_PROJECT, null) == projectId) {
            val next = list.firstOrNull()?.id ?: createNewProject("مشروع رئيسي").id
            prefs.edit().putString(KEY_ACTIVE_PROJECT, next).apply()
        }
    }

    fun renameActiveProject(newName: String) {
        val id = getActiveProjectId()
        val list = listProjects().map { if (it.id == id) it.copy(name = newName.trim().ifBlank { it.name }, updatedAtMs = System.currentTimeMillis()) else it }
        saveProjectIndex(list)
    }

    private fun ensureProjectInIndex(id: String, name: String, clipCount: Int, modeLabelAr: String) {
        val list = listProjects().toMutableList()
        val idx = list.indexOfFirst { it.id == id }
        val updated = ProjectMeta(id, if (idx >= 0) list[idx].name else name, System.currentTimeMillis(), clipCount, modeLabelAr)
        if (idx >= 0) list[idx] = updated else list.add(0, updated)
        saveProjectIndex(list)
    }

    private fun saveProjectIndex(list: List<ProjectMeta>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("updatedAtMs", p.updatedAtMs)
                put("clipCount", p.clipCount)
                put("modeLabelAr", p.modeLabelAr)
            })
        }
        prefs.edit().putString(KEY_PROJECT_INDEX, arr.toString()).apply()
    }

    private fun scopedKey(projectId: String, base: String): String =
        if (projectId == "proj_default") base else "${projectId}_$base"

    // ---- Project Settings ----
    fun saveSettings(settings: ProjectSettings) {
        val pid = getActiveProjectId()
        val obj = JSONObject().apply {
            put("productionMode", settings.productionMode.id)
            put("controlLevel", settings.controlLevel.id)
            put("style", settings.style.id)
            put("lutStrength", settings.lutStrength.toDouble())
            put("customLutUriString", settings.customLutUriString ?: JSONObject.NULL)
            put("customLutName", settings.customLutName ?: JSONObject.NULL)
            put("quality", settings.quality.id)
            put("fpsChoice", settings.fpsChoice.id)
            put("aspectChoice", settings.aspectChoice.id)
            put("pacing", settings.pacing.id)
            put("targetDurationSec", settings.targetDurationSec)
            put("retentionPercent", settings.retentionPercent)
            put("smartHook", settings.smartHook)
            put("preserveChronology", settings.preserveChronology)
            put("musicTrack", settings.musicTrack.id)
            put("musicUriString", settings.musicUriString ?: JSONObject.NULL)
            put("musicTitle", settings.musicTitle ?: JSONObject.NULL)
            put("musicLicenseAr", settings.musicLicenseAr)
            put("musicVolume", settings.musicVolume.toDouble())
            put("originalVolume", settings.originalVolume.toDouble())
            put("sfxVolume", settings.sfxVolume.toDouble())
            put("keepOriginalAudio", settings.keepOriginalAudio)
            put("autoMuteNonDialogue", settings.autoMuteNonDialogue)
            put("settingsSchemaVersion", 9)
            put("enableBeatSync", settings.enableBeatSync)
            put("enableAudioEnhance", settings.enableAudioEnhance)
            put("enableAudioDucking", settings.enableAudioDucking)
            put("enableWindReduction", settings.enableWindReduction)
            put("enableSpeedEffects", settings.enableSpeedEffects)
            put("enableColorGrading", settings.enableColorGrading)
            put("enableCameraMotion", settings.enableCameraMotion)
            put("zoomIntensity", settings.zoomIntensity.toDouble())
            put("enableTransitions", settings.enableTransitions)
            put("transitionIntensity", settings.transitionIntensity.id)
            put("enableFilmLook", settings.enableFilmLook)
            put("enableCinemaBars", settings.enableCinemaBars)
            put("enableStabilize", settings.enableStabilize)
            put("enableDenoise", settings.enableDenoise)
            put("enableSharpen", settings.enableSharpen)
            put("allowGeminiAnalysis", settings.allowGeminiAnalysis)
            put("customPromptAr", settings.customPromptAr)
            put("versionPreset", settings.versionPreset.id)
            // v4.0 + v7.0 persisted Hollywood / DNA / Academy / Mix / Multi-Shot fields
            put("enableHollywoodEngine", settings.enableHollywoodEngine)
            put("globalTemplateId", settings.globalTemplateId ?: JSONObject.NULL)
            put("preferredVisionId", settings.preferredVisionId ?: JSONObject.NULL)
            put("trailerDuration", settings.trailerDuration.id)
            put("qualityTier", settings.qualityTier.id)
            put("creativeScriptAr", settings.creativeScriptAr)
            put("surpriseSeed", settings.surpriseSeed)
            put("enableMultiShotSplitting", settings.enableMultiShotSplitting)
            put("musicExplicitlyPinned", settings.musicExplicitlyPinned)
            put("activeDnaLabel", settings.activeDnaLabel ?: JSONObject.NULL)
            put("activeSchoolId", settings.activeSchoolId ?: JSONObject.NULL)
            put("activeMixStyleSummary", settings.activeMixStyleSummary ?: JSONObject.NULL)
            put("activeMixAvgShotSec", settings.activeMixAvgShotSec.toDouble())
            put("activeMixTransitionDensity", settings.activeMixTransitionDensity.toDouble())
            put("activeMixPreferredTransId", settings.activeMixPreferredTransId ?: JSONObject.NULL)
            put("activeMixZoomTendency", settings.activeMixZoomTendency.toDouble())
            put("activeMixMusicId", settings.activeMixMusicId ?: JSONObject.NULL)
            put("activeMixSilenceBreath", settings.activeMixSilenceBreath)
            put("shaderFx", JSONObject().apply {
                put("grainAmount", settings.shaderFx.grainAmount.toDouble())
                put("halationAmount", settings.shaderFx.halationAmount.toDouble())
                put("bloomAmount", settings.shaderFx.bloomAmount.toDouble())
                put("lensFlareAmount", settings.shaderFx.lensFlareAmount.toDouble())
                put("dofSoftness", settings.shaderFx.dofSoftness.toDouble())
                put("selectiveColorBoost", settings.shaderFx.selectiveColorBoost.toDouble())
                put("highlightRollOff", settings.shaderFx.highlightRollOff.toDouble())
            })
            put("titleOverlay", JSONObject().apply {
                put("enabled", settings.titleOverlay.enabled)
                put("introTitle", settings.titleOverlay.introTitle)
                put("introSubtitle", settings.titleOverlay.introSubtitle)
                put("outroText", settings.titleOverlay.outroText)
                put("watermarkText", settings.titleOverlay.watermarkText)
                put("introDurationSec", settings.titleOverlay.introDurationSec.toDouble())
                put("showDateOrLocationBadge", settings.titleOverlay.showDateOrLocationBadge)
            })
        }
        prefs.edit().putString(scopedKey(pid, KEY_SETTINGS), obj.toString()).apply()
        ensureProjectInIndex(pid, "مشروع رئيسي", loadClips().size, settings.productionMode.labelAr)
    }

    fun loadSettings(): ProjectSettings {
        val pid = getActiveProjectId()
        val raw = prefs.getString(scopedKey(pid, KEY_SETTINGS), null) ?: return ProjectSettings()
        return try {
            val o = JSONObject(raw)
            val tObj = o.optJSONObject("titleOverlay")
            val fxObj = o.optJSONObject("shaderFx")
            val schemaVer = o.optInt("settingsSchemaVersion", 0)
            val loadedMode = ProductionMode.fromId(o.optString("productionMode", "auto_director"))
            val loadedMusic = BuiltinMusicTrack.fromId(o.optString("musicTrack", "epic_horizon"))
            // V9.0 one-time safe migration for users upgrading from V5–V8!
            val migratedPreserveChronology = if (schemaVer < 9 && loadedMode != ProductionMode.WEDDING_EVENTS) false else o.optBoolean("preserveChronology", false)
            val migratedSmartHook = if (schemaVer < 9) true else o.optBoolean("smartHook", true)
            val migratedAutoMute = if (schemaVer < 9) true else o.optBoolean("autoMuteNonDialogue", true)
            val loadedMusicVol = o.optDouble("musicVolume", 0.80).toFloat().coerceIn(0f, 1f)
            val migratedMusicVol = if (schemaVer < 9 && loadedMusic != BuiltinMusicTrack.NONE && loadedMusicVol < 0.78f) 0.80f else loadedMusicVol

            ProjectSettings(
                productionMode = loadedMode,
                controlLevel = ControlLevel.entries.firstOrNull { it.id == o.optString("controlLevel") } ?: ControlLevel.SMART_ASSIST,
                style = CinematicStyle.fromId(o.optString("style", "auto")),
                lutStrength = o.optDouble("lutStrength", 0.85).toFloat().coerceIn(0f, 1f),
                customLutUriString = if (o.isNull("customLutUriString")) null else o.optString("customLutUriString"),
                customLutName = if (o.isNull("customLutName")) null else o.optString("customLutName"),
                quality = ExportQuality.entries.firstOrNull { it.id == o.optString("quality") } ?: ExportQuality.Q1080P,
                fpsChoice = ExportFpsChoice.entries.firstOrNull { it.id == o.optString("fpsChoice") } ?: ExportFpsChoice.AUTO,
                aspectChoice = AspectChoice.entries.firstOrNull { it.id == o.optString("aspectChoice") } ?: AspectChoice.AUTO,
                pacing = EditPacing.entries.firstOrNull { it.id == o.optString("pacing") } ?: EditPacing.BALANCED,
                targetDurationSec = o.optInt("targetDurationSec", 0),
                retentionPercent = o.optInt("retentionPercent", 85).coerceIn(40, 100),
                smartHook = migratedSmartHook,
                preserveChronology = migratedPreserveChronology,
                musicTrack = loadedMusic,
                musicUriString = if (o.isNull("musicUriString")) null else o.optString("musicUriString"),
                musicTitle = if (o.isNull("musicTitle")) null else o.optString("musicTitle"),
                musicLicenseAr = o.optString("musicLicenseAr", "مدمج مرخّص للاستخدام التجاري"),
                musicVolume = migratedMusicVol,
                originalVolume = o.optDouble("originalVolume", 0.36).toFloat().coerceIn(0f, 1f),
                sfxVolume = o.optDouble("sfxVolume", 0.48).toFloat().coerceIn(0f, 1f),
                keepOriginalAudio = o.optBoolean("keepOriginalAudio", true),
                autoMuteNonDialogue = migratedAutoMute,
                enableBeatSync = o.optBoolean("enableBeatSync", true),
                enableAudioEnhance = o.optBoolean("enableAudioEnhance", true),
                enableAudioDucking = o.optBoolean("enableAudioDucking", true),
                enableWindReduction = o.optBoolean("enableWindReduction", true),
                enableSpeedEffects = o.optBoolean("enableSpeedEffects", true),
                enableColorGrading = o.optBoolean("enableColorGrading", true),
                enableCameraMotion = o.optBoolean("enableCameraMotion", true),
                zoomIntensity = o.optDouble("zoomIntensity", 0.55).toFloat().coerceIn(0f, 1f),
                enableTransitions = o.optBoolean("enableTransitions", true),
                transitionIntensity = TransitionIntensity.fromId(o.optString("transitionIntensity", "auto")),
                enableFilmLook = o.optBoolean("enableFilmLook", true),
                enableCinemaBars = o.optBoolean("enableCinemaBars", false),
                enableStabilize = o.optBoolean("enableStabilize", true),
                enableDenoise = o.optBoolean("enableDenoise", false),
                enableSharpen = o.optBoolean("enableSharpen", true),
                allowGeminiAnalysis = o.optBoolean("allowGeminiAnalysis", false),
                customPromptAr = o.optString("customPromptAr", ""),
                versionPreset = ExportVersionPreset.entries.firstOrNull { it.id == o.optString("versionPreset") } ?: ExportVersionPreset.MAIN_DIRECTOR,
                titleOverlay = if (tObj != null) {
                    TitleOverlayConfig(
                        enabled = tObj.optBoolean("enabled", false),
                        introTitle = tObj.optString("introTitle", ""),
                        introSubtitle = tObj.optString("introSubtitle", ""),
                        outroText = tObj.optString("outroText", ""),
                        watermarkText = tObj.optString("watermarkText", ""),
                        introDurationSec = tObj.optDouble("introDurationSec", 3.0).toFloat(),
                        showDateOrLocationBadge = tObj.optBoolean("showDateOrLocationBadge", false)
                    )
                } else TitleOverlayConfig(),
                enableHollywoodEngine = o.optBoolean("enableHollywoodEngine", true),
                globalTemplateId = if (o.isNull("globalTemplateId")) null else o.optString("globalTemplateId"),
                preferredVisionId = if (o.isNull("preferredVisionId")) null else o.optString("preferredVisionId"),
                trailerDuration = TrailerDurationChoice.entries.firstOrNull { it.id == o.optString("trailerDuration") } ?: TrailerDurationChoice.OFF,
                qualityTier = HollywoodQualityTier.entries.firstOrNull { it.id == o.optString("qualityTier") } ?: HollywoodQualityTier.PRO,
                creativeScriptAr = o.optString("creativeScriptAr", ""),
                shaderFx = if (fxObj != null) {
                    AdvancedShaderFxConfig(
                        grainAmount = fxObj.optDouble("grainAmount", 0.04).toFloat(),
                        halationAmount = fxObj.optDouble("halationAmount", 0.16).toFloat(),
                        bloomAmount = fxObj.optDouble("bloomAmount", 0.12).toFloat(),
                        lensFlareAmount = fxObj.optDouble("lensFlareAmount", 0.0).toFloat(),
                        dofSoftness = fxObj.optDouble("dofSoftness", 0.0).toFloat(),
                        selectiveColorBoost = fxObj.optDouble("selectiveColorBoost", 0.12).toFloat(),
                        highlightRollOff = fxObj.optDouble("highlightRollOff", 0.38).toFloat()
                    )
                } else AdvancedShaderFxConfig(),
                surpriseSeed = o.optInt("surpriseSeed", 0),
                enableMultiShotSplitting = o.optBoolean("enableMultiShotSplitting", true),
                musicExplicitlyPinned = o.optBoolean("musicExplicitlyPinned", false),
                activeDnaLabel = if (o.isNull("activeDnaLabel")) null else o.optString("activeDnaLabel"),
                activeSchoolId = if (o.isNull("activeSchoolId")) null else o.optString("activeSchoolId"),
                activeMixStyleSummary = if (o.isNull("activeMixStyleSummary")) null else o.optString("activeMixStyleSummary"),
                activeMixAvgShotSec = o.optDouble("activeMixAvgShotSec", 0.0).toFloat(),
                activeMixTransitionDensity = o.optDouble("activeMixTransitionDensity", -1.0).toFloat(),
                activeMixPreferredTransId = if (o.isNull("activeMixPreferredTransId")) null else o.optString("activeMixPreferredTransId"),
                activeMixZoomTendency = o.optDouble("activeMixZoomTendency", -1.0).toFloat(),
                activeMixMusicId = if (o.isNull("activeMixMusicId")) null else o.optString("activeMixMusicId"),
                activeMixSilenceBreath = o.optBoolean("activeMixSilenceBreath", false)
            )
        } catch (_: Exception) {
            ProjectSettings()
        }
    }

    // ---- Clips ----
    fun saveClips(clips: List<ClipItem>) {
        val pid = getActiveProjectId()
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
                put("keepPriority", c.keepPriority.id)
                if (c.cameraMeta != null) put("cameraMeta", c.cameraMeta.toJson())
            })
        }
        prefs.edit().putString(scopedKey(pid, KEY_CLIPS), arr.toString()).apply()
        ensureProjectInIndex(pid, "مشروع رئيسي", clips.size, loadSettings().productionMode.labelAr)
    }

    fun loadClips(): List<ClipItem> {
        val pid = getActiveProjectId()
        val raw = prefs.getString(scopedKey(pid, KEY_CLIPS), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val prio = ClipKeepPriority.entries.firstOrNull { it.id == o.optString("keepPriority") }
                        ?: ClipKeepPriority.AUTO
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
                            userOrder = i + 1,
                            keepPriority = prio,
                            cameraMeta = CameraCaptureMetadata.fromJson(o.optJSONObject("cameraMeta"))
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    // ---- Analysis Cache ----
    fun saveLastPlanJson(json: String) {
        prefs.edit().putString(scopedKey(getActiveProjectId(), KEY_LAST_PLAN), json).apply()
    }

    fun getLastPlanJson(): String =
        prefs.getString(scopedKey(getActiveProjectId(), KEY_LAST_PLAN), "").orEmpty()

    // ---- Favorites Music Tracks ----
    fun getFavoriteTrackIds(): Set<String> =
        prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()

    fun toggleFavoriteTrack(trackId: String): Set<String> {
        val next = getFavoriteTrackIds().toMutableSet()
        if (!next.add(trackId)) next.remove(trackId)
        prefs.edit().putStringSet(KEY_FAVORITES, next).apply()
        return next
    }

    // ---- Section 18: My Editing Style Profile ----
    fun loadUserStyleProfile(): UserEditingStyleProfile {
        val raw = prefs.getString(KEY_USER_STYLE_PROFILE, null) ?: return UserEditingStyleProfile()
        return try {
            val o = JSONObject(raw)
            UserEditingStyleProfile(
                learningEnabled = o.optBoolean("learningEnabled", true),
                sampleCount = o.optInt("sampleCount", 0),
                preferredStyleId = o.optString("preferredStyleId", "cinematic_warm"),
                preferredModeId = o.optString("preferredModeId", "auto_director"),
                preferredTransitionIntensity = o.optString("preferredTransitionIntensity", "auto"),
                preferredPacingId = o.optString("preferredPacingId", "balanced"),
                preferredZoomIntensity = o.optDouble("preferredZoomIntensity", 0.55).toFloat(),
                preferredCinemaBars = o.optBoolean("preferredCinemaBars", false),
                preferredMusicId = o.optString("preferredMusicId", "epic_horizon"),
                avgShotLengthSec = o.optDouble("avgShotLengthSec", 3.8).toFloat(),
                preferredLutStrength = o.optDouble("preferredLutStrength", 0.85).toFloat()
            )
        } catch (_: Exception) {
            UserEditingStyleProfile()
        }
    }

    fun saveUserStyleProfile(profile: UserEditingStyleProfile) {
        val o = JSONObject().apply {
            put("learningEnabled", profile.learningEnabled)
            put("sampleCount", profile.sampleCount)
            put("preferredStyleId", profile.preferredStyleId)
            put("preferredModeId", profile.preferredModeId)
            put("preferredTransitionIntensity", profile.preferredTransitionIntensity)
            put("preferredPacingId", profile.preferredPacingId)
            put("preferredZoomIntensity", profile.preferredZoomIntensity.toDouble())
            put("preferredCinemaBars", profile.preferredCinemaBars)
            put("preferredMusicId", profile.preferredMusicId)
            put("avgShotLengthSec", profile.avgShotLengthSec.toDouble())
            put("preferredLutStrength", profile.preferredLutStrength.toDouble())
        }
        prefs.edit().putString(KEY_USER_STYLE_PROFILE, o.toString()).apply()
    }

    fun recordLearnedChoice(settings: ProjectSettings, avgShotSec: Float) {
        val current = loadUserStyleProfile()
        if (!current.learningEnabled) return
        val n = current.sampleCount
        val weight = 1f / (n + 2f).coerceAtMost(8f)
        val updated = current.copy(
            sampleCount = n + 1,
            preferredStyleId = if (settings.style != CinematicStyle.AUTO) settings.style.id else current.preferredStyleId,
            preferredModeId = settings.productionMode.id,
            preferredTransitionIntensity = settings.transitionIntensity.id,
            preferredPacingId = settings.pacing.id,
            preferredZoomIntensity = current.preferredZoomIntensity * (1f - weight) + settings.zoomIntensity * weight,
            preferredCinemaBars = settings.enableCinemaBars,
            preferredMusicId = if (settings.musicTrack != BuiltinMusicTrack.CUSTOM) settings.musicTrack.id else current.preferredMusicId,
            avgShotLengthSec = (current.avgShotLengthSec * (1f - weight) + avgShotSec * weight).coerceIn(1.5f, 8.0f),
            preferredLutStrength = current.preferredLutStrength * (1f - weight) + settings.lutStrength * weight
        )
        saveUserStyleProfile(updated)
    }

    fun resetUserStyleProfile() {
        prefs.edit().remove(KEY_USER_STYLE_PROFILE).apply()
    }

    // ---- Section 18: Multi-Slot Cinematic DNA Profiles ----
    fun saveDnaProfile(dna: CinematicDnaProfile) {
        val raw = prefs.getString(KEY_CINEMATIC_DNA, "{}") ?: "{}"
        val root = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        root.put(dna.category.id, JSONObject().apply {
            put("templateId", dna.templateId)
            put("visionId", dna.visionId)
            put("styleId", dna.styleId)
            put("musicId", dna.musicId)
            put("pacingId", dna.pacingId)
            put("zoomIntensity", dna.zoomIntensity.toDouble())
            put("transitionIntensity", dna.transitionIntensity)
            put("cinemaBars", dna.cinemaBars)
            put("halation", dna.halation.toDouble())
            put("bloom", dna.bloom.toDouble())
            put("savedCount", dna.savedCount)
        })
        prefs.edit().putString(KEY_CINEMATIC_DNA, root.toString()).apply()
    }

    fun loadAllDnaProfiles(): List<CinematicDnaProfile> {
        val raw = prefs.getString(KEY_CINEMATIC_DNA, null) ?: return emptyList()
        return runCatching {
            val root = JSONObject(raw)
            DnaCategory.entries.mapNotNull { cat ->
                val o = root.optJSONObject(cat.id) ?: return@mapNotNull null
                CinematicDnaProfile(
                    category = cat,
                    templateId = o.optString("templateId", GlobalFilmTemplate.HOLLYWOOD_EPIC.id),
                    visionId = o.optString("visionId", CreativeVisionType.EPIC.id),
                    styleId = o.optString("styleId", "cinematic_warm"),
                    musicId = o.optString("musicId", "epic_horizon"),
                    pacingId = o.optString("pacingId", "balanced"),
                    zoomIntensity = o.optDouble("zoomIntensity", 0.45).toFloat(),
                    transitionIntensity = o.optString("transitionIntensity", "auto"),
                    cinemaBars = o.optBoolean("cinemaBars", false),
                    halation = o.optDouble("halation", 0.18).toFloat(),
                    bloom = o.optDouble("bloom", 0.14).toFloat(),
                    savedCount = o.optInt("savedCount", 1)
                )
            }
        }.getOrDefault(emptyList())
    }

    fun deleteDnaProfile(category: DnaCategory) {
        val raw = prefs.getString(KEY_CINEMATIC_DNA, "{}") ?: "{}"
        val root = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        root.remove(category.id)
        prefs.edit().putString(KEY_CINEMATIC_DNA, root.toString()).apply()
    }

    // ---- V12.0 Cinema Camera Pro: Editable Shooting Profiles & Filter Favorites ----
    fun loadCameraShootingProfiles(): List<CinemaShootingProfile> {
        val raw = prefs.getString(KEY_CAMERA_PROFILES, null) ?: return CinemaShootingProfile.defaults
        return runCatching {
            val arr = JSONArray(raw)
            val saved = buildList {
                for (i in 0 until arr.length()) add(CinemaShootingProfile.fromJson(arr.getJSONObject(i)))
            }
            if (saved.isEmpty()) CinemaShootingProfile.defaults else saved
        }.getOrDefault(CinemaShootingProfile.defaults)
    }

    fun saveCameraShootingProfile(profile: CinemaShootingProfile): List<CinemaShootingProfile> {
        val current = loadCameraShootingProfiles().toMutableList()
        val idx = current.indexOfFirst { it.id == profile.id }
        if (idx >= 0) current[idx] = profile else current.add(profile)
        val arr = JSONArray()
        current.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_CAMERA_PROFILES, arr.toString()).apply()
        return current
    }

    fun getFavoriteCameraFilterIds(): Set<String> =
        prefs.getStringSet(KEY_CAMERA_FAV_FILTERS, emptySet())?.toSet() ?: emptySet()

    fun toggleFavoriteCameraFilter(filterId: String): Set<String> {
        val next = getFavoriteCameraFilterIds().toMutableSet()
        if (!next.add(filterId)) next.remove(filterId)
        prefs.edit().putStringSet(KEY_CAMERA_FAV_FILTERS, next).apply()
        return next
    }

    fun clearProject() {
        val pid = getActiveProjectId()
        prefs.edit()
            .remove(scopedKey(pid, KEY_CLIPS))
            .remove(scopedKey(pid, KEY_LAST_PLAN))
            .remove(scopedKey(pid, KEY_ANALYSES))
            .apply()
        ensureProjectInIndex(pid, "مشروع رئيسي", 0, loadSettings().productionMode.labelAr)
    }

    companion object {
        private const val KEY_ACTIVE_PROJECT = "active_project_id"
        private const val KEY_PROJECT_INDEX = "project_index_json"
        private const val KEY_GEMINI = "gemini_api_key"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_CLIPS = "clips_json"
        private const val KEY_LAST_PLAN = "last_plan_json"
        private const val KEY_ANALYSES = "analyses_json"
        private const val KEY_FAVORITES = "favorite_music_ids"
        private const val KEY_USER_STYLE_PROFILE = "user_style_profile_json"
        private const val KEY_CINEMATIC_DNA = "cinematic_dna_profiles_json"
        private const val KEY_CAMERA_PROFILES = "camera_shooting_profiles_json"
        private const val KEY_CAMERA_FAV_FILTERS = "camera_favorite_filters"
    }
}
