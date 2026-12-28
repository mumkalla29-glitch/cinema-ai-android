package com.cinemaai.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import com.cinemaai.app.model.*
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * GLOBAL CINEMATIC LUT LIBRARY Engine:
 * - Parses & validates BOTH .cube AND .3dl 3D LUT formats!
 * - Official legal source directory (IWLTBAP, RocketStock, FilterGrade, FreshLUTs, CinePacks — NO scraping!)
 * - 30+ calibrated built-in cinematic looks organized across all 7 categories
 * - Per-scene smart LUT/grade chooser (ocean / mountain / sunset / wedding / indoor / night / commercial)
 * - My Custom LUT Generator: turns Arabic description into a real valid LUT_3D_SIZE 17 .cube file!
 */
object LutLibraryEngine {

    /**
     * Trusted Legal External LUT Sources Directory (Section 8 & 11)
     */
    val trustedSources: List<LutSourceDirectoryEntry> = listOf(
        LutSourceDirectoryEntry(
            name = "IWLTBAP",
            url = "https://luts.iwltbap.com/",
            descAr = "مجموعة شهيرة من فلاتر السينما والأفلام (حزمة مجانية رسمية + حزم احترافية).",
            licenseSummaryAr = "تحقق من ترخيص الحزمة على الموقع الرسمي قبل الاستخدام التجاري.",
            supportedFormats = ".CUBE / .3DL",
            hasOfficialFreePack = true
        ),
        LutSourceDirectoryEntry(
            name = "RocketStock",
            url = "https://www.rocketstock.com/free-after-effects-templates/35-free-luts-for-color-grading-videos/",
            descAr = "35 فلتر LUT مجاني رسميًا للأفلام والرحلات والمونتاج اليومي.",
            licenseSummaryAr = "مجاني للاستخدام في مشاريعك وفق شروط RocketStock الرسمية.",
            supportedFormats = ".CUBE",
            hasOfficialFreePack = true
        ),
        LutSourceDirectoryEntry(
            name = "FreshLUTs",
            url = "https://freshluts.com/",
            descAr = "مكتبة ضخمة من فلاتر LUT التي ينشرها صناع الألوان حول العالم.",
            licenseSummaryAr = "راجع ترخيص كل فلتر قبل الاستخدام التجاري أو إعادة التوزيع.",
            supportedFormats = ".CUBE / .3DL",
            hasOfficialFreePack = true
        ),
        LutSourceDirectoryEntry(
            name = "FilterGrade",
            url = "https://filtergrade.com/product-category/video/luts/",
            descAr = "حزم فلاتر أعراس وسينما وإعلانات احترافية من ملونين معتمدين.",
            licenseSummaryAr = "حزم مجانية ومدفوعة بترخيص واضح عند الشراء/التنزيل الرسمي.",
            supportedFormats = ".CUBE / .3DL",
            hasOfficialFreePack = true
        ),
        LutSourceDirectoryEntry(
            name = "CinePacks",
            url = "https://cinepacks.store/collections/free-packs",
            descAr = "حزم مؤثرات وألوان مجانية ومدفوعة لصناع الفيديو والإعلانات.",
            licenseSummaryAr = "راجع رخصة الحزمة الرسمية من المتجر قبل النشر.",
            supportedFormats = ".CUBE",
            hasOfficialFreePack = true
        )
    )

    /**
     * Built-in 7-Category Global Look Catalog (100% offline, instant preview, zero licensing issues!)
     */
    fun builtInCatalog(): List<LutLibraryItem> {
        val now = 1735257600000L
        fun builtin(id: String, name: String, cat: LutCategory, desc: String, colors: List<Long>, styleId: String) =
            LutLibraryItem(
                id = id, name = name, category = cat, format = LutFormat.CUBE,
                descriptionAr = desc, previewColors = colors, mappedStyleId = styleId,
                localFilePath = "asset://luts/$id.cube",
                license = LutLicenseInfo(
                    sourceName = "CINEMA AI Built-in (.CUBE 17³)", sourceUrl = "",
                    author = "CINEMA AI Studio", licenseType = "ملف .CUBE حقيقي مدمج مجاني",
                    commercialAllowed = true, redistributionAllowed = false,
                    priceLabel = "مجاني مدمج", importedAtMs = now
                )
            )
        return listOf(
            // CINEMATIC
            builtin("lut_teal_orange", "Hollywood Teal & Orange", LutCategory.CINEMATIC, "ظلال تيل باردة وهايلايت عنبري هوليوودي", listOf(0xFF0B3D4A, 0xFF1E7B78, 0xFFEC7C2E), "teal_orange"),
            builtin("lut_film_print", "Film Print Look", LutCategory.CINEMATIC, "تدرج فيلم 35mm مع ظلال مرفوعة ناعمة", listOf(0xFF23221F, 0xFF7C6B57, 0xFFDCD3C2), "film_look"),
            builtin("lut_kodak", "Kodak Inspired", LutCategory.CINEMATIC, "دفء كلاسيكي مستوحى من خامات كوداك", listOf(0xFF3B2416, 0xFFB86F34, 0xFFF2BE72), "cinematic_warm"),
            builtin("lut_fuji", "Fuji Inspired", LutCategory.CINEMATIC, "خضرة ناعمة وبشرة نقية متوازنة", listOf(0xFF1D352E, 0xFF4F8273, 0xFFE6DEC8), "tropical_nature"),
            builtin("lut_vintage", "Vintage Cinema", LutCategory.CINEMATIC, "ذكريات دافئة ولمسة باهتة أنيقة", listOf(0xFF3E3125, 0xFF9F8467, 0xFFE5D2B5), "vintage_film"),
            builtin("lut_anamorphic", "Anamorphic Look", LutCategory.CINEMATIC, "عمق وتباين شاشة السينما العريضة", listOf(0xFF13202E, 0xFF4A6B82, 0xFFE8A838), "teal_orange"),
            // NATURE
            builtin("lut_tropical", "Tropical Green", LutCategory.NATURE, "خضرة استوائية حيوية غير فاقعة", listOf(0xFF0E3D2E, 0xFF1D8A6B, 0xFF8CD9B7), "tropical_nature"),
            builtin("lut_ocean", "Ocean Blue", LutCategory.NATURE, "إبراز البحر والسماء بصفاء سينمائي", listOf(0xFF0A243F, 0xFF1A659E, 0xFF7FD1EC), "ocean_blue"),
            builtin("lut_forest", "Forest Cinematic", LutCategory.NATURE, "أخضر عميق درامي للغابات والأشجار", listOf(0xFF11261B, 0xFF2E5E42, 0xFFA2B98B), "tropical_nature"),
            builtin("lut_mountain", "Mountain Film", LutCategory.NATURE, "تباين بارد ووضوح للقمم والضباب", listOf(0xFF1F2B38, 0xFF566B7A, 0xFFC8D3D9), "documentary_look"),
            builtin("lut_sunset", "Golden Sunset", LutCategory.NATURE, "توهج ذهبي غروبي غني", listOf(0xFF5A2A12, 0xFFD97706, 0xFFFDE08D), "golden_hour"),
            builtin("lut_desert", "Desert Gold", LutCategory.NATURE, "برونز ورمال ذهبية للصحراء والوديان", listOf(0xFF422917, 0xFFA66F3A, 0xFFEED1A4), "desert_cinema"),
            builtin("lut_nat_land", "Natural Landscape", LutCategory.NATURE, "توازن طبيعي نقي للمناظر الواسعة", listOf(0xFF34495E, 0xFF6B8E78, 0xFFD8D5C5), "clean_natural"),
            // WEDDING
            builtin("lut_wed_lux", "Luxury Wedding", LutCategory.WEDDING, "إضاءة عاجية فاخرة وحماية مثالية للبشرة", listOf(0xFF4A3B32, 0xFFBFA084, 0xFFF8EDE3), "wedding_luxury"),
            builtin("lut_wed_warm", "Warm Romantic", LutCategory.WEDDING, "رومانسية دافئة للأعراس والمناسبات", listOf(0xFF4D2F24, 0xFFC88A65, 0xFFFBE7D2), "cinematic_warm"),
            builtin("lut_wed_skin", "Soft Skin Tone", LutCategory.WEDDING, "معالجة لطيفة تحافظ على نقاء البشرة", listOf(0xFF5E473D, 0xFFC9A690, 0xFFF5E6DA), "wedding_luxury"),
            builtin("lut_wed_fine", "Fine Art Wedding", LutCategory.WEDDING, "سطوع ناعم وظلال مفتوحة أنيقة", listOf(0xFF54514C, 0xFFAEA396, 0xFFF6F2EC), "indoor_soft_light"),
            builtin("lut_wed_gold", "Golden Wedding", LutCategory.WEDDING, "لمسة ذهبية احتفالية دافئة", listOf(0xFF4C3319, 0xFFD49B3E, 0xFFFBE8B5), "golden_hour"),
            // TRAVEL
            builtin("lut_trv_adv", "Adventure Travel", LutCategory.TRAVEL, "طاقة لونية متزنة للرحلات والمغامرات", listOf(0xFF193545, 0xFF2E856E, 0xFFEBA849), "teal_orange"),
            builtin("lut_trv_road", "Cinematic Road Trip", LutCategory.TRAVEL, "دفء الأسفلت والغروب والسفر الطويل", listOf(0xFF33261F, 0xFFA96B3D, 0xFFF0CB92), "desert_cinema"),
            builtin("lut_trv_moody", "Moody Travel", LutCategory.TRAVEL, "أجواء سفر هادئة ودرامية", listOf(0xFF151C26, 0xFF3D5066, 0xFF9BA8B4), "moody_cinematic"),
            // INDOOR
            builtin("lut_ind_warm", "Warm Interior", LutCategory.INDOOR, "دفء متوازن للمقاهي والغرف", listOf(0xFF3B2D24, 0xFF9B7D66, 0xFFECDBC9), "cinematic_warm"),
            builtin("lut_ind_white", "Clean White", LutCategory.INDOOR, "تصحيح اصفرار الإضاءة الداخلية وإبراز البياض", listOf(0xFF2D2B2F, 0xFF8C8278, 0xFFEFECE6), "indoor_soft_light"),
            builtin("lut_ind_hotel", "Luxury Hotel", LutCategory.INDOOR, "فخامة هادئة للإضاءة المعمارية", listOf(0xFF26201D, 0xFF8C735B, 0xFFEADBC8), "film_look"),
            builtin("lut_ind_low", "Low Light Interior", LutCategory.INDOOR, "رفع الظلال بلطف بدون بهتان", listOf(0xFF1C2029, 0xFF555E6E, 0xFFB8BFC9), "indoor_soft_light"),
            // NIGHT
            builtin("lut_ngt_blue", "Moody Blue", LutCategory.NIGHT, "ليل سينمائي أزرق عميق", listOf(0xFF0D111A, 0xFF263348, 0xFF60748E), "moody_cinematic"),
            builtin("lut_ngt_neon", "Neon Cinema", LutCategory.NIGHT, "أضواء نيون حضرية جذابة", listOf(0xFF0A0F24, 0xFF2D4696, 0xFFCE5A8E), "urban_night"),
            builtin("lut_ngt_street", "Night Street", LutCategory.NIGHT, "تباين حاد للشوارع الليلية", listOf(0xFF0B0E17, 0xFF2C4257, 0xFFE8A838), "urban_night"),
            // COMMERCIAL
            builtin("lut_com_prod", "Premium Product", LutCategory.COMMERCIAL, "ألوان نظيفة ودقيقة لعرض المنتجات", listOf(0xFF2B313A, 0xFF6D7A8C, 0xFFE5EAF0), "clean_natural"),
            builtin("lut_com_fash", "Fashion Film", LutCategory.COMMERCIAL, "نعومة وتباين أنيق لأفلام الموضة", listOf(0xFF23221F, 0xFF807060, 0xFFEBE2D7), "film_look"),
            builtin("lut_com_auto", "Automotive Cinema", LutCategory.COMMERCIAL, "تباين حاد ولمعان معدني للسيارات", listOf(0xFF0E141C, 0xFF3A4F63, 0xFFE07A2E), "teal_orange"),
            builtin("lut_com_bw", "Timeless Monochrome", LutCategory.COMMERCIAL, "أبيض وأسود سينمائي فاخر", listOf(0xFF070709, 0xFF52525B, 0xFFE4E4E7), "bw_classic")
        )
    }

    /**
     * V9.0: Maps EVERY built-in CinematicStyle to a real bundled 3D .cube LUT file in assets/luts/
     * so hardware GPU color grading ALWAYS executes real 3D LUT color science on every MP4 frame!
     */
    fun defaultAssetLutRefForStyle(style: CinematicStyle): String? {
        val id = when (style) {
            CinematicStyle.TEAL_ORANGE -> "lut_teal_orange"
            CinematicStyle.CINEMATIC_WARM -> "lut_kodak"
            CinematicStyle.WEDDING_LUXURY -> "lut_wed_lux"
            CinematicStyle.GOLDEN_HOUR -> "lut_sunset"
            CinematicStyle.TROPICAL_NATURE -> "lut_tropical"
            CinematicStyle.OCEAN_BLUE -> "lut_ocean"
            CinematicStyle.DESERT_CINEMA -> "lut_desert"
            CinematicStyle.MOODY_CINEMATIC -> "lut_trv_moody"
            CinematicStyle.FILM_LOOK -> "lut_film_print"
            CinematicStyle.VINTAGE_FILM -> "lut_vintage"
            CinematicStyle.URBAN_NIGHT -> "lut_ngt_street"
            CinematicStyle.INDOOR_SOFT_LIGHT -> "lut_ind_warm"
            CinematicStyle.DOCUMENTARY_LOOK -> "lut_mountain"
            CinematicStyle.BW_CLASSIC -> "lut_com_bw"
            CinematicStyle.CLEAN_NATURAL -> "lut_nat_land"
            CinematicStyle.AUTO -> "lut_anamorphic"
            CinematicStyle.CUSTOM_LUT -> return null
        }
        return "asset://luts/$id.cube"
    }

    /**
     * Load a REAL 3D LUT from either bundled asset://luts/<id>.cube, file://, or absolute path!
     */
    fun parseLutFromRef(context: Context, pathOrUri: String): CubeLutParser.ParsedLut? {
        return runCatching {
            when {
                pathOrUri.startsWith("asset://") -> {
                    val assetRel = pathOrUri.removePrefix("asset://")
                    val temp = File(context.cacheDir, "tmp_${assetRel.substringAfterLast('/')}")
                    context.assets.open(assetRel).use { inp -> FileOutputStream(temp).use { out -> inp.copyTo(out) } }
                    parseAnyLutFromFile(temp).also { temp.delete() }
                }
                pathOrUri.startsWith("file://") -> parseAnyLutFromFile(File(Uri.parse(pathOrUri).path ?: ""))
                pathOrUri.startsWith("/") -> parseAnyLutFromFile(File(pathOrUri))
                else -> CubeLutParser.parseCubeFromUri(context, Uri.parse(pathOrUri))
            }
        }.getOrNull()
    }

    /**
     * Real pixel-by-pixel Before/After LUT preview applied directly on the thumbnail Bitmap!
     */
    fun applyLutToBitmapPreview(src: Bitmap, lut: CubeLutParser.ParsedLut, strength: Float): Bitmap {
        val w = src.width.coerceAtMost(280)
        val h = ((src.height * w) / src.width.coerceAtLeast(1)).coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val n = lut.size
        val atlas = lut.atlasBitmap
        val s = strength.coerceIn(0f, 1f)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val px = small.getPixel(x, y)
                val r = Color.red(px); val g = Color.green(px); val b = Color.blue(px)
                val ri = ((r / 255f) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                val gi = ((g / 255f) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                val bi = ((b / 255f) * (n - 1)).roundToInt().coerceIn(0, n - 1)
                val lp = atlas.getPixel(bi * n + ri, gi)
                val nr = (r + (Color.red(lp) - r) * s).roundToInt().coerceIn(0, 255)
                val ng = (g + (Color.green(lp) - g) * s).roundToInt().coerceIn(0, 255)
                val nb = (b + (Color.blue(lp) - b) * s).roundToInt().coerceIn(0, 255)
                out.setPixel(x, y, Color.rgb(nr, ng, nb))
            }
        }
        if (small !== src) small.recycle()
        return out
    }

    /**
     * Section 13: Smart Per-Scene LUT / Color Style Picker
     */
    fun pickSmartStyleForScene(analysis: ClipAnalysis): String {
        return when {
            analysis.sceneTags.any { it.contains("بحر") } -> "ocean_blue"
            analysis.sceneTags.any { it.contains("طبيعة") } -> "tropical_nature"
            analysis.warmBias > 18f && analysis.avgBrightness in 90..200 -> "golden_hour"
            analysis.faceCount >= 2 && analysis.warmBias > 8f -> "wedding_luxury"
            analysis.avgBrightness < 72 && analysis.motionScore >= 38 -> "urban_night"
            analysis.avgBrightness < 72 -> "moody_cinematic"
            analysis.warmBias > 14f && analysis.faceCount == 0 -> "indoor_soft_light"
            analysis.faceCount > 0 -> "cinematic_warm"
            else -> "clean_natural"
        }
    }

    /**
     * Section 9: Parse BOTH .cube AND .3dl LUT files into a 16x16x16 GPU-ready atlas Bitmap!
     */
    fun parseAnyLutFromFile(file: File): CubeLutParser.ParsedLut {
        val ext = file.extension.lowercase()
        return if (ext == "3dl") parse3dlFile(file) else parseCubeFile(file)
    }

    fun validateAndCopyLutUri(context: Context, uri: Uri, destDir: File): Pair<File, String> {
        destDir.mkdirs()
        val ext = run {
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && i >= 0) c.getString(i) else null
            }.orEmpty()
            when {
                name.endsWith(".3dl", ignoreCase = true) -> "3dl"
                else -> "cube"
            }
        }
        val tmp = File(destDir, "lut_${System.currentTimeMillis()}.$ext")
        context.contentResolver.openInputStream(uri)?.use { inp ->
            FileOutputStream(tmp).use { out -> inp.copyTo(out) }
        } ?: throw IllegalStateException("تعذّرت قراءة ملف الفلتر.")

        if (tmp.length() < 64L || tmp.length() > 8L * 1024L * 1024L) {
            tmp.delete()
            throw IllegalArgumentException("حجم ملف LUT غير صالح.")
        }
        val parsed = try {
            parseAnyLutFromFile(tmp).also { it.atlasBitmap.recycle() }
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
        return tmp to parsed.title
    }

    private fun parseCubeFile(file: File): CubeLutParser.ParsedLut {
        var title = file.nameWithoutExtension
        var lutSize = 0
        val triplets = ArrayList<FloatArray>()
        BufferedReader(InputStreamReader(file.inputStream())).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                when {
                    line.startsWith("TITLE", ignoreCase = true) -> title = line.substringAfter(" ").trim().trim('"').ifBlank { title }
                    line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> lutSize = line.substringAfter(" ").trim().toIntOrNull() ?: 0
                    line.startsWith("DOMAIN_", ignoreCase = true) || line.startsWith("LUT_1D_", ignoreCase = true) -> Unit
                    else -> {
                        val p = line.split(Regex("\\s+"))
                        if (p.size >= 3) {
                            val r = p[0].toFloatOrNull(); val g = p[1].toFloatOrNull(); val b = p[2].toFloatOrNull()
                            if (r != null && g != null && b != null) triplets.add(floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f)))
                        }
                    }
                }
            }
        }
        if (lutSize < 2 || lutSize > 65 || triplets.size < lutSize * lutSize * lutSize) {
            throw IllegalArgumentException("ملف .cube غير صالح أو ناقص.")
        }
        return buildAtlas(title, lutSize, triplets, bMajor = true)
    }

    private fun parse3dlFile(file: File): CubeLutParser.ParsedLut {
        val title = file.nameWithoutExtension
        val triplets = ArrayList<FloatArray>()
        var maxVal = 4095f
        BufferedReader(InputStreamReader(file.inputStream())).useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("#")) continue
                val p = line.split(Regex("\\s+"))
                if (p.size == 3) {
                    val r = p[0].toFloatOrNull(); val g = p[1].toFloatOrNull(); val b = p[2].toFloatOrNull()
                    if (r != null && g != null && b != null) {
                        maxVal = maxOf(maxVal, r, g, b)
                        triplets.add(floatArrayOf(r, g, b))
                    }
                }
            }
        }
        val n = when (triplets.size) {
            17 * 17 * 17 -> 17
            33 * 33 * 33 -> 33
            16 * 16 * 16 -> 16
            else -> kotlin.math.cbrt(triplets.size.toDouble()).roundToInt()
        }
        if (n < 2 || triplets.size < n * n * n) {
            throw IllegalArgumentException("ملف .3dl غير صالح.")
        }
        val norm = if (maxVal <= 1.01f) 1f else maxVal
        val scaled = triplets.map { floatArrayOf((it[0] / norm).coerceIn(0f, 1f), (it[1] / norm).coerceIn(0f, 1f), (it[2] / norm).coerceIn(0f, 1f)) }
        return buildAtlas(title, n, scaled, bMajor = false)
    }

    private fun buildAtlas(title: String, lutSize: Int, triplets: List<FloatArray>, bMajor: Boolean): CubeLutParser.ParsedLut {
        val targetN = 16
        val bmp = Bitmap.createBitmap(targetN * targetN, targetN, Bitmap.Config.ARGB_8888)
        for (b in 0 until targetN) {
            val sb = ((b.toFloat() / (targetN - 1)) * (lutSize - 1)).roundToInt().coerceIn(0, lutSize - 1)
            for (g in 0 until targetN) {
                val sg = ((g.toFloat() / (targetN - 1)) * (lutSize - 1)).roundToInt().coerceIn(0, lutSize - 1)
                for (r in 0 until targetN) {
                    val sr = ((r.toFloat() / (targetN - 1)) * (lutSize - 1)).roundToInt().coerceIn(0, lutSize - 1)
                    val idx = if (bMajor) sb * lutSize * lutSize + sg * lutSize + sr else sr * lutSize * lutSize + sg * lutSize + sb
                    val rgb = triplets[idx.coerceIn(0, triplets.lastIndex)]
                    bmp.setPixel(b * targetN + r, g, Color.rgb((rgb[0] * 255f).roundToInt(), (rgb[1] * 255f).roundToInt(), (rgb[2] * 255f).roundToInt()))
                }
            }
        }
        return CubeLutParser.ParsedLut(title = title, size = targetN, atlasBitmap = bmp)
    }

    /**
     * Section 14: Parse Arabic description into tunable CustomLutSpec
     */
    fun specFromArabicPrompt(name: String, promptAr: String): CustomLutSpec {
        val p = promptAr.lowercase()
        var warmth = 0.04f; var contrast = 1.12f; var sat = 1.06f; var lift = 0.025f
        var sky = 0.0f; var green = 0.0f; var skin = true
        if (listOf("دافئ", "ذهبي", "غروب").any { p.contains(it) }) warmth += 0.14f
        if (listOf("بارد", "أزرق", "ليل").any { p.contains(it) }) warmth -= 0.14f
        if (listOf("خضر", "طبيع", "غاب").any { p.contains(it) }) green += 0.09f
        if (listOf("سماء", "بحر", "غير مبالغ").any { p.contains(it) }) sky += 0.06f
        if (listOf("ناعم", "ظلال ناعمة", "فخم").any { p.contains(it) }) { lift += 0.03f; contrast = 1.09f }
        if (listOf("تباين", "حاد", "درامي").any { p.contains(it) }) contrast = 1.24f
        if (listOf("هادئ", "باهت", "عتيق").any { p.contains(it) }) sat = 0.88f
        if (listOf("أبيض وأسود", "مونو").any { p.contains(it) }) sat = 0f
        if (listOf("بشرة", "واقعية").any { p.contains(it) }) skin = true
        return CustomLutSpec(
            name = name.ifBlank { "My Custom Look" },
            promptAr = promptAr,
            warmth = warmth.coerceIn(-0.3f, 0.3f),
            contrast = contrast.coerceIn(0.85f, 1.38f),
            saturation = sat.coerceIn(0f, 1.4f),
            shadowLift = lift.coerceIn(0f, 0.10f),
            skyBlueShift = sky,
            greenNatural = green,
            skinProtect = skin
        )
    }

    /**
     * Generates a REAL, valid Adobe/DaVinci 3D LUT (.cube, LUT_3D_SIZE 17) file from CustomLutSpec!
     */
    fun exportCustomCubeLutFile(spec: CustomLutSpec, outFile: File): File {
        val n = 17
        val sb = StringBuilder(n * n * n * 24)
        sb.appendLine("# Generated by CINEMA AI Global LUT Library")
        sb.appendLine("TITLE \"${spec.name.replace("\"", "")}\"")
        sb.appendLine("LUT_3D_SIZE $n")
        sb.appendLine("DOMAIN_MIN 0.0 0.0 0.0")
        sb.appendLine("DOMAIN_MAX 1.0 1.0 1.0")

        for (bi in 0 until n) {
            for (gi in 0 until n) {
                for (ri in 0 until n) {
                    var r = ri.toFloat() / (n - 1)
                    var g = gi.toFloat() / (n - 1)
                    var b = bi.toFloat() / (n - 1)
                    val origR = r; val origG = g; val origB = b

                    // Contrast + soft lifted shadows
                    r = ((r - 0.5f) * spec.contrast + 0.5f).coerceIn(0f, 1f)
                    g = ((g - 0.5f) * spec.contrast + 0.5f).coerceIn(0f, 1f)
                    b = ((b - 0.5f) * spec.contrast + 0.5f).coerceIn(0f, 1f)
                    r = r * (1f - spec.shadowLift) + spec.shadowLift * 0.85f
                    g = g * (1f - spec.shadowLift) + spec.shadowLift * 0.85f
                    b = b * (1f - spec.shadowLift) + spec.shadowLift * 0.85f

                    // Warmth split
                    r += spec.warmth * 0.42f * (0.4f + 0.6f * r)
                    b -= spec.warmth * 0.42f * (0.4f + 0.6f * (1f - b))

                    // Selective gentle green & sky shifts
                    if (origG > origR && origG > origB) g += spec.greenNatural * 0.35f
                    if (origB > origR + 0.08f && origB > origG) b += spec.skyBlueShift * 0.35f

                    // Saturation
                    val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
                    r = luma + (r - luma) * spec.saturation
                    g = luma + (g - luma) * spec.saturation
                    b = luma + (b - luma) * spec.saturation

                    // Skin tone protection
                    if (spec.skinProtect && origR - origB > 0.12f && origR > origG) {
                        r = r * 0.68f + origR * 0.32f
                        g = g * 0.68f + origG * 0.32f
                        b = b * 0.68f + origB * 0.32f
                    }

                    sb.append(String.format(java.util.Locale.US, "%.5f %.5f %.5f\n", r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f)))
                }
            }
        }
        outFile.parentFile?.mkdirs()
        outFile.writeText(sb.toString())
        return outFile
    }
}
