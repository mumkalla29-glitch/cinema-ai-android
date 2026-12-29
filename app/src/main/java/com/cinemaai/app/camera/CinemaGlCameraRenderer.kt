package com.cinemaai.app.camera

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.*
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.cinemaai.app.model.CameraImageControls
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Real-time OpenGL ES 2.0 Camera Pipeline (EGL14 single-thread renderer):
 * - Samples live Android Camera2 SurfaceTexture (GL_TEXTURE_EXTERNAL_OES)
 * - Applies REAL 3D .cube LUT (exact same 16x16x16 atlas math as CinematicShaderEffect!)
 * - Applies ALL 8 Image Controls (Exposure, Contrast, Saturation, Sharpness, Highlights, Shadows, Temp, Tint)
 * - Renders GPU Monitoring Tools on PREVIEW ONLY: Zebra Exposure, False Color, Focus Peaking, Before/After Split
 * - Simultaneously renders CLEAN graded frames (NO overlays!) to MediaCodec Surface during "Record with LUT"
 * - Samples a tiny 64x36 glReadPixels buffer ~3x/sec for REAL Histogram, Waveform, Focus & Shake telemetry!
 */
class CinemaGlCameraRenderer(
    private val onCameraSurfaceReady: (SurfaceTexture) -> Unit,
    private val onLiveFrameTelemetry: (FrameTelemetry) -> Unit
) {
    data class FrameTelemetry(
        val avgLuma: Float,
        val avgWarmBias: Float,
        val highlightClipPct: Int,
        val shadowCrushPct: Int,
        val shakeLevel: Float,
        val focusScore: Float,
        val histogramBins: List<Float>,
        val waveformMin: List<Float>,
        val waveformMax: List<Float>,
        val waveformAvg: List<Float>
    )

    data class RenderState(
        val lutEnabled: Boolean = true,
        val lutStrength: Float = 0.8f,
        val compareBeforeAfter: Boolean = false,
        val zebraEnabled: Boolean = false,
        val falseColorEnabled: Boolean = false,
        val focusPeakingEnabled: Boolean = false,
        val imageControls: CameraImageControls = CameraImageControls(),
        val mirrorFront: Boolean = false,
        val previewCropScaleX: Float = 1f,
        val previewCropScaleY: Float = 1f
    )

    @Volatile var state: RenderState = RenderState()
    @Volatile private var pendingLutBitmap: Bitmap? = null
    @Volatile private var lutDirty = false

    private var glThread: HandlerThread? = null
    private var glHandler: Handler? = null

    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglConfig: EGLConfig? = null
    private var previewEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var recordEglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var recordWidth = 1280
    private var recordHeight = 720
    private var previewWidth = 1080
    private var previewHeight = 1920

    private var cameraTextureId = 0
    private var cameraSurfaceTexture: SurfaceTexture? = null
    private var lutTextureId = 0
    private var hasLut = false

    private var program = 0
    private var vertexBuffer: FloatBuffer? = null
    private var texBuffer: FloatBuffer? = null
    private val stMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }
    private val mvpMatrix = FloatArray(16).apply { Matrix.setIdentityM(this, 0) }

    // Throttled pixel telemetry buffers
    private var lastTelemetryMs = 0L
    private var prevLumaSmall: ByteArray? = null
    private val sampleW = 64
    private val sampleH = 36
    private val readBuf = ByteBuffer.allocateDirect(sampleW * sampleH * 4).order(ByteOrder.nativeOrder())

    private var initialized = false

    fun setLutAtlas(bitmap: Bitmap?) {
        pendingLutBitmap = bitmap
        lutDirty = true
    }

    fun start(previewSurfaceTexture: SurfaceTexture, width: Int, height: Int) {
        stop()
        previewWidth = width.coerceAtLeast(2)
        previewHeight = height.coerceAtLeast(2)
        val ht = HandlerThread("CinemaGlThread").apply { start() }
        glThread = ht
        val h = Handler(ht.looper)
        glHandler = h
        h.post {
            try {
                initEgl(previewSurfaceTexture)
                initGlResources()
                initialized = true
                cameraSurfaceTexture?.setOnFrameAvailableListener({ st ->
                    glHandler?.post { onFrame(st) }
                }, glHandler)
                cameraSurfaceTexture?.let { onCameraSurfaceReady(it) }
            } catch (e: Exception) {
                Log.e(TAG, "GL renderer init failed", e)
            }
        }
    }

    fun updatePreviewSize(width: Int, height: Int) {
        previewWidth = width.coerceAtLeast(2)
        previewHeight = height.coerceAtLeast(2)
    }

    fun attachRecordingSurface(surface: Surface?, width: Int, height: Int) {
        glHandler?.post {
            detachRecordingSurfaceInternal()
            if (surface != null && eglDisplay != EGL14.EGL_NO_DISPLAY && eglConfig != null) {
                try {
                    val attrs = intArrayOf(EGL14.EGL_NONE)
                    recordEglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, surface, attrs, 0)
                    recordWidth = width.coerceAtLeast(2)
                    recordHeight = height.coerceAtLeast(2)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to create recording EGLSurface", e)
                    recordEglSurface = EGL14.EGL_NO_SURFACE
                }
            }
        }
    }

    fun detachRecordingSurface() {
        glHandler?.post { detachRecordingSurfaceInternal() }
    }

    private fun detachRecordingSurfaceInternal() {
        if (recordEglSurface != EGL14.EGL_NO_SURFACE && eglDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)
                }
                EGL14.eglDestroySurface(eglDisplay, recordEglSurface)
            } catch (_: Exception) {}
        }
        recordEglSurface = EGL14.EGL_NO_SURFACE
    }

    fun stop() {
        val h = glHandler
        val t = glThread
        glHandler = null
        glThread = null
        if (h != null && t != null) {
            val latch = java.util.concurrent.CountDownLatch(1)
            h.post {
                try {
                    releaseInternal()
                } finally {
                    latch.countDown()
                }
            }
            try { latch.await(1500, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (_: Exception) {}
            t.quitSafely()
        }
    }

    private fun initEgl(previewSurfaceTexture: SurfaceTexture) {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        EGL14.eglInitialize(eglDisplay, version, 0, version, 1)

        val configAttribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            0x3142, 1, // EGL_RECORDABLE_ANDROID
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        EGL14.eglChooseConfig(eglDisplay, configAttribs, 0, configs, 0, 1, numConfigs, 0)
        eglConfig = configs[0] ?: throw RuntimeException("No EGLConfig found")

        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)

        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        previewEglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, previewSurfaceTexture, surfAttribs, 0)
        EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)
    }

    private fun initGlResources() {
        val verts = floatArrayOf(
            -1f, -1f,
             1f, -1f,
            -1f,  1f,
             1f,  1f
        )
        val texs = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f
        )
        vertexBuffer = ByteBuffer.allocateDirect(verts.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(verts); position(0)
        }
        texBuffer = ByteBuffer.allocateDirect(texs.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(texs); position(0)
        }

        val texIds = IntArray(2)
        GLES20.glGenTextures(2, texIds, 0)
        cameraTextureId = texIds[0]
        lutTextureId = texIds[1]

        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        cameraSurfaceTexture = SurfaceTexture(cameraTextureId)
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    }

    private fun uploadLutIfDirty() {
        if (!lutDirty) return
        lutDirty = false
        val bmp = pendingLutBitmap
        if (bmp != null && !bmp.isRecycled) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            hasLut = true
        } else {
            hasLut = false
        }
    }

    private fun onFrame(st: SurfaceTexture) {
        if (!initialized || previewEglSurface == EGL14.EGL_NO_SURFACE) return
        try {
            EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
            uploadLutIfDirty()

            val cur = state
            // 1. Draw PREVIEW (with live monitoring overlays & optional Before/After split!)
            GLES20.glViewport(0, 0, previewWidth, previewHeight)
            drawPass(cur, isPreviewPass = true, viewW = previewWidth, viewH = previewHeight)

            // Throttled real pixel telemetry (~3 times/sec)
            val now = System.currentTimeMillis()
            if (now - lastTelemetryMs >= 320L) {
                lastTelemetryMs = now
                computeRealTelemetry()
            }

            EGL14.eglSwapBuffers(eglDisplay, previewEglSurface)

            // 2. If recording WITH LUT, draw CLEAN graded frame (ZERO overlays!) to MediaCodec surface
            if (recordEglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglMakeCurrent(eglDisplay, recordEglSurface, recordEglSurface, eglContext)
                GLES20.glViewport(0, 0, recordWidth, recordHeight)
                drawPass(cur, isPreviewPass = false, viewW = recordWidth, viewH = recordHeight)
                EGLExt.eglPresentationTimeANDROID(eglDisplay, recordEglSurface, st.timestamp)
                EGL14.eglSwapBuffers(eglDisplay, recordEglSurface)
                EGL14.eglMakeCurrent(eglDisplay, previewEglSurface, previewEglSurface, eglContext)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Frame render error", e)
        }
    }

    private fun drawPass(cur: RenderState, isPreviewPass: Boolean, viewW: Int, viewH: Int) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(program)

        Matrix.setIdentityM(mvpMatrix, 0)
        if (isPreviewPass) {
            val sx = cur.previewCropScaleX * (if (cur.mirrorFront) -1f else 1f)
            val sy = cur.previewCropScaleY
            Matrix.scaleM(mvpMatrix, 0, sx, sy, 1f)
        } else if (cur.mirrorFront) {
            Matrix.scaleM(mvpMatrix, 0, -1f, 1f, 1f)
        }

        val aPos = GLES20.glGetAttribLocation(program, "aPosition")
        val aTex = GLES20.glGetAttribLocation(program, "aTexCoord")
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glEnableVertexAttribArray(aTex)
        GLES20.glVertexAttribPointer(aTex, 2, GLES20.GL_FLOAT, false, 0, texBuffer)

        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMvpMatrix"), 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uTexMatrix"), 1, false, stMatrix, 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uTexSampler"), 0)

        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lutTextureId)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uLutSampler"), 1)

        val ic = cur.imageControls
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHasLut"), if (hasLut && cur.lutEnabled) 1f else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uLutStrength"), if (cur.lutEnabled) cur.lutStrength.coerceIn(0f, 1f) else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uExposure"), ic.exposure.coerceIn(-1f, 1f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uContrast"), ic.contrast.coerceIn(-0.5f, 0.5f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uSaturation"), ic.saturation.coerceIn(-0.8f, 0.8f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uSharpness"), ic.sharpness.coerceIn(0f, 1f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHighlights"), ic.highlights.coerceIn(-0.5f, 0.5f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uShadows"), ic.shadows.coerceIn(-0.5f, 0.5f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uTemp"), ic.temperature.coerceIn(-0.5f, 0.5f))
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uTint"), ic.tint.coerceIn(-0.5f, 0.5f))
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uTexel"), 1f / viewW.coerceAtLeast(1), 1f / viewH.coerceAtLeast(1))

        // Overlays strictly PREVIEW-ONLY so recorded MP4 is always spotless!
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uCompareSplit"), if (isPreviewPass && cur.compareBeforeAfter) 1f else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uZebra"), if (isPreviewPass && cur.zebraEnabled) 1f else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uFalseColor"), if (isPreviewPass && cur.falseColorEnabled) 1f else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uFocusPeaking"), if (isPreviewPass && cur.focusPeakingEnabled) 1f else 0f)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aTex)
    }

    private fun computeRealTelemetry() {
        val sx = ((previewWidth - sampleW) / 2).coerceAtLeast(0)
        val sy = ((previewHeight - sampleH) / 2).coerceAtLeast(0)
        readBuf.clear()
        // Fast tiny readback (64x36 = ~9 KB) from rendered preview surface center
        val readW = minOf(sampleW, previewWidth)
        val readH = minOf(sampleH, previewHeight)
        if (readW < 8 || readH < 8) return
        GLES20.glReadPixels(sx, sy, readW, readH, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, readBuf)
        readBuf.position(0)

        val totalPx = readW * readH
        val hist = IntArray(32)
        val cols = 40
        val wMin = FloatArray(cols) { 1f }
        val wMax = FloatArray(cols) { 0f }
        val wSum = FloatArray(cols)
        val wCnt = IntArray(cols)

        var sumLuma = 0f
        var sumWarm = 0f
        var clipHi = 0
        var crushLo = 0
        val curLuma = ByteArray(totalPx)
        var idx = 0
        for (y in 0 until readH) {
            for (x in 0 until readW) {
                val r = readBuf.get().toInt() and 0xFF
                val g = readBuf.get().toInt() and 0xFF
                val b = readBuf.get().toInt() and 0xFF
                readBuf.get() // alpha
                val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                curLuma[idx++] = lum.toInt().coerceIn(0, 255).toByte()
                sumLuma += lum
                sumWarm += (r - b)
                if (lum >= 242f) clipHi++
                if (lum <= 14f) crushLo++
                val bin = ((lum / 255f) * 31f).toInt().coerceIn(0, 31)
                hist[bin]++
                val c = ((x.toFloat() / readW) * cols).toInt().coerceIn(0, cols - 1)
                val l01 = (lum / 255f).coerceIn(0f, 1f)
                if (l01 < wMin[c]) wMin[c] = l01
                if (l01 > wMax[c]) wMax[c] = l01
                wSum[c] += l01
                wCnt[c]++
            }
        }

        // Sharpness (edge gradient mean) for live Focus Score
        var gradSum = 0f
        var gradCnt = 0
        for (y in 1 until readH - 1) {
            for (x in 1 until readW - 1) {
                val c = curLuma[y * readW + x].toInt() and 0xFF
                val dx = abs(c - (curLuma[y * readW + (x + 1)].toInt() and 0xFF))
                val dy = abs(c - (curLuma[(y + 1) * readW + x].toInt() and 0xFF))
                gradSum += (dx + dy)
                gradCnt++
            }
        }
        val focusScore = ((gradSum / maxOf(1, gradCnt)) / 42f).coerceIn(0f, 1f)

        // Frame-to-frame diff for live Shake Alert
        var shake = 0f
        val prev = prevLumaSmall
        if (prev != null && prev.size == curLuma.size) {
            var diff = 0f
            for (i in curLuma.indices) {
                diff += abs((curLuma[i].toInt() and 0xFF) - (prev[i].toInt() and 0xFF))
            }
            shake = ((diff / totalPx) / 38f).coerceIn(0f, 1f)
        }
        prevLumaSmall = curLuma

        val maxBin = hist.maxOrNull()?.coerceAtLeast(1) ?: 1
        onLiveFrameTelemetry(
            FrameTelemetry(
                avgLuma = sumLuma / maxOf(1, totalPx),
                avgWarmBias = sumWarm / maxOf(1, totalPx),
                highlightClipPct = ((clipHi * 100f) / maxOf(1, totalPx)).toInt(),
                shadowCrushPct = ((crushLo * 100f) / maxOf(1, totalPx)).toInt(),
                shakeLevel = shake,
                focusScore = focusScore,
                histogramBins = hist.map { (it.toFloat() / maxBin).coerceIn(0f, 1f) },
                waveformMin = List(cols) { if (wCnt[it] > 0) wMin[it] else 0.5f },
                waveformMax = List(cols) { if (wCnt[it] > 0) wMax[it] else 0.5f },
                waveformAvg = List(cols) { if (wCnt[it] > 0) wSum[it] / wCnt[it] else 0.5f }
            )
        )
    }

    private fun releaseInternal() {
        detachRecordingSurfaceInternal()
        try { cameraSurfaceTexture?.setOnFrameAvailableListener(null) } catch (_: Exception) {}
        try { cameraSurfaceTexture?.release() } catch (_: Exception) {}
        cameraSurfaceTexture = null
        if (program != 0) { GLES20.glDeleteProgram(program); program = 0 }
        if (cameraTextureId != 0 || lutTextureId != 0) {
            GLES20.glDeleteTextures(2, intArrayOf(cameraTextureId, lutTextureId), 0)
            cameraTextureId = 0; lutTextureId = 0
        }
        if (previewEglSurface != EGL14.EGL_NO_SURFACE) {
            EGL14.eglDestroySurface(eglDisplay, previewEglSurface)
            previewEglSurface = EGL14.EGL_NO_SURFACE
        }
        if (eglContext != EGL14.EGL_NO_CONTEXT) {
            EGL14.eglDestroyContext(eglDisplay, eglContext)
            eglContext = EGL14.EGL_NO_CONTEXT
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
        }
        initialized = false
    }

    private fun buildProgram(vs: String, fs: String): Int {
        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vs)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
        return GLES20.glCreateProgram().also { prog ->
            GLES20.glAttachShader(prog, vShader)
            GLES20.glAttachShader(prog, fShader)
            GLES20.glLinkProgram(prog)
            GLES20.glDeleteShader(vShader)
            GLES20.glDeleteShader(fShader)
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        return GLES20.glCreateShader(type).also { s ->
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
        }
    }

    companion object {
        private const val TAG = "CinemaGlCamRenderer"

        private const val VERTEX_SHADER = """
            uniform mat4 uMvpMatrix;
            uniform mat4 uTexMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            varying vec2 vTexCoord;
            varying vec2 vScreenCoord;
            void main() {
                gl_Position = uMvpMatrix * aPosition;
                vTexCoord = (uTexMatrix * aTexCoord).xy;
                vScreenCoord = aTexCoord.xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES uTexSampler;
            uniform sampler2D uLutSampler;
            uniform float uHasLut;
            uniform float uLutStrength;
            uniform float uExposure;
            uniform float uContrast;
            uniform float uSaturation;
            uniform float uSharpness;
            uniform float uHighlights;
            uniform float uShadows;
            uniform float uTemp;
            uniform float uTint;
            uniform vec2 uTexel;
            uniform float uCompareSplit;
            uniform float uZebra;
            uniform float uFalseColor;
            uniform float uFocusPeaking;
            varying vec2 vTexCoord;
            varying vec2 vScreenCoord;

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

            vec3 applyFalseColor(float l) {
                if (l < 0.06) return vec3(0.45, 0.0, 0.65);
                if (l < 0.16) return vec3(0.05, 0.25, 0.90);
                if (l < 0.42) return vec3(0.15, 0.55, 0.45);
                if (l < 0.58) return vec3(0.20, 0.85, 0.25);
                if (l < 0.72) return vec3(0.95, 0.68, 0.72);
                if (l < 0.88) return vec3(0.98, 0.88, 0.15);
                return vec3(0.98, 0.12, 0.12);
            }

            void main() {
                vec3 orig = texture2D(uTexSampler, vTexCoord).rgb;
                vec3 col = orig;

                // Subtle sharpening (edge aware)
                if (uSharpness > 0.02) {
                    vec3 nb = (
                        texture2D(uTexSampler, vTexCoord + vec2(uTexel.x, 0.0)).rgb +
                        texture2D(uTexSampler, vTexCoord - vec2(uTexel.x, 0.0)).rgb +
                        texture2D(uTexSampler, vTexCoord + vec2(0.0, uTexel.y)).rgb +
                        texture2D(uTexSampler, vTexCoord - vec2(0.0, uTexel.y)).rgb
                    ) * 0.25;
                    col = clamp(col + (col - nb) * (uSharpness * 0.85), 0.0, 1.0);
                }

                // 8 Image Controls
                col = clamp(col + vec3(uExposure * 0.35), 0.0, 1.0);
                col.r = clamp(col.r + uTemp * 0.22 + uTint * 0.10, 0.0, 1.0);
                col.g = clamp(col.g - uTint * 0.16, 0.0, 1.0);
                col.b = clamp(col.b - uTemp * 0.22 + uTint * 0.10, 0.0, 1.0);

                float luma0 = dot(col, vec3(0.2126, 0.7152, 0.0722));
                float shMask = 1.0 - smoothstep(0.0, 0.48, luma0);
                float hiMask = smoothstep(0.52, 1.0, luma0);
                col = clamp(col + vec3(uShadows * 0.28 * shMask + uHighlights * 0.28 * hiMask), 0.0, 1.0);

                col = clamp((col - 0.5) * (1.0 + uContrast) + 0.5, 0.0, 1.0);
                float luma1 = dot(col, vec3(0.2126, 0.7152, 0.0722));
                col = clamp(mix(vec3(luma1), col, 1.0 + uSaturation), 0.0, 1.0);

                // REAL 3D .cube LUT (exact same sampling math as export!)
                if (uHasLut > 0.5) {
                    vec3 lutCol = sampleLut3D(col);
                    col = mix(col, lutCol, uLutStrength);
                }

                // Before / After vertical split (left = Original, right = Graded!)
                if (uCompareSplit > 0.5) {
                    if (vScreenCoord.x < 0.5) {
                        col = orig;
                    } else if (abs(vScreenCoord.x - 0.5) < 0.003) {
                        col = vec3(0.95, 0.72, 0.22);
                    }
                }

                // Live Monitoring Overlays (preview pass ONLY!)
                float outLuma = dot(col, vec3(0.2126, 0.7152, 0.0722));
                if (uFalseColor > 0.5) {
                    col = applyFalseColor(outLuma);
                } else {
                    if (uZebra > 0.5 && outLuma >= 0.88) {
                        float stripe = mod(gl_FragCoord.x + gl_FragCoord.y, 12.0);
                        if (stripe < 5.0) {
                            col = mix(col, vec3(1.0, 0.92, 0.20), 0.72);
                        }
                    }
                    if (uFocusPeaking > 0.5) {
                        float lR = dot(texture2D(uTexSampler, vTexCoord + vec2(uTexel.x * 1.5, 0.0)).rgb, vec3(0.2126, 0.7152, 0.0722));
                        float lU = dot(texture2D(uTexSampler, vTexCoord + vec2(0.0, uTexel.y * 1.5)).rgb, vec3(0.2126, 0.7152, 0.0722));
                        float l0 = dot(orig, vec3(0.2126, 0.7152, 0.0722));
                        float edge = abs(l0 - lR) + abs(l0 - lU);
                        if (edge > 0.085) {
                            col = mix(col, vec3(0.12, 1.0, 0.45), 0.88);
                        }
                    }
                }

                gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
            }
        """
    }
}
