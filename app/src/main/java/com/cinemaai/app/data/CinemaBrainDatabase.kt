package com.cinemaai.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.cinemaai.app.model.*
import org.json.JSONArray
import org.json.JSONObject

/**
 * Real SQLite database powering AI FILM ACADEMY & MY DIRECTOR'S BRAIN.
 * Normalized schema with foreign keys (ON DELETE CASCADE) so deleting or re-analyzing
 * any reference film affects ONLY that film's own stages, profile, and extracted rules!
 */
class CinemaBrainDatabase(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS reference_films (
                id TEXT PRIMARY KEY,
                uri_string TEXT NOT NULL,
                is_external INTEGER NOT NULL DEFAULT 0,
                file_name TEXT NOT NULL,
                display_title TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                user_notes TEXT NOT NULL DEFAULT '',
                school_id TEXT NOT NULL,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                size_bytes INTEGER NOT NULL DEFAULT 0,
                width INTEGER NOT NULL DEFAULT 1920,
                height INTEGER NOT NULL DEFAULT 1080,
                fps INTEGER NOT NULL DEFAULT 30,
                thumbnail_path TEXT,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'queued',
                progress_pct INTEGER NOT NULL DEFAULT 0,
                error_msg TEXT,
                similar_to_title TEXT,
                added_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS study_stages (
                ref_id TEXT NOT NULL,
                stage_id TEXT NOT NULL,
                status TEXT NOT NULL,
                progress_pct INTEGER NOT NULL DEFAULT 0,
                detail_ar TEXT NOT NULL DEFAULT '',
                PRIMARY KEY (ref_id, stage_id),
                FOREIGN KEY (ref_id) REFERENCES reference_films(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS style_profiles (
                ref_id TEXT PRIMARY KEY,
                school_id TEXT NOT NULL,
                recommended_style_id TEXT NOT NULL,
                pacing_id TEXT NOT NULL,
                profile_json TEXT NOT NULL,
                analyzed_at_ms INTEGER NOT NULL,
                FOREIGN KEY (ref_id) REFERENCES reference_films(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS cinema_rules (
                id TEXT PRIMARY KEY,
                source_ref_id TEXT NOT NULL,
                school_id TEXT NOT NULL,
                source_ref_title TEXT NOT NULL,
                category_ar TEXT NOT NULL,
                rule_text_ar TEXT NOT NULL,
                tags TEXT NOT NULL DEFAULT '',
                confidence_pct INTEGER NOT NULL DEFAULT 85,
                FOREIGN KEY (source_ref_id) REFERENCES reference_films(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS lut_items (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                category_id TEXT NOT NULL,
                format_id TEXT NOT NULL,
                description_ar TEXT NOT NULL,
                preview_colors_json TEXT NOT NULL,
                mapped_style_id TEXT NOT NULL,
                local_file_path TEXT,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                is_generated INTEGER NOT NULL DEFAULT 0,
                license_json TEXT NOT NULL,
                imported_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS cinematic_presets (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                desc_ar TEXT NOT NULL,
                mix_json TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    // ---- Reference Films CRUD ----
    fun upsertReference(item: ReferenceFilmItem) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("id", item.id)
            put("uri_string", item.uriString)
            put("is_external", if (item.isExternalLink) 1 else 0)
            put("file_name", item.fileName)
            put("display_title", item.displayTitle)
            put("description", item.description)
            put("user_notes", item.userLikedNotes)
            put("school_id", item.school.id)
            put("duration_ms", item.durationMs)
            put("size_bytes", item.sizeBytes)
            put("width", item.width)
            put("height", item.height)
            put("fps", item.fps)
            put("thumbnail_path", item.thumbnailPath)
            put("is_favorite", if (item.isFavorite) 1 else 0)
            put("status", item.status.id)
            put("progress_pct", item.progressPct)
            put("error_msg", item.errorMsg)
            put("similar_to_title", item.similarToRefTitle)
            put("added_at_ms", item.addedAtMs)
        }
        db.insertWithOnConflict("reference_films", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        // Save stages if provided
        if (item.stages.isNotEmpty()) {
            saveStages(item.id, item.stages)
        }
    }

    fun saveStages(refId: String, stages: List<StudyStageProgress>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            stages.forEach { st ->
                val cv = ContentValues().apply {
                    put("ref_id", refId)
                    put("stage_id", st.stage.id)
                    put("status", st.status)
                    put("progress_pct", st.progressPct)
                    put("detail_ar", st.detailAr)
                }
                db.insertWithOnConflict("study_stages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Atomically commits completed profile + rules + marks film 'completed'!
     * Guarantees studiedFilmsCount NEVER increments unless profile & rules actually saved!
     */
    fun commitCompletedStudy(
        refId: String,
        profile: ReferenceStyleProfile,
        rules: List<ExtractedCinemaRule>,
        similarToTitle: String?
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict(
                "style_profiles", null,
                ContentValues().apply {
                    put("ref_id", refId)
                    put("school_id", profile.school.id)
                    put("recommended_style_id", profile.recommendedStyleId)
                    put("pacing_id", profile.pacingId)
                    put("profile_json", serializeProfile(profile))
                    put("analyzed_at_ms", profile.analyzedAtMs)
                },
                SQLiteDatabase.CONFLICT_REPLACE
            )
            // Replace ONLY rules belonging to this exact reference film
            db.delete("cinema_rules", "source_ref_id = ?", arrayOf(refId))
            rules.forEach { r ->
                db.insertWithOnConflict(
                    "cinema_rules", null,
                    ContentValues().apply {
                        put("id", r.id)
                        put("source_ref_id", refId)
                        put("school_id", r.school.id)
                        put("source_ref_title", r.sourceRefTitle)
                        put("category_ar", r.categoryAr)
                        put("rule_text_ar", r.ruleTextAr)
                        put("tags", r.tags)
                        put("confidence_pct", r.confidencePct)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            // Mark film completed ONLY after profile & rules succeeded!
            db.update(
                "reference_films",
                ContentValues().apply {
                    put("status", StudyStatus.COMPLETED.id)
                    put("progress_pct", 100)
                    put("similar_to_title", similarToTitle)
                    put("error_msg", null as String?)
                },
                "id = ?",
                arrayOf(refId)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteReferenceIsolated(refId: String) {
        // ON DELETE CASCADE cleans study_stages, style_profiles, and cinema_rules for ONLY this refId!
        writableDatabase.delete("reference_films", "id = ?", arrayOf(refId))
    }

    fun resetReferenceForReanalysis(refId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("study_stages", "ref_id = ?", arrayOf(refId))
            db.delete("style_profiles", "ref_id = ?", arrayOf(refId))
            db.delete("cinema_rules", "source_ref_id = ?", arrayOf(refId))
            db.update(
                "reference_films",
                ContentValues().apply {
                    put("status", StudyStatus.QUEUED.id)
                    put("progress_pct", 0)
                    put("error_msg", null as String?)
                },
                "id = ?",
                arrayOf(refId)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getAllReferences(): List<ReferenceFilmItem> {
        val db = readableDatabase
        val profiles = mutableMapOf<String, ReferenceStyleProfile>()
        db.rawQuery("SELECT ref_id, profile_json FROM style_profiles", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                runCatching { deserializeProfile(JSONObject(c.getString(1))) }.getOrNull()?.let { profiles[id] = it }
            }
        }
        val stagesMap = mutableMapOf<String, MutableList<StudyStageProgress>>()
        db.rawQuery("SELECT ref_id, stage_id, status, progress_pct, detail_ar FROM study_stages", null).use { c ->
            while (c.moveToNext()) {
                val rid = c.getString(0)
                val stEnum = StudyStageId.entries.firstOrNull { it.id == c.getString(1) } ?: continue
                stagesMap.getOrPut(rid) { mutableListOf() }.add(
                    StudyStageProgress(stEnum, c.getString(2), c.getInt(3), c.getString(4))
                )
            }
        }
        val out = mutableListOf<ReferenceFilmItem>()
        db.rawQuery("SELECT * FROM reference_films ORDER BY added_at_ms DESC", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(c.getColumnIndexOrThrow("id"))
                out.add(
                    ReferenceFilmItem(
                        id = id,
                        uriString = c.getString(c.getColumnIndexOrThrow("uri_string")),
                        isExternalLink = c.getInt(c.getColumnIndexOrThrow("is_external")) == 1,
                        fileName = c.getString(c.getColumnIndexOrThrow("file_name")),
                        displayTitle = c.getString(c.getColumnIndexOrThrow("display_title")),
                        description = c.getString(c.getColumnIndexOrThrow("description")),
                        userLikedNotes = c.getString(c.getColumnIndexOrThrow("user_notes")),
                        school = CinemaSchool.fromId(c.getString(c.getColumnIndexOrThrow("school_id"))),
                        durationMs = c.getLong(c.getColumnIndexOrThrow("duration_ms")),
                        sizeBytes = c.getLong(c.getColumnIndexOrThrow("size_bytes")),
                        width = c.getInt(c.getColumnIndexOrThrow("width")),
                        height = c.getInt(c.getColumnIndexOrThrow("height")),
                        fps = c.getInt(c.getColumnIndexOrThrow("fps")),
                        thumbnailPath = c.getString(c.getColumnIndexOrThrow("thumbnail_path")),
                        isFavorite = c.getInt(c.getColumnIndexOrThrow("is_favorite")) == 1,
                        status = StudyStatus.entries.firstOrNull { it.id == c.getString(c.getColumnIndexOrThrow("status")) } ?: StudyStatus.QUEUED,
                        progressPct = c.getInt(c.getColumnIndexOrThrow("progress_pct")),
                        errorMsg = c.getString(c.getColumnIndexOrThrow("error_msg")),
                        similarToRefTitle = c.getString(c.getColumnIndexOrThrow("similar_to_title")),
                        profile = profiles[id],
                        stages = (stagesMap[id] ?: emptyList()).sortedBy { it.stage.order },
                        addedAtMs = c.getLong(c.getColumnIndexOrThrow("added_at_ms"))
                    )
                )
            }
        }
        return out
    }

    // ---- Searchable Cinematic Knowledge Base ----
    fun searchRules(query: String, schoolFilter: CinemaSchool? = null): List<ExtractedCinemaRule> {
        val db = readableDatabase
        val q = query.trim()
        val args = mutableListOf<String>()
        val where = mutableListOf<String>()
        if (q.isNotBlank()) {
            where.add("(rule_text_ar LIKE ? OR category_ar LIKE ? OR tags LIKE ? OR source_ref_title LIKE ?)")
            val like = "%$q%"
            args.add(like); args.add(like); args.add(like); args.add(like)
        }
        if (schoolFilter != null) {
            where.add("school_id = ?")
            args.add(schoolFilter.id)
        }
        val sql = "SELECT id, source_ref_id, school_id, source_ref_title, category_ar, rule_text_ar, tags, confidence_pct FROM cinema_rules" +
            (if (where.isNotEmpty()) " WHERE " + where.joinToString(" AND ") else "") +
            " ORDER BY confidence_pct DESC LIMIT 80"
        val out = mutableListOf<ExtractedCinemaRule>()
        db.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ExtractedCinemaRule(
                        id = c.getString(0),
                        sourceRefId = c.getString(1),
                        school = CinemaSchool.fromId(c.getString(2)),
                        sourceRefTitle = c.getString(3),
                        categoryAr = c.getString(4),
                        ruleTextAr = c.getString(5),
                        tags = c.getString(6),
                        confidencePct = c.getInt(7)
                    )
                )
            }
        }
        return out
    }

    // ---- 100% REAL SQL COUNT(*) Counters ----
    fun queryRealBrainStats(builtInValidLutCount: Int): DirectorsBrainStats {
        val db = readableDatabase
        fun scalar(sql: String): Int = db.rawQuery(sql, null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        fun scalarLong(sql: String): Long = db.rawQuery(sql, null).use { if (it.moveToFirst()) it.getLong(0) else 0L }

        val studied = scalar("SELECT COUNT(*) FROM reference_films r INNER JOIN style_profiles p ON r.id = p.ref_id WHERE r.status = 'completed'")
        val editingProfiles = scalar("SELECT COUNT(*) FROM style_profiles")
        val colorFingerprints = scalar("SELECT COUNT(DISTINCT recommended_style_id) FROM style_profiles")
        val transRules = scalar("SELECT COUNT(*) FROM cinema_rules WHERE category_ar = 'انتقالات'")
        val storyRules = scalar("SELECT COUNT(*) FROM cinema_rules WHERE category_ar = 'قصة'")
        val totalRules = scalar("SELECT COUNT(*) FROM cinema_rules")
        val userLuts = scalar("SELECT COUNT(*) FROM lut_items")
        val schoolsActive = scalar("SELECT COUNT(DISTINCT school_id) FROM style_profiles")
        val presetsCount = scalar("SELECT COUNT(*) FROM cinematic_presets")
        val lastStudy = scalarLong("SELECT IFNULL(MAX(analyzed_at_ms), 0) FROM style_profiles")
        val lastLut = scalarLong("SELECT IFNULL(MAX(imported_at_ms), 0) FROM lut_items")

        return DirectorsBrainStats(
            studiedFilmsCount = studied,
            editingStylesCount = editingProfiles,
            colorFingerprintsCount = colorFingerprints,
            transitionRulesCount = transRules,
            storyPatternsCount = storyRules,
            totalRulesCount = totalRules,
            builtInLutsCount = builtInValidLutCount,
            userImportedLutsCount = userLuts,
            schoolsWithRefsCount = schoolsActive,
            presetsCount = presetsCount,
            recentRules = searchRules("").take(12),
            lastStudyUpdateMs = lastStudy,
            lastLutUpdateMs = lastLut
        )
    }

    // ---- User LUTs ----
    fun upsertLut(item: LutLibraryItem) {
        writableDatabase.insertWithOnConflict(
            "lut_items", null,
            ContentValues().apply {
                put("id", item.id)
                put("name", item.name)
                put("category_id", item.category.id)
                put("format_id", item.format.id)
                put("description_ar", item.descriptionAr)
                put("preview_colors_json", JSONArray().apply { item.previewColors.forEach { put(it) } }.toString())
                put("mapped_style_id", item.mappedStyleId)
                put("local_file_path", item.localFilePath)
                put("is_favorite", if (item.isFavorite) 1 else 0)
                put("is_generated", if (item.isGeneratedCustom) 1 else 0)
                put("license_json", JSONObject().apply {
                    put("sourceName", item.license.sourceName)
                    put("sourceUrl", item.license.sourceUrl)
                    put("author", item.license.author)
                    put("licenseType", item.license.licenseType)
                    put("commercialAllowed", item.license.commercialAllowed)
                    put("redistributionAllowed", item.license.redistributionAllowed)
                    put("priceLabel", item.license.priceLabel)
                    put("importedAtMs", item.license.importedAtMs)
                }.toString())
                put("imported_at_ms", item.license.importedAtMs)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getAllUserLuts(): List<LutLibraryItem> {
        val out = mutableListOf<LutLibraryItem>()
        readableDatabase.rawQuery("SELECT * FROM lut_items ORDER BY imported_at_ms DESC", null).use { c ->
            while (c.moveToNext()) {
                val cArr = runCatching { JSONArray(c.getString(c.getColumnIndexOrThrow("preview_colors_json"))) }.getOrNull()
                val colors = if (cArr != null && cArr.length() > 0) List(cArr.length()) { idx -> cArr.optLong(idx, 0xFFE8A838) } else listOf(0xFF1F2B38, 0xFFE8A838)
                val lObj = runCatching { JSONObject(c.getString(c.getColumnIndexOrThrow("license_json"))) }.getOrDefault(JSONObject())
                out.add(
                    LutLibraryItem(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        category = LutCategory.fromId(c.getString(c.getColumnIndexOrThrow("category_id"))),
                        format = LutFormat.entries.firstOrNull { it.id == c.getString(c.getColumnIndexOrThrow("format_id")) } ?: LutFormat.CUBE,
                        descriptionAr = c.getString(c.getColumnIndexOrThrow("description_ar")),
                        previewColors = colors,
                        mappedStyleId = c.getString(c.getColumnIndexOrThrow("mapped_style_id")),
                        localFilePath = c.getString(c.getColumnIndexOrThrow("local_file_path")),
                        isFavorite = c.getInt(c.getColumnIndexOrThrow("is_favorite")) == 1,
                        isImportedByUser = true,
                        isGeneratedCustom = c.getInt(c.getColumnIndexOrThrow("is_generated")) == 1,
                        license = LutLicenseInfo(
                            sourceName = lObj.optString("sourceName", "مستورد بواسطة المستخدم"),
                            sourceUrl = lObj.optString("sourceUrl", ""),
                            author = lObj.optString("author", "غير محدد"),
                            licenseType = lObj.optString("licenseType", "حسب ملف المصدر"),
                            commercialAllowed = lObj.optBoolean("commercialAllowed", false),
                            redistributionAllowed = lObj.optBoolean("redistributionAllowed", false),
                            priceLabel = lObj.optString("priceLabel", "مستورد محليًا"),
                            importedAtMs = lObj.optLong("importedAtMs", System.currentTimeMillis())
                        )
                    )
                )
            }
        }
        return out
    }

    fun deleteLut(lutId: String) {
        writableDatabase.delete("lut_items", "id = ?", arrayOf(lutId))
    }

    // ---- Cinematic Presets (saved Mix Cinematic Styles combinations!) ----
    fun upsertPreset(preset: CinematicPreset) {
        val m = preset.mix
        val mixJson = JSONObject().apply {
            put("colorRefId", m.colorRefId ?: JSONObject.NULL); put("colorWeight", m.colorWeight.toDouble())
            put("transitionRefId", m.transitionRefId ?: JSONObject.NULL); put("transitionWeight", m.transitionWeight.toDouble())
            put("pacingRefId", m.pacingRefId ?: JSONObject.NULL); put("pacingWeight", m.pacingWeight.toDouble())
            put("storyRefId", m.storyRefId ?: JSONObject.NULL); put("storyWeight", m.storyWeight.toDouble())
            put("audioRefId", m.audioRefId ?: JSONObject.NULL); put("audioWeight", m.audioWeight.toDouble())
            put("motionRefId", m.motionRefId ?: JSONObject.NULL); put("motionWeight", m.motionWeight.toDouble())
            put("fxRefId", m.fxRefId ?: JSONObject.NULL); put("fxWeight", m.fxWeight.toDouble())
        }.toString()
        writableDatabase.insertWithOnConflict(
            "cinematic_presets", null,
            ContentValues().apply {
                put("id", preset.id)
                put("name", preset.name)
                put("desc_ar", preset.descAr)
                put("mix_json", mixJson)
                put("created_at_ms", preset.createdAtMs)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getAllPresets(): List<CinematicPreset> {
        val out = mutableListOf<CinematicPreset>()
        readableDatabase.rawQuery("SELECT id, name, desc_ar, mix_json, created_at_ms FROM cinematic_presets ORDER BY created_at_ms DESC", null).use { c ->
            while (c.moveToNext()) {
                val o = runCatching { JSONObject(c.getString(3)) }.getOrDefault(JSONObject())
                val mix = StyleMixConfig(
                    colorRefId = if (o.isNull("colorRefId")) null else o.optString("colorRefId"),
                    colorWeight = o.optDouble("colorWeight", 0.85).toFloat(),
                    transitionRefId = if (o.isNull("transitionRefId")) null else o.optString("transitionRefId"),
                    transitionWeight = o.optDouble("transitionWeight", 0.70).toFloat(),
                    pacingRefId = if (o.isNull("pacingRefId")) null else o.optString("pacingRefId"),
                    pacingWeight = o.optDouble("pacingWeight", 0.80).toFloat(),
                    storyRefId = if (o.isNull("storyRefId")) null else o.optString("storyRefId"),
                    storyWeight = o.optDouble("storyWeight", 0.80).toFloat(),
                    audioRefId = if (o.isNull("audioRefId")) null else o.optString("audioRefId"),
                    audioWeight = o.optDouble("audioWeight", 0.75).toFloat(),
                    motionRefId = if (o.isNull("motionRefId")) null else o.optString("motionRefId"),
                    motionWeight = o.optDouble("motionWeight", 0.65).toFloat(),
                    fxRefId = if (o.isNull("fxRefId")) null else o.optString("fxRefId"),
                    fxWeight = o.optDouble("fxWeight", 0.50).toFloat()
                )
                out.add(CinematicPreset(c.getString(0), c.getString(1), c.getString(2), mix, c.getLong(4)))
            }
        }
        return out
    }

    fun deletePreset(id: String) {
        writableDatabase.delete("cinematic_presets", "id = ?", arrayOf(id))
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
    }.toString()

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
        private const val DB_NAME = "cinema_brain.db"
        private const val DB_VERSION = 1
    }
}
