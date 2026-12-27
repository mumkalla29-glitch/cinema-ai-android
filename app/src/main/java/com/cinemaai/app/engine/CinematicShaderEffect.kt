package com.cinemaai.app.engine

import android.content.Context
import android.opengl.GLES20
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

/**
 * Hardware-accelerated OpenGL ES 2.0 cinematic shader executed per frame on the phone GPU:
 * - Smooth eased Ken Burns zoom (push-in / pull-out / punch-in)
 * - Unmistakable film split-toning (separate shadow tint + highlight tint + S-curve contrast)
 * - Exposure compensation & saturation grading
 * - Smooth radial cinema vignette
 * - Subtle animated organic film grain
 * - Optional 2.35:1 anamorphic letterbox bars
 * - Real cut transitions: Dip-to-Black fade-in/out & warm cinema flash-in
 */
@OptIn(UnstableApi::class)
class CinematicShaderEffect(
    private val style: CinematicStyle,
    private val durationUs: Long,
    private val exposureOffset: Float,
    private val zoomStart: Float,
    private val zoomEnd: Float,
    private val fadeInUs: Long,
    private val fadeOutUs: Long,
    private val flashInUs: Long,
    private val enableFilmLook: Boolean,
    private val enableCinemaBars: Boolean
) : GlEffect {

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return CinematicShaderProgram(
            style = style,
            durationUs = durationUs.coerceAtLeast(300_000L),
            exposureOffset = exposureOffset,
            zoomStart = zoomStart,
            zoomEnd = zoomEnd,
            fadeInUs = fadeInUs,
            fadeOutUs = fadeOutUs,
            flashInUs = flashInUs,
            enableFilmLook = enableFilmLook,
            enableCinemaBars = enableCinemaBars,
            useHdr = useHdr
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@OptIn(UnstableApi::class)
private class CinematicShaderProgram(
    private val style: CinematicStyle,
    private val durationUs: Long,
    private val exposureOffset: Float,
    private val zoomStart: Float,
    private val zoomEnd: Float,
    private val fadeInUs: Long,
    private val fadeOutUs: Long,
    private val flashInUs: Long,
    private val enableFilmLook: Boolean,
    private val enableCinemaBars: Boolean,
    useHdr: Boolean
) : BaseGlShaderProgram(useHdr, /* outputTextureCapacity = */ 1) {

    private var glProgram: GlProgram? = null
    private var outputWidth = 0
    private var outputHeight = 0
    private var firstPtsUs: Long = Long.MIN_VALUE

    // Distinct, unmistakable cinema look parameters
    private val shadowTint: FloatArray
    private val highlightTint: FloatArray
    private val contrast: Float
    private val saturation: Float
    private val blackLift: Float
    private val isMonochrome: Float

    init {
        when (style) {
            CinematicStyle.TEAL_ORANGE -> {
                // Classic Hollywood blockbuster split tone: teal shadows + amber/orange highlights
                shadowTint = floatArrayOf(-0.14f, 0.04f, 0.16f)
                highlightTint = floatArrayOf(0.20f, 0.06f, -0.14f)
                contrast = 1.24f
                saturation = 1.22f
                blackLift = 0.02f
                isMonochrome = 0f
            }
            CinematicStyle.WARM_FILM -> {
                // Rich Kodak 2383 warm analog look
                shadowTint = floatArrayOf(0.03f, 0.01f, -0.06f)
                highlightTint = floatArrayOf(0.16f, 0.09f, -0.12f)
                contrast = 1.16f
                saturation = 1.14f
                blackLift = 0.045f
                isMonochrome = 0f
            }
            CinematicStyle.MOODY_NOIR -> {
                // Deep theatrical moody cool drama
                shadowTint = floatArrayOf(-0.08f, -0.02f, 0.10f)
                highlightTint = floatArrayOf(-0.04f, 0.00f, 0.08f)
                contrast = 1.32f
                saturation = 0.52f
                blackLift = 0.015f
                isMonochrome = 0f
            }
            CinematicStyle.GOLDEN_HOUR -> {
                // Radiant sunset copper-gold glow
                shadowTint = floatArrayOf(0.08f, 0.01f, -0.10f)
                highlightTint = floatArrayOf(0.22f, 0.11f, -0.16f)
                contrast = 1.14f
                saturation = 1.25f
                blackLift = 0.035f
                isMonochrome = 0f
            }
            CinematicStyle.BW_CLASSIC -> {
                // High-contrast timeless cinema monochrome
                shadowTint = floatArrayOf(0f, 0f, 0f)
                highlightTint = floatArrayOf(0f, 0f, 0f)
                contrast = 1.42f
                saturation = 0f
                blackLift = 0.02f
                isMonochrome = 1f
            }
            CinematicStyle.NATURAL, CinematicStyle.AUTO -> {
                // Crisp modern pro-camera clean look
                shadowTint = floatArrayOf(-0.02f, 0.01f, 0.03f)
                highlightTint = floatArrayOf(0.04f, 0.02f, -0.02f)
                contrast = 1.12f
                saturation = 1.08f
                blackLift = 0.01f
                isMonochrome = 0f
            }
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        outputWidth = inputWidth
        outputHeight = inputHeight
        if (glProgram == null) {
            try {
                glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).apply {
                    setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
                    )
                }
            } catch (e: Exception) {
                throw VideoFrameProcessingException(e)
            }
        }
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val program = glProgram ?: return
        if (firstPtsUs == Long.MIN_VALUE) firstPtsUs = presentationTimeUs
        val localPtsUs = (presentationTimeUs - firstPtsUs).coerceAtLeast(0L)
        val progress = (localPtsUs.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)

        // Smoothstep easing for natural cinema camera motion
        val eased = progress * progress * (3f - 2f * progress)
        val currentZoom = zoomStart + (zoomEnd - zoomStart) * eased

        // Compute dip-to-black multiplier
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

        // Compute crisp warm flash-in transition at cut boundary
        var flashAmt = 0.0f
        if (flashInUs > 0L && localPtsUs < flashInUs) {
            val t = 1f - (localPtsUs.toFloat() / flashInUs.toFloat()).coerceIn(0f, 1f)
            flashAmt = t * t * 0.72f
        }

        val timeSec = (localPtsUs / 1_000_000.0).toFloat()

        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatUniform("uZoom", currentZoom.coerceIn(1.0f, 1.45f))
            program.setFloatUniform("uExposure", exposureOffset.coerceIn(-0.22f, 0.22f))
            program.setFloatUniform("uContrast", contrast)
            program.setFloatUniform("uSaturation", saturation)
            program.setFloatUniform("uBlackLift", blackLift)
            program.setFloatUniform("uMono", isMonochrome)
            program.setFloatsUniform("uShadowTint", shadowTint)
            program.setFloatsUniform("uHighlightTint", highlightTint)
            program.setFloatUniform("uVignette", if (enableFilmLook) 1.0f else 0.0f)
            program.setFloatUniform("uGrain", if (enableFilmLook) 0.032f else 0.0f)
            program.setFloatUniform("uFade", fadeMul.coerceIn(0f, 1f))
            program.setFloatUniform("uFlash", flashAmt.coerceIn(0f, 1f))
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
            glProgram?.delete()
        } catch (_: Exception) {
            // ignore
        }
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
            uniform float uZoom;
            uniform float uExposure;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uBlackLift;
            uniform float uMono;
            uniform vec3 uShadowTint;
            uniform vec3 uHighlightTint;
            uniform float uVignette;
            uniform float uGrain;
            uniform float uFade;
            uniform float uFlash;
            uniform float uTime;
            uniform float uBars;
            varying vec2 vTexSamplingCoord;

            float rand(vec2 co) {
                return fract(sin(dot(co, vec2(12.9898, 78.233))) * 43758.5453);
            }

            void main() {
                // Smooth Ken Burns zoom centered on frame
                vec2 uv = (vTexSamplingCoord - vec2(0.5)) / uZoom + vec2(0.5);
                uv = clamp(uv, vec2(0.001), vec2(0.999));

                vec4 src = texture2D(uTexSampler, uv);
                vec3 col = src.rgb;

                // 1) Exposure shift
                col = col + vec3(uExposure);

                // 2) Contrast curve + analog black lift
                col = (col - 0.5) * uContrast + 0.5;
                col = max(col, vec3(0.0)) * (1.0 - uBlackLift) + vec3(uBlackLift * 0.85);

                // 3) Luminance & saturation / monochrome
                float luma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                if (uMono > 0.5) {
                    col = vec3(luma);
                } else {
                    col = mix(vec3(luma), col, uSaturation);
                }

                // 4) Split-toning (distinct shadow & highlight cinema colors)
                float shadowMask = clamp(1.0 - smoothstep(0.0, 0.58, luma), 0.0, 1.0);
                float highMask = clamp(smoothstep(0.42, 1.0, luma), 0.0, 1.0);
                col += uShadowTint * shadowMask * 0.85;
                col += uHighlightTint * highMask * 0.85;

                // 5) Radial cinema vignette
                if (uVignette > 0.5) {
                    vec2 dist = (vTexSamplingCoord - vec2(0.5)) * vec2(1.08, 1.0);
                    float vig = 1.0 - smoothstep(0.32, 0.88, length(dist));
                    col *= mix(0.58, 1.0, vig);
                }

                // 6) Subtle organic animated film grain
                if (uGrain > 0.001) {
                    float g = (rand(vTexSamplingCoord * 420.0 + vec2(uTime * 17.3, uTime * 9.7)) - 0.5) * uGrain;
                    col += vec3(g);
                }

                // 7) Cinema flash-in transition & dip-to-black transition
                vec3 warmFlash = vec3(1.0, 0.96, 0.88);
                col = mix(col, warmFlash, uFlash);
                col *= uFade;

                // 8) Optional theatrical 2.35:1 anamorphic letterbox bars
                if (uBars > 0.01) {
                    if (vTexSamplingCoord.y < uBars || vTexSamplingCoord.y > (1.0 - uBars)) {
                        col = vec3(0.0);
                    }
                }

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), src.a);
            }
        """
    }
}
