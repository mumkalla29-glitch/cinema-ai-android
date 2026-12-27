package com.cinemaai.app.data

import android.content.Context
import android.content.SharedPreferences
import com.cinemaai.app.engine.LutLibraryEngine
import com.cinemaai.app.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistent storage for:
 * - AI FILM ACADEMY (50+ reference films with full ReferenceStyleProfile JSON)
 * - MY DIRECTOR'S BRAIN (real extracted Arabic cinema rules — ZERO fake counters!)
 * - GLOBAL CINEMATIC LUT LIBRARY (imported .cube/.3dl files in filesDir/luts/ + license metadata + favorites)
 */
class AcademyLutRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("cinema_ai_academy_lut", Context.MODE_PRIVATE)

    val lutsDir: File = File(context.filesDir, "luts").apply { mkdirs() }

    // ---- Reference Films (AI FILM ACADEMY) ----
    fun loadReferences(): List<ReferenceFilmItem> {
        val raw = prefs.getString(KEY_REFS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val pObj = o.optJSONObject("profile")
                    add(
                        ReferenceFilmItem(
                            id = o.getString("id"),
                            uriString = o.optString("uriString"),
                            isExternalLink = o.optBoolean("isExternalLink", false),
                            fileName = o.optString("fileName"),
                            displayTitle = o.optString("displayTitle"),
                            description = o.optString("description"),
                            userLikedNotes = o.optString("userLikedNotes"),
                            school = CinemaSchool.fromId(o.optString("school")),
                            durationMs = o.optLong("durationMs", 0L),
                            sizeBytes = o.optLong("sizeBytes", 0L),
                            width = o.optInt("width", 1920),
                            height = o.optInt("height", 1080),
                            fps = o.optInt("fps", 30),
                            thumbnailPath = if (o.isNull("thumbnailPath")) null else o.optString("thumbnailPath"),
                            isFavorite = o.optBoolean("isFavorite", false),
                            status = StudyStatus.entries.firstOrNull { it.id == o.optString("status") } ?: StudyStatus.QUEUED,
                            progressPct = o.optInt("progressPct", 0),
                            errorMsg = if (o.isNull("errorMsg")) null else o.optString("errorMsg"),
                            similarToRefTitle = if (o.isNull("similarToRefTitle")) null else o.optString("similarToRefTitle"),
                            profile = pObj?.let { deserializeProfile(it) },
                            addedAtMs = o.optLong("addedAtMs", System.currentTimeMillis())
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveReferences(list: List<ReferenceFilmItem>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("uriString", r.uriString)
                put("isExternalLink", r.isExternalLink)
                put("fileName", r.fileName)
                put("displayTitle", r.displayTitle)
                put("description", r.description)
                put("userLikedNotes", r.userLikedNotes)
                put("school", r.school.id)
                put("durationMs", r.durationMs)
                put("sizeBytes", r.sizeBytes)
                put("width", r.width)
                put("height", r.height)
                put("fps", r.fps)
                put("thumbnailPath", r.thumbnailPath ?: JSONObject.NULL)
                put("isFavorite", r.isFavorite)
                put("status", r.status.id)
                put("progressPct", r.progressPct)
                put("errorMsg", r.errorMsg ?: JSONObject.NULL)
                put("similarToRefTitle", r.similarToRefTitle ?: JSONObject.NULL)
                put("addedAtMs", r.addedAtMs)
                r.profile?.let { put("profile", serializeProfile(it)) }
            })
        }
        prefs.edit().putString(KEY_REFS, arr.toString()).putLong(KEY_LAST_STUDY, System.currentTimeMillis()).apply()
    }

    // ---- Extracted Rules (MY DIRECTOR'S BRAIN) ----
    fun loadBrainRules(): List<ExtractedCinemaRule> {
        val raw = prefs.getString(KEY_RULES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        ExtractedCinemaRule(
                            id = o.getString("id"),
                            school = CinemaSchool.fromId(o.optString("school")),
                            sourceRefTitle = o.optString("sourceRefTitle"),
                            categoryAr = o.optString("categoryAr"),
                            ruleTextAr = o.optString("ruleTextAr"),
                            confidencePct = o.optInt("confidencePct", 85)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveBrainRules(rules: List<ExtractedCinemaRule>) {
        val arr = JSONArray()
        rules.forEach { rl ->
            arr.put(JSONObject().apply {
                put("id", rl.id)
                put("school", rl.school.id)
                put("sourceRefTitle", rl.sourceRefTitle)
                put("categoryAr", rl.categoryAr)
                put("ruleTextAr", rl.ruleTextAr)
                put("confidencePct", rl.confidencePct)
            })
        }
        prefs.edit().putString(KEY_RULES, arr.toString()).apply()
    }

    // ---- Imported / Custom LUT Library ----
    fun loadUserLuts(): List<LutLibraryItem> {
        val raw = prefs.getString(KEY_USER_LUTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val lObj = o.optJSONObject("license") ?: JSONObject()
                    val fmt = LutFormat.entries.firstOrNull { it.id == o.optString("format") } ?: LutFormat.CUBE
                    val colorsArr = o.optJSONArray("previewColors")
                    val colors = if (colorsArr != null && colorsArr.length() > 0) {
                        List(colorsArr.length()) { idx -> colorsArr.optLong(idx, 0xFFE8A838) }
                    } else listOf(0xFF1F2B38, 0xFFE8A838, 0xFF3B2416)
                    add(
                        LutLibraryItem(
                            id = o.getString("id"),
                            name = o.optString("name", "Custom LUT"),
                            category = LutCategory.fromId(o.optString("category")),
                            format = fmt,
                            descriptionAr = o.optString("descriptionAr"),
                            previewColors = colors,
                            mappedStyleId = o.optString("mappedStyleId", "custom_lut"),
                            localFilePath = if (o.isNull("localFilePath")) null else o.optString("localFilePath"),
                            isFavorite = o.optBoolean("isFavorite", false),
                            isImportedByUser = o.optBoolean("isImportedByUser", true),
                            isGeneratedCustom = o.optBoolean("isGeneratedCustom", false),
                            license = LutLicenseInfo(
                                sourceName = lObj.optString("sourceName", "مستورد بواسطة المستخدم"),
                                sourceUrl = lObj.optString("sourceUrl", ""),
                                author = lObj.optString("author", "غير محدد"),
                                licenseType = lObj.optString("licenseType", "حسب ملف المصدر"),
                                commercialAllowed = lObj.optBoolean("commercialAllowed", false),
                                redistributionAllowed = lObj.optBoolean("redistributionAllowed", false),
                                priceLabel = lObj.optString("priceLabel", "مملوك للمستخدم"),
                                importedAtMs = lObj.optLong("importedAtMs", System.currentTimeMillis())
                            )
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveUserLuts(list: List<LutLibraryItem>) {
        val arr = JSONArray()
        list.forEach { it ->
            arr.put(JSONObject().apply {
                put("id", it.id)
                put("name", it.name)
                put("category", it.category.id)
                put("format", it.format.id)
                put("descriptionAr", it.descriptionAr)
                put("previewColors", JSONArray().apply { it.previewColors.forEach { c -> put(c) } })
                put("mappedStyleId", it.mappedStyleId)
                put("localFilePath", it.localFilePath ?: JSONObject.NULL)
                put("isFavorite", it.isFavorite)
                put("isImportedByUser", it.isImportedByUser)
                put("isGeneratedCustom", it.isGeneratedCustom)
                put("license", JSONObject().apply {
                    put("sourceName", it.license.sourceName)
                    put("sourceUrl", it.license.sourceUrl)
                    put("author", it.license.author)
                    put("licenseType", it.license.licenseType)
                    put("commercialAllowed", it.license.commercialAllowed)
                    put("redistributionAllowed", it.license.redistributionAllowed)
                    put("priceLabel", it.license.priceLabel)
                    put("importedAtMs", it.license.importedAtMs)
                })
            })
        }
        prefs.edit().putString(KEY_USER_LUTS, arr.toString()).putLong(KEY_LAST_LUT, System.currentTimeMillis()).apply()
    }

    fun deleteUserLutFile(path: String?) {
        if (!path.isNullOrBlank()) {
            runCatching { File(path).delete() }
        }
    }

    fun getFavoriteLutIds(): Set<String> = prefs.getStringSet(KEY_FAV_LUTS, emptySet())?.toSet() ?: emptySet()

    fun toggleFavoriteLut(id: String): Set<String> {
        val next = getFavoriteLutIds().toMutableSet()
        if (!next.add(id)) next.remove(id)
        prefs.edit().putStringSet(KEY_FAV_LUTS, next).apply()
        return next
    }

    /**
     * Compute 100% REAL counters for MY DIRECTOR'S BRAIN & CINEMATIC KNOWLEDGE CENTER!
     */
    fun computeBrainStats(refs: List<ReferenceFilmItem>, rules: List<ExtractedCinemaRule>, userLuts: List<LutLibraryItem>): DirectorsBrainStats {
        val studied = refs.filter { it.status == StudyStatus.COMPLETED && it.profile != null }
        val builtInCount = LutLibraryEngine.builtInCatalog().size
        return DirectorsBrainStats(
            studiedFilmsCount = studied.size,
            editingStylesCount = studied.mapNotNull { it.profile?.pacingId }.distinct().size + rules.count { it.categoryAr == "مونتاج" },
            colorFingerprintsCount = studied.mapNotNull { it.profile?.recommendedStyleId }.distinct().size + userLuts.size,
            transitionRulesCount = rules.count { it.categoryAr == "انتقالات" },
            storyPatternsCount = rules.count { it.categoryAr == "قصة" },
            importedLutsCount = userLuts.size + builtInCount,
            schoolsWithRefsCount = refs.map { it.school }.distinct().size,
            recentRules = rules.takeLast(8).reversed(),
            lastStudyUpdateMs = prefs.getLong(KEY_LAST_STUDY, 0L),
            lastLutUpdateMs = prefs.getLong(KEY_LAST_LUT, 0L)
        )
    }

    private fun serializeProfile(p: ReferenceStyleProfile) = JSONObject().apply {
        put("refId", p.refId); put("title", p.title); put("school", p.school.id)
        put("avgShotLengthSec", p.avgShotLengthSec.toDouble()); put("cutRatePerMin", p.cutRatePerMin.toDouble())
        put("pacingId", p.pacingId); put("transitionDensity", p.transitionDensity.toDouble())
        put("preferredTransitionId", p.preferredTransitionId); put("introStyleAr", p.introStyleAr)
        put("climaxPositionRatio", p.climaxPositionRatio.toDouble()); put("outroStyleAr", p.outroStyleAr)
        put("dominantShotSizeAr", p.dominantShotSizeAr); put("cameraMotionStyleAr", p.cameraMotionStyleAr)
        put("avgCompositionScore", p.avgCompositionScore); put("zoomTendency", p.zoomTendency.toDouble())
        put("avgSharpness", p.avgSharpness); put("avgBrightness", p.avgBrightness)
        put("avgSaturation", p.avgSaturation); put("avgContrast", p.avgContrast.toDouble())
        put("warmthBias", p.warmthBias.toDouble()); put("shadowToneAr", p.shadowToneAr)
        put("highlightToneAr", p.highlightToneAr); put("skinTonePresence", p.skinTonePresence.toDouble())
        put("recommendedStyleId", p.recommendedStyleId); put("estimatedBpm", p.estimatedBpm)
        put("audioDynamicRange", p.audioDynamicRange.toDouble()); put("usesSilenceBreath", p.usesSilenceBreath)
        put("audioSummaryAr", p.audioSummaryAr); put("emotionalArcSummaryAr", p.emotionalArcSummaryAr)
        put("hookStrength", p.hookStrength); put("reportSummaryAr", p.reportSummaryAr)
        put("analyzedAtMs", p.analyzedAtMs)
    }

    private fun deserializeProfile(o: JSONObject) = ReferenceStyleProfile(
        refId = o.optString("refId"), title = o.optString("title"), school = CinemaSchool.fromId(o.optString("school")),
        avgShotLengthSec = o.optDouble("avgShotLengthSec", 3.5).toFloat(), cutRatePerMin = o.optDouble("cutRatePerMin", 18.0).toFloat(),
        pacingId = o.optString("pacingId", "balanced"), transitionDensity = o.optDouble("transitionDensity", 0.3).toFloat(),
        preferredTransitionId = o.optString("preferredTransitionId", "hard_cut"), introStyleAr = o.optString("introStyleAr"),
        climaxPositionRatio = o.optDouble("climaxPositionRatio", 0.65).toFloat(), outroStyleAr = o.optString("outroStyleAr"),
        dominantShotSizeAr = o.optString("dominantShotSizeAr"), cameraMotionStyleAr = o.optString("cameraMotionStyleAr"),
        avgCompositionScore = o.optInt("avgCompositionScore", 72), zoomTendency = o.optDouble("zoomTendency", 0.3).toFloat(),
        avgSharpness = o.optInt("avgSharpness", 72), avgBrightness = o.optInt("avgBrightness", 128),
        avgSaturation = o.optInt("avgSaturation", 45), avgContrast = o.optDouble("avgContrast", 1.0).toFloat(),
        warmthBias = o.optDouble("warmthBias", 6.0).toFloat(), shadowToneAr = o.optString("shadowToneAr"),
        highlightToneAr = o.optString("highlightToneAr"), skinTonePresence = o.optDouble("skinTonePresence", 0.0).toFloat(),
        recommendedStyleId = o.optString("recommendedStyleId", "cinematic_warm"), estimatedBpm = o.optInt("estimatedBpm", 96),
        audioDynamicRange = o.optDouble("audioDynamicRange", 0.5).toFloat(), usesSilenceBreath = o.optBoolean("usesSilenceBreath", false),
        audioSummaryAr = o.optString("audioSummaryAr"), emotionalArcSummaryAr = o.optString("emotionalArcSummaryAr"),
        hookStrength = o.optInt("hookStrength", 75), reportSummaryAr = o.optString("reportSummaryAr"),
        analyzedAtMs = o.optLong("analyzedAtMs", System.currentTimeMillis())
    )

    companion object {
        private const val KEY_REFS = "academy_reference_films"
        private const val KEY_RULES = "directors_brain_rules"
        private const val KEY_USER_LUTS = "global_user_luts"
        private const val KEY_FAV_LUTS = "global_fav_luts"
        private const val KEY_LAST_STUDY = "last_study_ts"
        private const val KEY_LAST_LUT = "last_lut_ts"
    }
}
