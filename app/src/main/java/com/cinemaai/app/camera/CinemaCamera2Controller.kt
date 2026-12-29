package com.cinemaai.app.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import android.media.CamcorderProfile
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import com.cinemaai.app.model.*
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/**
 * Hardware Android Camera2 Controller for CINEMA CAMERA PRO.
 * Queries REAL CameraCharacteristics so unsupported options (120fps, 4K, manual focus, telephoto, ISO)
 * are NEVER presented as fake working toggles.
 * Uses a generation token (sessionGen) + strict isValid surface checks so stale callbacks
 * after tab switches, lens flips, or app pause/resume can NEVER cause "Surface was abandoned".
 */
class CinemaCamera2Controller(
    private val context: Context,
    private val onLiveSensorReadout: (iso: Int, shutterNs: Long) -> Unit,
    private val onSurfaceAbandoned: () -> Unit = {},
    private val onError: (String) -> Unit
) {
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val cameraLock = Any()
    private val sessionGen = AtomicLong(0L)
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var previewSurface: Surface? = null
    private var previewSurfaceTexture: SurfaceTexture? = null
    private var activeLens: CameraLensInfo? = null
    private var activeControls: CameraManualControls = CameraManualControls()
    private var activeFps: Int = 30
    private var activeWidth: Int = 1920
    private var activeHeight: Int = 1080
    private var sensorArraySize: Rect? = null

    // Recording state
    private var mediaRecorder: MediaRecorder? = null
    private var glRecorder: GlVideoAudioRecorder? = null
    private var recordingPfd: ParcelFileDescriptor? = null
    private var recordingUri: Uri? = null
    private var recordingFile: File? = null
    private var recordingDisplayName: String = ""
    private var recordingStartMs: Long = 0L
    private var activeLutMode: CameraLutMode = CameraLutMode.ORIGINAL_PLUS_METADATA
    @Volatile var isRecording: Boolean = false
        private set

    fun isPreviewSessionActive(): Boolean = synchronized(cameraLock) {
        cameraDevice != null && captureSession != null && previewSurface?.isValid == true
    }

    fun startThread() {
        if (bgThread != null) return
        val ht = HandlerThread("CinemaCamera2").apply { start() }
        bgThread = ht
        bgHandler = Handler(ht.looper)
    }

    fun stopThread() {
        closeCamera()
        bgThread?.quitSafely()
        try { bgThread?.join(500L) } catch (_: Exception) {}
        bgThread = null
        bgHandler = null
    }

    fun discoverLenses(): List<CameraLensInfo> {
        val result = mutableListOf<CameraLensInfo>()
        val rawBack = mutableListOf<Pair<CameraLensInfo, Int>>()
        var frontAdded = false
        try {
            for (id in cameraManager.cameraIdList) {
                val ch = cameraManager.getCameraCharacteristics(id)
                val facing = ch.get(CameraCharacteristics.LENS_FACING) ?: continue
                val isFront = facing == CameraCharacteristics.LENS_FACING_FRONT
                if (isFront && frontAdded) continue

                val info = buildLensInfo(id, null, ch, isFront, if (isFront) CameraLensCategory.FRONT else CameraLensCategory.WIDE)
                if (isFront) {
                    result.add(info)
                    frontAdded = true
                } else {
                    rawBack.add(info to info.equivalent35Mm)
                }

                // Also discover physical sub-lenses inside logical multi-camera on Android 9+ if not already exposed
                if (!isFront && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                    if (caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)) {
                        for (physId in ch.physicalCameraIds) {
                            if (cameraManager.cameraIdList.contains(physId)) continue
                            runCatching {
                                val pch = cameraManager.getCameraCharacteristics(physId)
                                val pInfo = buildLensInfo(id, physId, pch, false, CameraLensCategory.WIDE)
                                rawBack.add(pInfo to pInfo.equivalent35Mm)
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to discover lenses", e)
        }

        // Classify back lenses accurately by 35mm equivalent focal length
        val distinctBack = rawBack
            .distinctBy { "${it.first.cameraId}_${it.first.physicalCameraId}_${it.second / 3}" }
            .sortedBy { it.second }

        val classified = mutableListOf<CameraLensInfo>()
        for ((idx, pair) in distinctBack.withIndex()) {
            val info = pair.first
            val eq = pair.second
            val cat = when {
                eq in 1..20 -> CameraLensCategory.ULTRA_WIDE
                eq >= 45 -> CameraLensCategory.TELEPHOTO
                distinctBack.size >= 3 && idx == 0 -> CameraLensCategory.ULTRA_WIDE
                distinctBack.size >= 3 && idx == distinctBack.lastIndex -> CameraLensCategory.TELEPHOTO
                else -> CameraLensCategory.WIDE
            }
            if (classified.none { it.category == cat }) {
                classified.add(info.copy(category = cat))
            }
        }
        return (classified + result).ifEmpty { result }
    }

    private fun buildLensInfo(
        cameraId: String,
        physicalCameraId: String?,
        ch: CameraCharacteristics,
        isFront: Boolean,
        defaultCat: CameraLensCategory
    ): CameraLensInfo {
        val focalLengths = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focalMm = focalLengths?.firstOrNull() ?: 4.2f
        val physSize = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val eq35 = if (physSize != null && physSize.width > 0f) {
            ((focalMm * 36f) / physSize.width).toInt().coerceIn(10, 200)
        } else 26

        val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val manualSensor = caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)
        val isoRange = ch.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange = ch.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocus = ch.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f
        val aeCompRange = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val aeCompStep = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: 0.33f
        val aeLockAvail = ch.get(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE) ?: false
        val awbLockAvail = ch.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) ?: false
        val awbModes = ch.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: IntArray(0)
        val supportsWbGains = awbModes.contains(CameraCharacteristics.CONTROL_AWB_MODE_OFF) && manualSensor
        val hasFlash = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) ?: false

        val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val videoSizes = map?.getOutputSizes(MediaRecorder::class.java)
            ?.filter { it.width >= 1280 && it.height >= 720 && it.width <= 4096 }
            ?.sortedByDescending { it.width * it.height }
            ?.distinctBy { "${it.width}x${it.height}" }
            ?.map { CameraSizeOption(it.width, it.height) }
            ?.take(24)
            ?: listOf(CameraSizeOption(1920, 1080), CameraSizeOption(1280, 720))

        val fpsRanges = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
        val fpsSet = mutableSetOf<Int>()
        for (r in fpsRanges) {
            if (r.upper >= 24 && r.lower <= 24) fpsSet.add(24)
            if (r.upper >= 25 && r.lower <= 25) fpsSet.add(25)
            if (r.upper >= 30) fpsSet.add(30)
            if (r.upper >= 60) fpsSet.add(60)
        }
        val hs120 = runCatching {
            map?.highSpeedVideoFpsRanges?.any { it.upper >= 120 } == true
        }.getOrDefault(false)
        if (hs120) fpsSet.add(120)
        if (fpsSet.isEmpty()) fpsSet.add(30)

        val (minZoom, maxZoom) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val zRange = ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            (zRange?.lower ?: 1f) to (zRange?.upper ?: 4f)
        } else {
            val maxZ = ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 4f
            1f to maxZ.coerceAtLeast(1f)
        }

        val hwLevel = when (ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            else -> "LEGACY"
        }

        // android/camera-samples best practices: query real OIS, EIS, 10-bit HDR, and sensor orientation
        val oisModes = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val supportsOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        val eisModes = ch.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: IntArray(0)
        val supportsEis = eisModes.contains(CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON)
        val supportsHdr10Bit = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                caps.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT) &&
                    (ch.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles?.any {
                        it != android.hardware.camera2.params.DynamicRangeProfiles.STANDARD
                    } == true)
            }.getOrDefault(false)
        } else false
        val sensorOrientationDeg = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: if (isFront) 270 else 90

        return CameraLensInfo(
            cameraId = cameraId,
            physicalCameraId = physicalCameraId,
            category = defaultCat,
            isFront = isFront,
            focalLengthMm = focalMm,
            equivalent35Mm = eq35,
            minZoom = minZoom,
            maxZoom = maxZoom.coerceAtMost(10f),
            supportsManualSensor = manualSensor && isoRange != null && expRange != null,
            isoMin = isoRange?.lower ?: 100,
            isoMax = isoRange?.upper ?: 3200,
            exposureTimeMinNs = expRange?.lower ?: 100_000L,
            exposureTimeMaxNs = (expRange?.upper ?: 100_000_000L).coerceAtMost(250_000_000L),
            supportsExposureComp = aeCompRange != null && aeCompRange.lower < aeCompRange.upper,
            aeCompMin = aeCompRange?.lower ?: -6,
            aeCompMax = aeCompRange?.upper ?: 6,
            aeCompStep = aeCompStep,
            supportsAeLock = aeLockAvail,
            supportsAwbLock = awbLockAvail,
            supportsManualWbGains = supportsWbGains,
            supportsManualFocus = minFocus > 0.05f,
            minFocusDistanceDiopters = minFocus,
            supportsFlash = hasFlash && !isFront,
            supportedVideoSizes = videoSizes,
            supportedFps = fpsSet.sorted(),
            highSpeed120Supported = hs120,
            hardwareLevelLabel = hwLevel,
            supportsOis = supportsOis,
            supportsEis = supportsEis,
            supportsHdr10Bit = supportsHdr10Bit,
            sensorOrientationDeg = sensorOrientationDeg
        )
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        lens: CameraLensInfo,
        surfaceTexture: SurfaceTexture,
        width: Int,
        height: Int,
        fps: Int,
        controls: CameraManualControls
    ) {
        startThread()
        val gen = closeCameraInternal()
        if (surfaceTexture.isReleased) {
            onSurfaceAbandoned()
            return
        }
        activeLens = lens
        activeWidth = width
        activeHeight = height
        activeFps = fps.coerceIn(24, if (lens.highSpeed120Supported) 120 else if (lens.supports60Fps) 60 else 30)
        activeControls = controls
        previewSurfaceTexture = surfaceTexture

        try {
            val ch = cameraManager.getCameraCharacteristics(lens.cameraId)
            sensorArraySize = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            // Pick best preview buffer size matching aspect ratio up to 1080p for crisp real-time LUT preview
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val prevSizes = map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
            val chosenPrev = pickBestSize(prevSizes, minOf(width, 1920), minOf(height, 1080))
            if (surfaceTexture.isReleased) {
                onSurfaceAbandoned()
                return
            }
            surfaceTexture.setDefaultBufferSize(chosenPrev.width, chosenPrev.height)
            val newSurface = Surface(surfaceTexture)
            if (!newSurface.isValid) {
                newSurface.release()
                onSurfaceAbandoned()
                return
            }
            synchronized(cameraLock) {
                if (gen != sessionGen.get()) {
                    newSurface.release()
                    return
                }
                previewSurface = newSurface
            }

            cameraManager.openCamera(lens.cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    synchronized(cameraLock) {
                        if (gen != sessionGen.get()) {
                            try { camera.close() } catch (_: Exception) {}
                            return
                        }
                        cameraDevice = camera
                    }
                    startPreviewSession(expectedGen = gen)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    synchronized(cameraLock) {
                        if (gen != sessionGen.get()) {
                            try { camera.close() } catch (_: Exception) {}
                            return
                        }
                        try { camera.close() } catch (_: Exception) {}
                        cameraDevice = null
                    }
                    onError("تم فصل الكاميرا — قد تكون قيد الاستخدام في تطبيق آخر أو مكالمة.")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    synchronized(cameraLock) {
                        try { camera.close() } catch (_: Exception) {}
                        if (gen != sessionGen.get()) return
                        cameraDevice = null
                    }
                    onError("تعذّر فتح الكاميرا (رمز الخطأ: $error).")
                }
            }, bgHandler)
        } catch (e: Exception) {
            Log.e(TAG, "openCamera failed", e)
            val msg = e.message.orEmpty()
            if (msg.contains("abandoned", ignoreCase = true) || msg.contains("released", ignoreCase = true)) {
                onSurfaceAbandoned()
            } else {
                onError("تعذّر تشغيل الكاميرا: ${msg.ifBlank { "تحقق من الصلاحيات" }}")
            }
        }
    }

    private fun startPreviewSession(
        extraSurface: Surface? = null,
        isRecordingTemplate: Boolean = false,
        expectedGen: Long = sessionGen.get(),
        onSessionReady: (() -> Unit)? = null
    ) {
        val (cam, pSurf, pSt) = synchronized(cameraLock) {
            if (expectedGen != sessionGen.get()) return
            Triple(cameraDevice, previewSurface, previewSurfaceTexture)
        }
        if (cam == null || pSurf == null) return
        if (!pSurf.isValid || pSt?.isReleased == true) {
            onSurfaceAbandoned()
            return
        }
        val targets = mutableListOf(pSurf)
        if (extraSurface != null) {
            if (!extraSurface.isValid) {
                onError("سطح التسجيل غير صالح.")
                return
            }
            targets.add(extraSurface)
        }

        try {
            synchronized(cameraLock) {
                if (expectedGen != sessionGen.get()) return
                try { captureSession?.close() } catch (_: Exception) {}
                captureSession = null
            }
            val template = if (isRecordingTemplate) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW
            val builder = cam.createCaptureRequest(template).apply {
                addTarget(pSurf)
                if (extraSurface != null) addTarget(extraSurface)
            }
            previewRequestBuilder = builder
            applyControlsToBuilder(builder)

            @Suppress("DEPRECATION")
            cam.createCaptureSession(targets, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    synchronized(cameraLock) {
                        if (expectedGen != sessionGen.get()) {
                            try { session.close() } catch (_: Exception) {}
                            return
                        }
                        captureSession = session
                    }
                    try {
                        session.setRepeatingRequest(builder.build(), captureCallback, bgHandler)
                        onSessionReady?.invoke()
                    } catch (e: Exception) {
                        Log.e(TAG, "setRepeatingRequest failed", e)
                        val m = e.message.orEmpty()
                        if (m.contains("abandoned", ignoreCase = true)) {
                            onSurfaceAbandoned()
                        } else if (onSessionReady != null) {
                            onError("تعذّر بدء جلسة التسجيل: $m")
                        } else {
                            onError("تعذّر استمرار المعاينة: $m")
                        }
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    if (expectedGen != sessionGen.get()) return
                    onError("تعذّر تهيئة جلسة التصوير بهذه الدقة أو معدل الإطارات.")
                }
            }, bgHandler)
        } catch (e: Exception) {
            Log.e(TAG, "startPreviewSession failed", e)
            val m = e.message.orEmpty()
            if (m.contains("abandoned", ignoreCase = true) || m.contains("Surface", ignoreCase = true)) {
                onSurfaceAbandoned()
            } else {
                onError("تعذّر بدء المعاينة المباشرة: $m")
            }
        }
    }

    fun applyControls(controls: CameraManualControls) {
        activeControls = controls
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        bgHandler?.post {
            try {
                applyControlsToBuilder(builder)
                session.setRepeatingRequest(builder.build(), captureCallback, bgHandler)
            } catch (e: Exception) {
                Log.w(TAG, "applyControls failed", e)
            }
        }
    }

    fun triggerTapToFocus(normX: Float, normY: Float) {
        val builder = previewRequestBuilder ?: return
        val session = captureSession ?: return
        val rect = sensorArraySize ?: return
        bgHandler?.post {
            try {
                val cx = (rect.left + normX.coerceIn(0.05f, 0.95f) * rect.width()).toInt()
                val cy = (rect.top + normY.coerceIn(0.05f, 0.95f) * rect.height()).toInt()
                val half = minOf(rect.width(), rect.height()) / 10
                val meterRect = Rect(
                    (cx - half).coerceAtLeast(rect.left),
                    (cy - half).coerceAtLeast(rect.top),
                    (cx + half).coerceAtMost(rect.right),
                    (cy + half).coerceAtMost(rect.bottom)
                )
                val mr = arrayOf(MeteringRectangle(meterRect, MeteringRectangle.METERING_WEIGHT_MAX))
                builder.set(CaptureRequest.CONTROL_AF_REGIONS, mr)
                builder.set(CaptureRequest.CONTROL_AE_REGIONS, mr)
                builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                session.capture(builder.build(), captureCallback, bgHandler)
                builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
                session.setRepeatingRequest(builder.build(), captureCallback, bgHandler)
            } catch (e: Exception) {
                Log.w(TAG, "Tap focus failed", e)
            }
        }
    }

    private fun applyControlsToBuilder(b: CaptureRequest.Builder) {
        val lens = activeLens ?: return
        val c = activeControls

        // Target FPS range (honors 24 / 25 / 30 / 60 where supported!)
        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(minOf(activeFps, 30), minOf(activeFps, 60)))

        // Exposure / ISO / Shutter Speed (ONLY when device supports MANUAL_SENSOR!)
        val useManualSensor = lens.supportsManualSensor && (!c.isoAuto || !c.shutterAuto)
        if (useManualSensor) {
            b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val iso = c.iso.coerceIn(lens.isoMin, lens.isoMax)
            val shutter = c.shutterSpeedNs.coerceIn(lens.exposureTimeMinNs, lens.exposureTimeMaxNs)
            b.set(CaptureRequest.SENSOR_SENSITIVITY, iso)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, shutter)
        } else {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
            if (lens.supportsExposureComp) {
                b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, c.exposureCompIndex.coerceIn(lens.aeCompMin, lens.aeCompMax))
            }
            if (lens.supportsAeLock) {
                b.set(CaptureRequest.CONTROL_AE_LOCK, c.aeLock)
            }
        }

        // Focus (Auto / Manual Distance / Lock)
        if (lens.supportsManualFocus && c.focusMode == CameraFocusMode.MANUAL) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            b.set(CaptureRequest.LENS_FOCUS_DISTANCE, (c.focusDistanceNorm.coerceIn(0f, 1f) * lens.minFocusDistanceDiopters))
        } else if (c.focusMode == CameraFocusMode.LOCKED) {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_AUTO)
        } else {
            b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
        }

        // White Balance (Auto / Manual Kelvin -> RGB Gains / Lock)
        if (lens.supportsManualWbGains && c.wbMode == CameraWbMode.MANUAL) {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            b.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            b.set(CaptureRequest.COLOR_CORRECTION_GAINS, kelvinToRggbGains(c.kelvin, c.wbTint))
        } else {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            if (lens.supportsAwbLock) {
                b.set(CaptureRequest.CONTROL_AWB_LOCK, c.wbMode == CameraWbMode.LOCKED)
            }
        }

        // Zoom (real optical/digital ratio)
        val clampedZoom = c.zoomRatio.coerceIn(lens.minZoom, lens.maxZoom)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, clampedZoom)
        } else {
            sensorArraySize?.let { rect ->
                val cropW = (rect.width() / clampedZoom).toInt().coerceAtLeast(100)
                val cropH = (rect.height() / clampedZoom).toInt().coerceAtLeast(100)
                val left = rect.centerX() - cropW / 2
                val top = rect.centerY() - cropH / 2
                b.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
            }
        }

        // Video Stabilization (android/camera-samples best practice: real OIS/EIS hardware gating!)
        if (lens.supportsEis) {
            b.set(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (c.stabilizationEnabled) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )
        }
        if (lens.supportsOis && !lens.supportsEis) {
            b.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (c.stabilizationEnabled) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }

        // Torch / Flash
        if (lens.supportsFlash) {
            b.set(CaptureRequest.FLASH_MODE, if (c.torchEnabled) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
        }
    }

    private fun kelvinToRggbGains(kelvin: Int, tint: Float): RggbChannelVector {
        val temp = (kelvin.coerceIn(2500, 8500) / 100.0)
        val r = if (temp <= 66) 255.0 else 329.698727446 * (temp - 60.0).pow(-0.1332047592)
        val g = if (temp <= 66) 99.4708025861 * ln(temp) - 161.1195681661 else 288.1221695283 * (temp - 60.0).pow(-0.0755148492)
        val b = if (temp >= 66) 255.0 else if (temp <= 19) 0.0 else 138.5177312231 * ln(temp - 10.0) - 305.0447927307
        val rn = (r / g.coerceAtLeast(1.0)).toFloat().coerceIn(0.6f, 2.8f)
        val bn = (b / g.coerceAtLeast(1.0)).toFloat().coerceIn(0.6f, 2.8f)
        // Approximate inverse camera white-balance compensation + green/magenta tint
        val redGain = (1.65f / rn).coerceIn(0.8f, 3.0f)
        val blueGain = (1.65f / bn).coerceIn(0.8f, 3.0f)
        val greenGain = (1.0f - tint.coerceIn(-1f, 1f) * 0.25f).coerceIn(0.75f, 1.35f)
        return RggbChannelVector(redGain, greenGain, greenGain, blueGain)
    }

    private val captureCallback = object : CameraCaptureSession.CaptureCallback() {
        private var lastEmitMs = 0L
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val now = System.currentTimeMillis()
            if (now - lastEmitMs < 280L) return
            lastEmitMs = now
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: 0
            val shutter = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: 0L
            onLiveSensorReadout(iso, shutter)
        }
    }

    fun startRecording(
        lutMode: CameraLutMode,
        bitrateBps: Int,
        recordAudio: Boolean,
        glRenderer: CinemaGlCameraRenderer,
        orientationHint: Int = 90,
        onAudioLevel: (Float, Float) -> Unit = { _, _ -> }
    ): Boolean {
        if (isRecording) return false
        val lens = activeLens ?: return false
        activeLutMode = lutMode

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        recordingDisplayName = "CINEMA_$stamp.mp4"
        val (uri, pfd, file) = createOutputDestination(recordingDisplayName) ?: run {
            onError("تعذّر إنشاء ملف الفيديو في مساحة التخزين.")
            return false
        }
        recordingUri = uri
        recordingPfd = pfd
        recordingFile = file
        recordingStartMs = System.currentTimeMillis()

        return if (lutMode == CameraLutMode.RECORD_WITH_LUT) {
            // Path B: GPU-baked 3D LUT + Image Controls via OpenGL ES -> MediaCodec H.264 + AudioRecord AAC -> MediaMuxer
            val recW = minOf(activeWidth, 1920)
            val recH = minOf(activeHeight, 1080)
            val rec = GlVideoAudioRecorder(
                width = recW,
                height = recH,
                fps = minOf(activeFps, 60),
                bitrateBps = bitrateBps,
                orientationHint = orientationHint,
                recordAudio = recordAudio,
                outputFd = pfd.fileDescriptor,
                onAudioLevel = onAudioLevel,
                onError = { msg -> onError(msg) }
            )
            val ok = rec.start()
            val surf = rec.inputSurface
            if (!ok || surf == null) {
                cleanupFailedOutput()
                return false
            }
            glRecorder = rec
            glRenderer.attachRecordingSurface(surf, recW, recH)
            isRecording = true
            true
        } else {
            // Path A: Ultra-stable Camera2 -> Hardware MediaRecorder (zero GPU encode overhead!)
            try {
                val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
                if (recordAudio) mr.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
                mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                mr.setOutputFile(pfd.fileDescriptor)
                mr.setVideoEncodingBitRate(bitrateBps.coerceIn(4_000_000, 100_000_000))
                mr.setVideoFrameRate(minOf(activeFps, if (lens.highSpeed120Supported) 120 else if (lens.supports60Fps) 60 else 30))
                mr.setVideoSize(activeWidth, activeHeight)
                mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                if (recordAudio) {
                    mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    mr.setAudioEncodingBitRate(128_000)
                    mr.setAudioSamplingRate(48_000)
                }
                mr.setOrientationHint(if (lens.isFront) 270 else orientationHint)
                mr.prepare()
                mediaRecorder = mr
                isRecording = true
                startPreviewSession(extraSurface = mr.surface, isRecordingTemplate = true) {
                    try {
                        mr.start()
                    } catch (e: Exception) {
                        Log.e(TAG, "MediaRecorder start failed", e)
                        isRecording = false
                        onError("تعذّر بدء التسجيل: ${e.message ?: ""}")
                    }
                }
                true
            } catch (e: Exception) {
                Log.e(TAG, "MediaRecorder setup failed", e)
                onError("تعذّر تهيئة مسجّل الفيديو بهذه الإعدادات (${activeWidth}×${activeHeight}@${activeFps}fps).")
                cleanupFailedOutput()
                false
            }
        }
    }

    fun stopRecording(glRenderer: CinemaGlCameraRenderer): Triple<Uri, String, Long>? {
        if (!isRecording) return null
        isRecording = false
        val durMs = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L)
        val ok = if (activeLutMode == CameraLutMode.RECORD_WITH_LUT) {
            glRenderer.detachRecordingSurface()
            val stopped = glRecorder?.stop() == true
            glRecorder = null
            stopped
        } else {
            val mr = mediaRecorder
            mediaRecorder = null
            val stopped = try {
                if (durMs >= 500L) mr?.stop()
                durMs >= 500L
            } catch (e: Exception) {
                Log.w(TAG, "MediaRecorder stop error", e)
                false
            } finally {
                try { mr?.release() } catch (_: Exception) {}
                startPreviewSession(extraSurface = null, isRecordingTemplate = false)
            }
            stopped
        }

        val uri = recordingUri
        val name = recordingDisplayName
        val pfd = recordingPfd
        recordingPfd = null
        recordingUri = null
        try { pfd?.close() } catch (_: Exception) {}

        if (!ok || uri == null) {
            cleanupFailedOutput()
            onError("التسجيل قصير جدًا أو تعذّر حفظه.")
            return null
        }

        // Publish MediaStore item on Android 10+ so it immediately appears in Gallery
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && uri.scheme == "content") {
            runCatching {
                val cv = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                context.contentResolver.update(uri, cv, null, null)
            }
        }
        recordingFile = null
        return Triple(uri, name, durMs)
    }

    private fun createOutputDestination(displayName: String): Triple<Uri, ParcelFileDescriptor, File?>? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cv = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CINEMA_AI")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv) ?: return null
                val pfd = context.contentResolver.openFileDescriptor(uri, "w") ?: return null
                Triple(uri, pfd, null)
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "CINEMA_AI").apply { mkdirs() }
                val f = File(dir, displayName)
                val pfd = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE)
                Triple(Uri.fromFile(f), pfd, f)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Output destination error", e)
            null
        }
    }

    private fun cleanupFailedOutput() {
        try { recordingPfd?.close() } catch (_: Exception) {}
        recordingPfd = null
        recordingUri?.let { u ->
            if (u.scheme == "content") runCatching { context.contentResolver.delete(u, null, null) }
        }
        recordingFile?.let { runCatching { it.delete() } }
        recordingUri = null
        recordingFile = null
    }

    fun getMediaRecorderAmplitude01(): Float {
        return try {
            val amp = mediaRecorder?.maxAmplitude ?: 0
            (amp / 32768f).coerceIn(0f, 1f)
        } catch (_: Exception) {
            0f
        }
    }

    fun closeCamera() {
        closeCameraInternal()
    }

    private fun closeCameraInternal(): Long = synchronized(cameraLock) {
        val nextGen = sessionGen.incrementAndGet()
        try {
            if (isRecording) {
                try { mediaRecorder?.stop() } catch (_: Exception) {}
                try { glRecorder?.stop() } catch (_: Exception) {}
                isRecording = false
            }
            try { mediaRecorder?.release() } catch (_: Exception) {}
            mediaRecorder = null
            glRecorder = null
            try { captureSession?.close() } catch (_: Exception) {}
            captureSession = null
            try { cameraDevice?.close() } catch (_: Exception) {}
            cameraDevice = null
            try { previewSurface?.release() } catch (_: Exception) {}
            previewSurface = null
            previewSurfaceTexture = null
            previewRequestBuilder = null
        } catch (_: Exception) {}
        nextGen
    }

    private fun pickBestSize(sizes: Array<Size>, maxW: Int, maxH: Int): Size {
        val candidates = sizes.filter { it.width <= maxW && it.height <= maxH }
        return candidates.maxByOrNull { s ->
            val ratioPenalty = abs((s.width.toFloat() / s.height.coerceAtLeast(1)) - (16f / 9f))
            (s.width * s.height) - (ratioPenalty * 400_000f).toInt()
        } ?: sizes.firstOrNull() ?: Size(1280, 720)
    }

    companion object {
        private const val TAG = "CinemaCamera2Ctrl"
    }
}
