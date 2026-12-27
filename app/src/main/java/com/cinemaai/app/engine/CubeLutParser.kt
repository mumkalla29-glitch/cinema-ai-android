package com.cinemaai.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.roundToInt

/**
 * Section 8: Real Adobe/DaVinci 3D .cube LUT parser!
 * Parses any user-imported .cube LUT file into a packed 2D atlas Bitmap (N*N x N)
 * that is sampled directly inside CinematicShaderEffect on the phone GPU.
 */
object CubeLutParser {

    data class ParsedLut(
        val title: String,
        val size: Int,
        val atlasBitmap: Bitmap
    )

    fun parseCubeFromUri(context: Context, uri: Uri): ParsedLut {
        var title = "Custom LUT"
        var lutSize = 0
        val triplets = ArrayList<FloatArray>()

        context.contentResolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream)).useLines { lines ->
                for (raw in lines) {
                    val line = raw.trim()
                    if (line.isEmpty() || line.startsWith("#")) continue
                    when {
                        line.startsWith("TITLE", ignoreCase = true) -> {
                            title = line.substringAfter(" ").trim().trim('"').ifBlank { "Custom LUT" }
                        }
                        line.startsWith("LUT_3D_SIZE", ignoreCase = true) -> {
                            lutSize = line.substringAfter(" ").trim().toIntOrNull() ?: 0
                        }
                        line.startsWith("DOMAIN_", ignoreCase = true) || line.startsWith("LUT_1D_", ignoreCase = true) -> {
                            // skip metadata headers
                        }
                        else -> {
                            val parts = line.split(Regex("\\s+"))
                            if (parts.size >= 3) {
                                val r = parts[0].toFloatOrNull()
                                val g = parts[1].toFloatOrNull()
                                val b = parts[2].toFloatOrNull()
                                if (r != null && g != null && b != null) {
                                    triplets.add(floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f)))
                                }
                            }
                        }
                    }
                }
            }
        } ?: throw IllegalStateException("تعذّرت قراءة ملف LUT.")

        if (lutSize < 2 || lutSize > 65 || triplets.size < lutSize * lutSize * lutSize) {
            throw IllegalArgumentException("ملف .cube غير صالح (يجب أن يكون 3D LUT بالحجم القياسي مثل 17 أو 33).")
        }

        // Convert to a fast 16x16x16 atlas (256x16 px) so GLES20 uploads and samples blazingly fast on all GPUs
        val targetN = 16
        val bmp = Bitmap.createBitmap(targetN * targetN, targetN, Bitmap.Config.ARGB_8888)
        for (b in 0 until targetN) {
            val sb = ((b.toFloat() / (targetN - 1)) * (lutSize - 1)).roundToInt().coerceIn(0, lutSize - 1)
            for (g in 0 until targetN) {
                val sg = ((g.toFloat() / (targetN - 1)) * (lutSize - 1)).roundToInt().coerceIn(0, lutSize - 1)
                for (r in 0 until targetN) {
                    val sr = ((r.toFloat() / (targetN - 1)) * (lutSize - 1)).roundToInt().coerceIn(0, lutSize - 1)
                    val idx = sb * lutSize * lutSize + sg * lutSize + sr
                    val rgb = triplets[idx]
                    val col = Color.rgb(
                        (rgb[0] * 255f).roundToInt().coerceIn(0, 255),
                        (rgb[1] * 255f).roundToInt().coerceIn(0, 255),
                        (rgb[2] * 255f).roundToInt().coerceIn(0, 255)
                    )
                    bmp.setPixel(b * targetN + r, g, col)
                }
            }
        }

        return ParsedLut(title = title, size = targetN, atlasBitmap = bmp)
    }
}
