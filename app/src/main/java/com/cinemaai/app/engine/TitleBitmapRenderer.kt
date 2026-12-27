package com.cinemaai.app.engine

import android.graphics.*
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.cinemaai.app.model.TitleOverlayConfig

/**
 * Section 17: Real Arabic RTL Title, Intro/Outro Card & Photographer Watermark Bitmap Renderer.
 * Uses Android StaticLayout for authentic Arabic ligatures & RTL direction.
 * Rendered directly into the exported MP4 frames by CinematicShaderEffect on the GPU!
 * Never invents names, places, or dates — draws only user-entered text.
 */
object TitleBitmapRenderer {

    fun renderOverlayBitmap(
        width: Int,
        height: Int,
        title: String,
        subtitle: String,
        watermark: String,
        showCenteredCard: Boolean
    ): Bitmap? {
        val hasCard = showCenteredCard && (title.isNotBlank() || subtitle.isNotBlank())
        val hasWm = watermark.isNotBlank()
        if (!hasCard && !hasWm) return null

        val safeW = width.coerceIn(360, 1920)
        val safeH = height.coerceIn(360, 1920)
        val bmp = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.TRANSPARENT)

        val scale = (minOf(safeW, safeH) / 1080f).coerceIn(0.45f, 1.5f)

        if (hasCard) {
            // Subtle bottom/center dark scrim behind title for razor-sharp cinema legibility
            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, safeH * 0.56f, 0f, safeH * 0.90f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(150, 0, 0, 0), Color.TRANSPARENT),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, safeH * 0.56f, safeW.toFloat(), safeH * 0.90f, scrimPaint)

            val padX = (safeW * 0.10f).toInt()
            val textWidth = (safeW - padX * 2).coerceAtLeast(180)
            var cursorY = safeH * 0.66f

            if (title.isNotBlank()) {
                val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 58f * scale
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setShadowLayer(12f * scale, 0f, 3f * scale, Color.argb(190, 0, 0, 0))
                }
                val layout = StaticLayout.Builder.obtain(title.trim(), 0, title.trim().length, titlePaint, textWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setLineSpacing(4f * scale, 1.08f)
                    .build()
                canvas.save()
                canvas.translate(padX.toFloat(), cursorY)
                layout.draw(canvas)
                canvas.restore()
                cursorY += layout.height + 14f * scale

                // Thin warm gold accent rule beneath title
                val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(232, 168, 56)
                    strokeWidth = 4f * scale
                    strokeCap = Paint.Cap.ROUND
                }
                val lineHalf = minOf(90f * scale, textWidth * 0.25f)
                canvas.drawLine(safeW / 2f - lineHalf, cursorY, safeW / 2f + lineHalf, cursorY, linePaint)
                cursorY += 18f * scale
            }

            if (subtitle.isNotBlank()) {
                val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(235, 245, 232, 200)
                    textSize = 30f * scale
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                    setShadowLayer(8f * scale, 0f, 2f * scale, Color.argb(190, 0, 0, 0))
                }
                val layout = StaticLayout.Builder.obtain(subtitle.trim(), 0, subtitle.trim().length, subPaint, textWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .build()
                canvas.save()
                canvas.translate(padX.toFloat(), cursorY)
                layout.draw(canvas)
                canvas.restore()
            }
        }

        if (hasWm) {
            val wmPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(175, 255, 255, 255)
                textSize = 24f * scale
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(6f * scale, 0f, 2f * scale, Color.argb(160, 0, 0, 0))
            }
            val textW = wmPaint.measureText(watermark.trim())
            val x = safeW - textW - 36f * scale
            val y = 58f * scale
            canvas.drawText(watermark.trim(), x.coerceAtLeast(24f * scale), y, wmPaint)
        }

        return bmp
    }

    fun buildForPreview(config: TitleOverlayConfig, width: Int, height: Int, isOutro: Boolean): Bitmap? {
        if (!config.enabled) return null
        return if (isOutro) {
            renderOverlayBitmap(width, height, config.outroText, "", config.watermarkText, showCenteredCard = config.outroText.isNotBlank())
        } else {
            renderOverlayBitmap(width, height, config.introTitle, config.introSubtitle, config.watermarkText, showCenteredCard = true)
        }
    }
}
