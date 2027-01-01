package com.cinemaai.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import com.cinemaai.app.model.CinematicStyle
import com.cinemaai.app.model.TransitionKind

/**
 * CINEMA AI v3.0 Hardware-Accelerated OpenGL ES 2.0 Shader Effect.
 * Executes per frame on the phone GPU:
 * - Face-safe Ken Burns zoom, pan & focus-point camera motion
 * - 15 distinct Hollywood/Wedding/Nature/Indoor/Documentary color grade looks + custom 3D .cube LUT atlas!
 * - Per-clip exposure recovery, white-balance correction & skin-tone protection
 * - Subtle edge sharpening & light denoise smoothing
 * - Real GPU transitions: HARD_CUT, FADE_BLACK, CROSS_DISSOLVE, FLASH, WHIP_PAN (directional smear),
 *   MOTION_BLUR, SMOOTH_ZOOM, LIGHT_LEAK (golden diagonal flare), MASK_WIPE (iris/curtain), SEAMLESS_PUSH
 * - Optional Arabic RTL title / outro / photographer watermark texture overlay
 * - Optional radial cinema vignette, organic film grain, and 2.35:1 anamorphic bars
 */
@OptIn(UnstableApi::class)
class CinematicShaderEffect(
    private val style: CinematicStyle,
    private val durationUs: Long,
    private val exposureOffset: Float = 0f,
    private val whiteBalanceTemp: Float = 0f,
    private val zoomStart: Float = 1f,
    private val zoomEnd: Float = 1f,
    private val focusX: Float = 0.5f,
    private val focusY: Float = 0.45f,
    private val panX: Float = 0f,
    private val panY: Float = 0f,
    private val fadeInUs: Long = 0L,
    private val fadeOutUs: Long = 0L,
    private val flashInUs: Long = 0L,
    private val transitionKind: TransitionKind = TransitionKind.HARD_CUT,
    private val transitionDurationUs: Long = 0L,
    private val lutStrength: Float = 0.85f,
    private val protectSkinTones: Boolean = false,
    private val sharpenStrength: Float = 0.16f,
    private val denoiseStrength: Float = 0f,
    private val stabilization: List<TranslationStabilizer.Correction> = emptyList(),
    private val enableFilmLook: Boolean = true,
    private val enableCinemaBars: Boolean = false,
    private val customLutAtlas: Bitmap? = null,
    private val overlayBitmap: Bitmap? = null,
    private val overlayDurationUs: Long = 3_000_000L,
    private val overlayPersistentWatermark: Boolean = false,
    // v4.0 Hollywood shot-matching & controllable optical FX
    private val saturationTrim: Float = 0f,
    private val contrastTrim: Float = 0f,
    private val halationAmount: Float = 0f,
    private val bloomAmount: Float = 0f,
    private val lensFlareAmount: Float = 0f,
    private val dofSoftness: Float = 0f,
    private val selectiveColorBoost: Float = 0f,
    // v9.0 two-sided seamless outgoing transitions (whip/zoom/light-leak/dissolve tail)
    private val outgoingTransitionKind: TransitionKind = TransitionKind.HARD_CUT,
    private val outgoingTransitionDurationUs: Long = 0L,
    // v11.0 DaVinci/OCIO-inspired filmic highlight roll-off & shadow toe protection
    private val highlightRollOff: Float = 0.38f
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return CinematicShaderProgramV3(
            style = style,
            durationUs = durationUs.coerceAtLeast(300_000L),
            exposureOffset = exposureOffset,
            whiteBalanceTemp = whiteBalanceTemp,
            zoomStart = zoomStart,
            zoomEnd = zoomEnd,
            focusX = focusX,
            focusY = focusY,
            panX = panX,
            panY = panY,
            fadeInUs = fadeInUs,
            fadeOutUs = fadeOutUs,
            flashInUs = flashInUs,
            transitionKind = transitionKind,
            transitionDurationUs = transitionDurationUs,
            lutStrength = lutStrength.coerceIn(0f, 1f),
            protectSkinTones = protectSkinTones,
            sharpenStrength = sharpenStrength.coerceIn(0f, 0.5f),
            denoiseStrength = denoiseStrength.coerceIn(0f,0.65f),
            stabilization = stabilization,
            enableFilmLook = enableFilmLook,
            enableCinemaBars = enableCinemaBars,
            customLutAtlas = customLutAtlas,
            overlayBitmap = overlayBitmap,
            overlayDurationUs = overlayDurationUs,
            overlayPersistentWatermark = overlayPersistentWatermark,
            saturationTrim = saturationTrim.coerceIn(-0.28f, 0.28f),
            contrastTrim = contrastTrim.coerceIn(-0.22f, 0.22f),
            halationAmount = halationAmount.coerceIn(0f, 0.55f),
            bloomAmount = bloomAmount.coerceIn(0f, 0.55f),
            lensFlareAmount = lensFlareAmount.coerceIn(0f, 0.50f),
            dofSoftness = dofSoftness.coerceIn(0f, 0.55f),
            selectiveColorBoost = selectiveColorBoost.coerceIn(0f, 0.55f),
            outgoingTransitionKind = outgoingTransitionKind,
            outgoingTransitionDurationUs = outgoingTransitionDurationUs,
            highlightRollOff = highlightRollOff.coerceIn(0f, 0.85f),
            useHdr = useHdr
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@OptIn(UnstableApi::class)
private class CinematicShaderProgramV3(
    style: CinematicStyle,
    private val durationUs: Long,
    private val exposureOffset: Float,
    private val whiteBalanceTemp: Float,
    private val zoomStart: Float,
    private val zoomEnd: Float,
    private val focusX: Float,
    private val focusY: Float,
    private val panX: Float,
    private val panY: Float,
    private val fadeInUs: Long,
    private val fadeOutUs: Long,
    private val flashInUs: Long,
    private val transitionKind: TransitionKind,
    private val transitionDurationUs: Long,
    private val lutStrength: Float,
    private val protectSkinTones: Boolean,
    private val sharpenStrength: Float,
    private val denoiseStrength: Float,
    private val stabilization: List<TranslationStabilizer.Correction>,
    private val enableFilmLook: Boolean,
    private val enableCinemaBars: Boolean,
    private val customLutAtlas: Bitmap?,
    private val overlayBitmap: Bitmap?,
    private val overlayDurationUs: Long,
    private val overlayPersistentWatermark: Boolean,
    private val saturationTrim: Float,
    private val contrastTrim: Float,
    private val halationAmount: Float,
    private val bloomAmount: Float,
    private val lensFlareAmount: Float,
    private val dofSoftness: Float,
    private val selectiveColorBoost: Float,
    private val outgoingTransitionKind: TransitionKind,
    private val outgoingTransitionDurationUs: Long,
    private val highlightRollOff: Float,
    useHdr: Boolean
) : BaseGlShaderProgram(useHdr, 1) {

    private var glProgram: GlProgram? = null
    private var lutTexId: Int = -1
    private var overlayTexId: Int = -1
    private var texelW: Float = 1f / 1080f
    private var texelH: Float = 1f / 1920f
    private var firstPtsUs: Long = Long.MIN_VALUE

    private val shadowTint: FloatArray
    private val highlightTint: FloatArray
    private val contrast: Float
    private val saturation: Float
    private val blackLift: Float
    private val isMonochrome: Float

    init {
        when (style) {
            CinematicStyle.TEAL_ORANGE -> {
                shadowTint = floatArrayOf(-0.14f, 0.04f, 0.16f)
                highlightTint = floatArrayOf(0.20f, 0.06f, -0.14f)
                contrast = 1.24f; saturation = 1.20f; blackLift = 0.02f; isMonochrome = 0f
            }
            CinematicStyle.CINEMATIC_WARM -> {
                shadowTint = floatArrayOf(0.03f, 0.01f, -0.06f)
                highlightTint = floatArrayOf(0.16f, 0.09f, -0.11f)
                contrast = 1.18f; saturation = 1.13f; blackLift = 0.04f; isMonochrome = 0f
            }
            CinematicStyle.WEDDING_LUXURY -> {
                shadowTint = floatArrayOf(0.04f, 0.02f, -0.02f)
                highlightTint = floatArrayOf(0.12f, 0.08f, -0.04f)
                contrast = 1.10f; saturation = 1.04f; blackLift = 0.055f; isMonochrome = 0f
            }
            CinematicStyle.GOLDEN_HOUR -> {
                shadowTint = floatArrayOf(0.08f, 0.01f, -0.10f)
                highlightTint = floatArrayOf(0.22f, 0.12f, -0.16f)
                contrast = 1.15f; saturation = 1.22f; blackLift = 0.035f; isMonochrome = 0f
            }
            CinematicStyle.TROPICAL_NATURE -> {
                shadowTint = floatArrayOf(-0.05f, 0.06f, 0.02f)
                highlightTint = floatArrayOf(0.06f, 0.10f, -0.05f)
                contrast = 1.16f; saturation = 1.24f; blackLift = 0.02f; isMonochrome = 0f
            }
            CinematicStyle.OCEAN_BLUE -> {
                shadowTint = floatArrayOf(-0.12f, 0.03f, 0.16f)
                highlightTint = floatArrayOf(-0.02f, 0.06f, 0.10f)
                contrast = 1.18f; saturation = 1.18f; blackLift = 0.02f; isMonochrome = 0f
            }
            CinematicStyle.DESERT_CINEMA -> {
                shadowTint = floatArrayOf(0.06f, 0.00f, -0.08f)
                highlightTint = floatArrayOf(0.19f, 0.10f, -0.14f)
                contrast = 1.22f; saturation = 1.10f; blackLift = 0.03f; isMonochrome = 0f
            }
            CinematicStyle.MOODY_CINEMATIC -> {
                shadowTint = floatArrayOf(-0.08f, -0.02f, 0.10f)
                highlightTint = floatArrayOf(-0.04f, 0.00f, 0.08f)
                contrast = 1.32f; saturation = 0.56f; blackLift = 0.015f; isMonochrome = 0f
            }
            CinematicStyle.FILM_LOOK -> {
                shadowTint = floatArrayOf(0.02f, 0.02f, -0.01f)
                highlightTint = floatArrayOf(0.09f, 0.07f, -0.03f)
                contrast = 1.16f; saturation = 0.94f; blackLift = 0.055f; isMonochrome = 0f
            }
            CinematicStyle.VINTAGE_FILM -> {
                shadowTint = floatArrayOf(0.06f, 0.02f, -0.05f)
                highlightTint = floatArrayOf(0.14f, 0.09f, -0.10f)
                contrast = 1.06f; saturation = 0.80f; blackLift = 0.085f; isMonochrome = 0f
            }
            CinematicStyle.URBAN_NIGHT -> {
                shadowTint = floatArrayOf(-0.06f, -0.04f, 0.16f)
                highlightTint = floatArrayOf(0.12f, -0.04f, 0.10f)
                contrast = 1.30f; saturation = 1.18f; blackLift = 0.01f; isMonochrome = 0f
            }
            CinematicStyle.INDOOR_SOFT_LIGHT -> {
                shadowTint = floatArrayOf(-0.02f, 0.02f, 0.06f)
                highlightTint = floatArrayOf(0.04f, 0.03f, -0.02f)
                contrast = 1.09f; saturation = 0.96f; blackLift = 0.045f; isMonochrome = 0f
            }
            CinematicStyle.DOCUMENTARY_LOOK -> {
                shadowTint = floatArrayOf(-0.03f, 0.00f, 0.04f)
                highlightTint = floatArrayOf(0.03f, 0.02f, -0.01f)
                contrast = 1.20f; saturation = 0.90f; blackLift = 0.02f; isMonochrome = 0f
            }
            CinematicStyle.BW_CLASSIC -> {
                shadowTint = floatArrayOf(0f, 0f, 0f)
                highlightTint = floatArrayOf(0f, 0f, 0f)
                contrast = 1.40f; saturation = 0f; blackLift = 0.02f; isMonochrome = 1f
            }
            CinematicStyle.CLEAN_NATURAL, CinematicStyle.AUTO, CinematicStyle.CUSTOM_LUT -> {
                shadowTint = floatArrayOf(-0.02f, 0.01f, 0.03f)
                highlightTint = floatArrayOf(0.04f, 0.02f, -0.02f)
                contrast = 1.10f; saturation = 1.06f; blackLift = 0.01f; isMonochrome = 0f
            }
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        texelW = 1f / inputWidth.coerceAtLeast(1)
        texelH = 1f / inputHeight.coerceAtLeast(1)
        if (glProgram == null) {
            try {
                glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                    )
                }
                if (customLutAtlas != null && !customLutAtlas.isRecycled) {
                    lutTexId = uploadBitmapTexture(customLutAtlas, GLES20.GL_LINEAR)
                }
                if (overlayBitmap != null && !overlayBitmap.isRecycled) {
                    overlayTexId = uploadBitmapTexture(overlayBitmap, GLES20.GL_LINEAR)
                }
            } catch (e: Exception) {
                throw VideoFrameProcessingException(e)
            }
        }
        return Size(inputWidth, inputHeight)
    }

    private fun uploadBitmapTexture(bmp: Bitmap, filter: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        return ids[0]
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        if (firstPtsUs == Long.MIN_VALUE) firstPtsUs = presentationTimeUs
        val localPtsUs = (presentationTimeUs - firstPtsUs).coerceAtLeast(0L)
        val progress = (localPtsUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
        val eased = progress * progress * (3f - 2f * progress)

        var currentZoom = zoomStart + (zoomEnd - zoomStart) * eased
        var shiftX = panX * (eased - 0.5f)
        var shiftY = panY * (eased - 0.5f)

        // Transition progress at start of shot (1.0 -> 0.0 during transitionDurationUs)
        var transT = 0f
        if (transitionDurationUs > 0L && localPtsUs < transitionDurationUs) {
            val raw = 1f - (localPtsUs.toFloat() / transitionDurationUs.toFloat()).coerceIn(0f, 1f)
            transT = raw * raw
        }

        // V9.0: Two-sided seamless OUTGOING transition tail (0.0 -> 1.0 during final outgoingTransitionDurationUs)
        var outTransT = 0f
        if (outgoingTransitionDurationUs > 0L && durationUs > outgoingTransitionDurationUs) {
            val remUs = (durationUs - localPtsUs).coerceAtLeast(0L)
            if (remUs < outgoingTransitionDurationUs) {
                val raw = 1f - (remUs.toFloat() / outgoingTransitionDurationUs.toFloat()).coerceIn(0f, 1f)
                outTransT = raw * raw
            }
        }

        // Real transition motion effects (incoming + outgoing seam!)
        var whipBlurAmt = 0f
        var lightLeakAmt = 0f
        var maskOpen = 1f
        when (transitionKind) {
            TransitionKind.WHIP_PAN -> {
                shiftX += transT * 0.24f
                whipBlurAmt += transT * 0.036f
            }
            TransitionKind.MOTION_BLUR -> {
                whipBlurAmt += transT * 0.028f
            }
            TransitionKind.SMOOTH_ZOOM, TransitionKind.ZOOM_IN -> {
                currentZoom += transT * 0.22f
                whipBlurAmt += transT * 0.014f
            }
            TransitionKind.ZOOM_OUT -> {
                currentZoom = (currentZoom - transT * 0.08f).coerceAtLeast(1.0f)
            }
            TransitionKind.SEAMLESS_PUSH -> {
                shiftY += transT * 0.16f
            }
            TransitionKind.LIGHT_LEAK -> {
                lightLeakAmt += transT * 0.92f
            }
            TransitionKind.MASK_WIPE -> {
                maskOpen = (1f - transT).coerceIn(0.05f, 1f)
            }
            else -> Unit
        }
        when (outgoingTransitionKind) {
            TransitionKind.WHIP_PAN -> {
                shiftX -= outTransT * 0.24f
                whipBlurAmt += outTransT * 0.036f
            }
            TransitionKind.MOTION_BLUR -> {
                whipBlurAmt += outTransT * 0.026f
            }
            TransitionKind.SMOOTH_ZOOM, TransitionKind.ZOOM_IN -> {
                currentZoom += outTransT * 0.20f
                whipBlurAmt += outTransT * 0.012f
            }
            TransitionKind.SEAMLESS_PUSH -> {
                shiftY -= outTransT * 0.14f
            }
            TransitionKind.LIGHT_LEAK -> {
                lightLeakAmt += outTransT * 0.78f
            }
            else -> Unit
        }

        var fadeMul = 1.0f
        if (fadeInUs > 0L && localPtsUs < fadeInUs) {
            val t = (localPtsUs.toFloat() / fadeInUs.toFloat()).coerceIn(0f, 1f)
            fadeMul *= t * t * (3f - 2f * t)
        }
        if (fadeOutUs > 0L && durationUs > fadeOutUs) {
            val remUs = (durationUs - localPtsUs).coerceAtLeast(0L)
            if (remUs < fadeOutUs) {
                val t = (remUs.toFloat() / fadeOutUs.toFloat()).coerceIn(0f, 1f)
                fadeMul *= t * t * (3f - 2f * t)
            }
        }

        var flashAmt = 0.0f
        if (flashInUs > 0L && localPtsUs < flashInUs) {
            val t = 1f - (localPtsUs.toFloat() / flashInUs.toFloat()).coerceIn(0f, 1f)
            flashAmt = t * t * 0.78f
        }

        // Overlay alpha fade-in / fade-out
        var overlayAlpha = 0f
        if (overlayTexId > 0) {
            overlayAlpha = if (overlayPersistentWatermark) {
                1.0f
            } else if (localPtsUs < overlayDurationUs) {
                val inFade = (localPtsUs / 450_000f).coerceIn(0f, 1f)
                val outFade = ((overlayDurationUs - localPtsUs) / 550_000f).coerceIn(0f, 1f)
                minOf(inFade, outFade)
            } else 0f
        }

        val timeSec = (localPtsUs / 1_000_000.0).toFloat()

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatUniform("uHasLut", if (lutTexId > 0) 1.0f else 0.0f)
            program.setSamplerTexIdUniform("uLutSampler", if (lutTexId > 0) lutTexId else inputTexId, 1)
            program.setFloatUniform("uHasOverlay", if (overlayTexId > 0 && overlayAlpha > 0.01f) 1.0f else 0.0f)
            program.setSamplerTexIdUniform("uOverlaySampler", if (overlayTexId > 0) overlayTexId else inputTexId, 2)
            program.setFloatUniform("uOverlayAlpha", overlayAlpha)

            program.setFloatUniform("uZoom", currentZoom.coerceIn(1.0f, 1.50f))
            program.setFloatsUniform("uFocus", floatArrayOf(focusX.coerceIn(0.2f, 0.8f), (1f - focusY).coerceIn(0.2f, 0.8f)))
            program.setFloatsUniform("uPan", floatArrayOf(shiftX, shiftY))
            val next=stabilization.indexOfFirst{it.position>=progress}
            val right=if(next<0)stabilization.lastOrNull()else stabilization[next]
            val left=if(next<=0)right else stabilization[next-1]
            val fraction=if(left==null||right==null||right.position<=left.position)0f else ((progress-left.position)/(right.position-left.position)).coerceIn(0f,1f)
            val sx=if(left!=null&&right!=null)left.x+(right.x-left.x)*fraction else 0f
            val sy=if(left!=null&&right!=null)left.y+(right.y-left.y)*fraction else 0f
            program.setFloatsUniform("uStabilize",floatArrayOf(sx,-sy))
            program.setFloatUniform("uStabilizeZoom",if(stabilization.isEmpty())1f else 1.075f)
            program.setFloatsUniform("uTexel", floatArrayOf(texelW, texelH))
            program.setFloatUniform("uExposure", exposureOffset.coerceIn(-0.24f, 0.24f))
            program.setFloatUniform("uWbTemp", whiteBalanceTemp.coerceIn(-0.22f, 0.22f))
            program.setFloatUniform("uContrast", contrast)
            program.setFloatUniform("uSaturation", saturation)
            // V9.0 FIX: Bind ALL 7 previously dead uniforms!
            program.setFloatUniform("uContrastTrim", contrastTrim)
            program.setFloatUniform("uSaturationTrim", saturationTrim)
            program.setFloatUniform("uHalation", halationAmount)
            program.setFloatUniform("uBloom", bloomAmount)
            program.setFloatUniform("uLensFlare", lensFlareAmount)
            program.setFloatUniform("uDof", dofSoftness)
            program.setFloatUniform("uSelectiveColor", selectiveColorBoost)
            program.setFloatUniform("uHighlightRollOff", highlightRollOff)
            program.setFloatUniform("uBlackLift", blackLift)
            program.setFloatUniform("uMono", isMonochrome)
            program.setFloatsUniform("uShadowTint", shadowTint)
            program.setFloatsUniform("uHighlightTint", highlightTint)
            program.setFloatUniform("uLutStrength", lutStrength)
            program.setFloatUniform("uProtectSkin", if (protectSkinTones) 1.0f else 0.0f)
            program.setFloatUniform("uSharpen", sharpenStrength)
            program.setFloatUniform("uDenoise", denoiseStrength)
            program.setFloatUniform("uVignette", if (enableFilmLook) 1.0f else 0.0f)
            program.setFloatUniform("uGrain", if (enableFilmLook) 0.028f else 0.0f)
            program.setFloatUniform("uFade", fadeMul.coerceIn(0f, 1f))
            program.setFloatUniform("uFlash", flashAmt.coerceIn(0f, 1f))
            program.setFloatUniform("uWhipBlur", whipBlurAmt.coerceIn(0f, 0.055f))
            program.setFloatUniform("uLightLeak", lightLeakAmt.coerceIn(0f, 1.2f))
            program.setFloatUniform("uMaskOpen", maskOpen)
            program.setFloatUniform("uTime", timeSec)
            program.setFloatUniform("uBars", if (enableCinemaBars) 0.115f else 0.0f)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun flush() {
        super.flush()
        firstPtsUs = Long.MIN_VALUE
    }

    override fun release() {
        super.release()
        try {
            if (lutTexId > 0) GLES20.glDeleteTextures(1, intArrayOf(lutTexId), 0)
            if (overlayTexId > 0) GLES20.glDeleteTextures(1, intArrayOf(overlayTexId), 0)
            glProgram?.delete()
        } catch (_: Exception) {
            // ignore
        }
        lutTexId = -1
        overlayTexId = -1
        glProgram = null
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 aFramePosition;
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = aFramePosition;
                vTexSamplingCoord = vec2(
                    aFramePosition.x * 0.5 + 0.5,
                    aFramePosition.y * 0.5 + 0.5
                );
            }
        """

        private const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform sampler2D uLutSampler;
            uniform sampler2D uOverlaySampler;
            uniform float uHasLut;
            uniform float uHasOverlay;
            uniform float uOverlayAlpha;
            uniform float uZoom;
            uniform vec2 uFocus;
            uniform vec2 uPan;
            uniform vec2 uStabilize;
            uniform float uStabilizeZoom;
            uniform vec2 uTexel;
            uniform float uExposure;
            uniform float uWbTemp;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uContrastTrim;
            uniform float uSaturationTrim;
            uniform float uBlackLift;
            uniform float uMono;
            uniform vec3 uShadowTint;
            uniform vec3 uHighlightTint;
            uniform float uLutStrength;
            uniform float uProtectSkin;
            uniform float uSharpen;
            uniform float uDenoise;
            uniform float uVignette;
            uniform float uGrain;
            uniform float uHalation;
            uniform float uBloom;
            uniform float uLensFlare;
            uniform float uDof;
            uniform float uSelectiveColor;
            uniform float uHighlightRollOff;
            uniform float uFade;
            uniform float uFlash;
            uniform float uWhipBlur;
            uniform float uLightLeak;
            uniform float uMaskOpen;
            uniform float uTime;
            uniform float uBars;
            varying vec2 vTexSamplingCoord;

            float rand(vec2 co) {
                return fract(sin(dot(co, vec2(12.9898, 78.233))) * 43758.5453);
            }

            // V11.0 DaVinci / OCIO-inspired filmic highlight shoulder & shadow toe curve
            vec3 applyFilmicRollOff(vec3 c, float amt) {
                if (amt <= 0.01) return c;
                vec3 shoulder = c / (vec3(1.0) + max(vec3(0.0), c - 0.60) * (amt * 1.15));
                // Gentle shadow toe lift prevents crushed blacks under dark cinematic LUTs
                vec3 toe = shoulder + (1.0 - smoothstep(0.0, 0.28, shoulder)) * (amt * 0.055);
                return clamp(mix(c, toe, amt), 0.0, 1.0);
            }

            vec3 sampleLut3D(vec3 c) {
                float N = 16.0;
                vec3 sc = clamp(c, 0.0, 1.0);
                float blueIdx = sc.b * (N - 1.0);
                float b0 = floor(blueIdx);
                float b1 = min(b0 + 1.0, N - 1.0);
                float f = blueIdx - b0;
                float u0 = (b0 * N + sc.r * (N - 1.0) + 0.5) / (N * N);
                float u1 = (b1 * N + sc.r * (N - 1.0) + 0.5) / (N * N);
                float v = (sc.g * (N - 1.0) + 0.5) / N;
                vec3 c0 = texture2D(uLutSampler, vec2(u0, v)).rgb;
                vec3 c1 = texture2D(uLutSampler, vec2(u1, v)).rgb;
                return mix(c0, c1, f);
            }

            void main() {
                // Face-safe smooth Ken Burns zoom & virtual pan
                vec2 uv = (vTexSamplingCoord - uFocus) / uZoom + uFocus + uPan;
                uv = (uv - vec2(0.5)) / uStabilizeZoom + vec2(0.5) + uStabilize;
                uv = clamp(uv, vec2(0.002), vec2(0.998));

                // Sample frame with optional Whip Pan directional blur
                vec3 col;
                if (uWhipBlur > 0.001) {
                    vec3 s0 = texture2D(uTexSampler, uv).rgb;
                    vec3 s1 = texture2D(uTexSampler, clamp(uv + vec2(uWhipBlur, 0.0), 0.001, 0.999)).rgb;
                    vec3 s2 = texture2D(uTexSampler, clamp(uv - vec2(uWhipBlur, 0.0), 0.001, 0.999)).rgb;
                    vec3 s3 = texture2D(uTexSampler, clamp(uv + vec2(uWhipBlur * 0.5, 0.0), 0.001, 0.999)).rgb;
                    vec3 s4 = texture2D(uTexSampler, clamp(uv - vec2(uWhipBlur * 0.5, 0.0), 0.001, 0.999)).rgb;
                    col = (s0 + s1 + s2 + s3 + s4) * 0.2;
                } else {
                    col = texture2D(uTexSampler, uv).rgb;
                }

                if (uDenoise > 0.01 && uWhipBlur <= 0.001) {
                    vec3 a=texture2D(uTexSampler,clamp(uv+vec2(uTexel.x,0.0),0.001,0.999)).rgb;
                    vec3 b=texture2D(uTexSampler,clamp(uv-vec2(uTexel.x,0.0),0.001,0.999)).rgb;
                    vec3 c=texture2D(uTexSampler,clamp(uv+vec2(0.0,uTexel.y),0.001,0.999)).rgb;
                    vec3 d=texture2D(uTexSampler,clamp(uv-vec2(0.0,uTexel.y),0.001,0.999)).rgb;
                    float wa=1.0-smoothstep(0.025,0.12,length(col-a)); float wb=1.0-smoothstep(0.025,0.12,length(col-b));
                    float wc=1.0-smoothstep(0.025,0.12,length(col-c)); float wd=1.0-smoothstep(0.025,0.12,length(col-d));
                    col=mix(col,(col*2.0+a*wa+b*wb+c*wc+d*wd)/(2.0+wa+wb+wc+wd),uDenoise);
                }
                // Subtle natural sharpening
                if (uSharpen > 0.02 && uWhipBlur <= 0.001) {
                    vec3 nb = (
                        texture2D(uTexSampler, clamp(uv + vec2(uTexel.x, 0.0), 0.001, 0.999)).rgb +
                        texture2D(uTexSampler, clamp(uv - vec2(uTexel.x, 0.0), 0.001, 0.999)).rgb +
                        texture2D(uTexSampler, clamp(uv + vec2(0.0, uTexel.y), 0.001, 0.999)).rgb +
                        texture2D(uTexSampler, clamp(uv - vec2(0.0, uTexel.y), 0.001, 0.999)).rgb
                    ) * 0.25;
                    vec3 edge=col-nb;
                    col=clamp(col+edge*uSharpen*smoothstep(0.018,0.10,length(edge)),0.0,1.0);
                }

                vec3 origCol = col;

                // Pre-LUT Shot-Matching: Exposure, White Balance, Contrast & Saturation trim to project median!
                col = clamp(col + vec3(uExposure), 0.0, 1.0);
                col.r = clamp(col.r + uWbTemp * 0.70, 0.0, 1.0);
                col.b = clamp(col.b - uWbTemp * 0.70, 0.0, 1.0);
                col = clamp((col - 0.5) * (1.0 + uContrastTrim) + 0.5, 0.0, 1.0);
                if (uMono < 0.5 && abs(uSaturationTrim) > 0.005) {
                    float preLuma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    col = clamp(mix(vec3(preLuma), col, 1.0 + uSaturationTrim), 0.0, 1.0);
                }
                vec3 matchedOrig = col;

                // Grade: Real 3D .cube LUT (with cgeLookupFilter MIT 0.015 deadband bypass) OR calibrated split-tone fallback
                if (uHasLut > 0.5 && uLutStrength >= 0.015) {
                    vec3 lutCol = sampleLut3D(col);
                    // Preserve subtle film contrast/split character from the style
                    float lutLuma = dot(lutCol, vec3(0.2126, 0.7152, 0.0722));
                    float sMask = clamp(1.0 - smoothstep(0.0, 0.55, lutLuma), 0.0, 1.0);
                    float hMask = clamp(smoothstep(0.45, 1.0, lutLuma), 0.0, 1.0);
                    lutCol = clamp(lutCol + uShadowTint * sMask * 0.28 + uHighlightTint * hMask * 0.28, 0.0, 1.0);
                    col = mix(matchedOrig, lutCol, uLutStrength);
                } else {
                    col = (col - 0.5) * uContrast + 0.5;
                    col = max(col, vec3(0.0)) * (1.0 - uBlackLift) + vec3(uBlackLift * 0.85);
                    float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    if (uMono > 0.5) {
                        col = vec3(luma);
                    } else {
                        col = mix(vec3(luma), col, uSaturation);
                    }
                    float shadowMask = clamp(1.0 - smoothstep(0.0, 0.58, luma), 0.0, 1.0);
                    float highMask = clamp(smoothstep(0.42, 1.0, luma), 0.0, 1.0);
                    col += uShadowTint * shadowMask * 0.90;
                    col += uHighlightTint * highMask * 0.90;
                    col = mix(matchedOrig, col, uLutStrength);
                }

                // V11.0 Filmic Highlight Roll-Off & Shadow Toe (prevents clipped skies & crushed blacks)
                col = applyFilmicRollOff(col, uHighlightRollOff);

                // V9.0 FIX: Skin-tone protection now ALWAYS runs (both WITH and WITHOUT 3D .cube LUT!)
                if (uProtectSkin > 0.5 && uMono < 0.5) {
                    float skinMask = smoothstep(0.08, 0.22, origCol.r - origCol.b)
                        * smoothstep(0.02, 0.14, origCol.r - origCol.g)
                        * (1.0 - smoothstep(0.42, 0.68, origCol.b));
                    col = mix(col, mix(matchedOrig, col, 0.58), clamp(skinMask, 0.0, 0.72));
                }

                // Optional subtle Depth-of-Field edge softness (keeps focus subject sharp!)
                if (uDof > 0.02) {
                    float fd = smoothstep(0.28, 0.78, length(vTexSamplingCoord - uFocus));
                    vec2 blurOff = uTexel * (2.6 * uDof * fd);
                    vec3 dofCol = (
                        texture2D(uTexSampler, clamp(uv + vec2(blurOff.x, 0.0), 0.001, 0.999)).rgb +
                        texture2D(uTexSampler, clamp(uv - vec2(blurOff.x, 0.0), 0.001, 0.999)).rgb +
                        texture2D(uTexSampler, clamp(uv + vec2(0.0, blurOff.y), 0.001, 0.999)).rgb +
                        texture2D(uTexSampler, clamp(uv - vec2(0.0, blurOff.y), 0.001, 0.999)).rgb
                    ) * 0.25;
                    col = mix(col, dofCol, fd * uDof * 0.65);
                }

                // Optional subtle Halation (warm film red-amber glow on bright edges) & Bloom
                if (uHalation > 0.02 || uBloom > 0.02) {
                    float bl = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    float mask = smoothstep(0.65, 0.98, bl);
                    if (mask > 0.01) {
                        vec3 near = (
                            texture2D(uTexSampler, clamp(uv + vec2(uTexel.x * 5.0, 0.0), 0.001, 0.999)).rgb +
                            texture2D(uTexSampler, clamp(uv - vec2(uTexel.x * 5.0, 0.0), 0.001, 0.999)).rgb
                        ) * 0.5;
                        col += vec3(1.0, 0.42, 0.16) * max(0.0, dot(near, vec3(0.3, 0.5, 0.2)) - 0.62) * uHalation * 0.48;
                        col += near * mask * uBloom * 0.30;
                    }
                }

                // Optional subtle horizontal anamorphic lens flare streak on peak highlights
                if (uLensFlare > 0.02) {
                    float fy = abs(vTexSamplingCoord.y - 0.36);
                    float streak = exp(-fy * 18.0) * smoothstep(0.55, 1.0, dot(origCol, vec3(0.33)));
                    col += vec3(0.55, 0.76, 1.0) * streak * uLensFlare * 0.34;
                }

                // Optional subtle selective color accent (boosts rich non-skin tones lightly)
                if (uSelectiveColor > 0.02 && uMono < 0.5) {
                    float l2 = dot(col, vec3(0.2126, 0.7152, 0.0722));
                    float cDiff = max(max(col.r, col.g), col.b) - min(min(col.r, col.g), col.b);
                    if (cDiff > 0.18) {
                        col = mix(vec3(l2), col, 1.0 + uSelectiveColor * 0.26);
                    }
                }

                // Smooth radial cinema vignette
                if (uVignette > 0.5) {
                    vec2 dist = (vTexSamplingCoord - vec2(0.5)) * vec2(1.08, 1.0);
                    float vig = 1.0 - smoothstep(0.30, 0.88, length(dist));
                    col *= mix(0.56, 1.0, vig);
                }

                // Organic animated film grain
                if (uGrain > 0.001) {
                    float g = (rand(vTexSamplingCoord * 420.0 + vec2(uTime * 17.3, uTime * 9.7)) - 0.5) * uGrain;
                    col += vec3(g);
                }

                // Golden Light Leak transition sweep
                if (uLightLeak > 0.01) {
                    float diag = clamp(1.0 - abs((vTexSamplingCoord.x + vTexSamplingCoord.y) * 0.6 - (1.0 - min(uLightLeak, 1.0))), 0.0, 1.0);
                    col += vec3(1.0, 0.62, 0.22) * diag * min(uLightLeak, 1.1) * 0.88;
                }

                // Cinema Flash & Dip-to-Black transitions
                vec3 warmFlash = vec3(1.0, 0.96, 0.88);
                col = mix(col, warmFlash, uFlash);
                col *= uFade;

                // Cinema Mask Wipe transition
                if (uMaskOpen < 0.99) {
                    float d = abs(vTexSamplingCoord.y - 0.5) * 2.0;
                    if (d > uMaskOpen) col = vec3(0.0);
                }

                // Optional theatrical 2.35:1 anamorphic letterbox bars
                if (uBars > 0.01) {
                    if (vTexSamplingCoord.y < uBars || vTexSamplingCoord.y > (1.0 - uBars)) {
                        col = vec3(0.0);
                    }
                }

                // Arabic RTL Title / Watermark overlay (flip Y because Android Bitmap origin is top-left)
                if (uHasOverlay > 0.5) {
                    vec2 ovUv = vec2(vTexSamplingCoord.x, 1.0 - vTexSamplingCoord.y);
                    vec4 ov = texture2D(uOverlaySampler, ovUv);
                    float a = ov.a * uOverlayAlpha;
                    col = mix(col, ov.rgb, a);
                }

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
            }
        """
    }
}
