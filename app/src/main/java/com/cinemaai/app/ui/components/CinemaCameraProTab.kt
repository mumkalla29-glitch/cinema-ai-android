package com.cinemaai.app.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.TextureView
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cinemaai.app.camera.*
import com.cinemaai.app.engine.LutLibraryEngine
import com.cinemaai.app.model.*
import com.cinemaai.app.ui.MainViewModel
import com.cinemaai.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class CameraDrawerPanel(val labelAr: String) {
    NONE(""),
    MANUAL("يدوي"),
    FILTERS("الفلاتر"),
    TOOLS("الأدوات"),
    PROFILES("الملفات"),
    SESSION("لقطاتي")
}

private enum class CameraLiveState(val labelAr: String) {
    STARTING("جارٍ تشغيل الكاميرا..."),
    LIVE("مباشر ✓"),
    RECOVERING("إعادة تهيئة المعاينة..."),
    STALLED("توقّف تدفّق الإطارات"),
    ERROR("خطأ في المعاينة"),
    PAUSED("متوقفة مؤقتًا")
}

private val GlassDark = Color(0xC8080A0D)
private val GlassElev = Color(0xD812161E)

@Composable
fun CinemaCameraProTab(
    vm: MainViewModel,
    sessionClips: List<CameraSessionClip>,
    shootingProfiles: List<CinemaShootingProfile>,
    favFilterIds: Set<String>,
    onExitCamera: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    // Runtime permissions
    var hasCameraPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var hasAudioPerm by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        hasCameraPerm = res[Manifest.permission.CAMERA] == true || ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        hasAudioPerm = res[Manifest.permission.RECORD_AUDIO] == true || ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    // Core states
    var cameraMode by remember { mutableStateOf(CameraMode.AUTO_CINEMA) }
    var lutMode by remember { mutableStateOf(CameraLutMode.ORIGINAL_PLUS_METADATA) }
    var activePanel by remember { mutableStateOf(CameraDrawerPanel.NONE) }
    var hudVisible by remember { mutableStateOf(true) }

    var filters by remember { mutableStateOf(CameraFilterCatalog.builtIn20) }
    var activeFilter by remember { mutableStateOf(CameraFilterCatalog.builtIn20.first()) }
    var lutEnabled by remember { mutableStateOf(true) }
    var lutIntensity by remember { mutableStateOf(0.80f) }
    var compareBeforeAfter by remember { mutableStateOf(false) }

    var activeRecProfile by remember { mutableStateOf(CameraRecordingProfile.HOLLYWOOD_24) }
    var activeShootingProfileId by remember { mutableStateOf(shootingProfiles.firstOrNull()?.id ?: "nature") }
    var imageControls by remember { mutableStateOf(CameraImageControls()) }
    var manualControls by remember { mutableStateOf(CameraManualControls()) }
    var monitoring by remember { mutableStateOf(CameraMonitoringFlags()) }

    var telemetry by remember { mutableStateOf(CameraTelemetry()) }
    var aiSuggestion by remember { mutableStateOf<AiCinematographerSuggestion?>(null) }
    var statusError by remember { mutableStateOf<String?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var recElapsedSec by remember { mutableStateOf(0) }
    var focusReticle by remember { mutableStateOf<Offset?>(null) }
    var activeLutAtlas by remember { mutableStateOf<Bitmap?>(null) }

    // V12.1 REAL camera health & recovery state (NEVER assumes camera works just because UI rendered!)
    var liveState by remember { mutableStateOf(CameraLiveState.STARTING) }
    var lastFrameMs by remember { mutableStateOf(0L) }
    var restartNonce by remember { mutableStateOf(0) }
    var recoveryAttempts by remember { mutableStateOf(0) }
    var isLifecyclePaused by remember { mutableStateOf(false) }
    var sessionStartMs by remember { mutableStateOf(System.currentTimeMillis()) }

    fun requestCleanRecovery(reasonAr: String, allowAutoRetry: Boolean = true) {
        if (isLifecyclePaused) return
        if (allowAutoRetry && recoveryAttempts < 2) {
            recoveryAttempts++
            liveState = CameraLiveState.RECOVERING
            statusError = null
            restartNonce++
        } else {
            liveState = CameraLiveState.ERROR
            statusError = reasonAr
        }
    }

    // Camera hardware discovery
    val cameraCtrl = remember {
        CinemaCamera2Controller(
            context = context,
            onLiveSensorReadout = { iso, shutter ->
                telemetry = telemetry.copy(liveIso = iso, liveShutterNs = shutter)
            },
            onSurfaceAbandoned = {
                scope.launch {
                    requestCleanRecovery("تم تحرير سطح المعاينة — اضغط «إعادة تشغيل» للمحاولة مجددًا.", allowAutoRetry = true)
                }
            },
            onError = { msg ->
                scope.launch {
                    isRecording = false
                    if (msg.contains("abandoned", ignoreCase = true) && recoveryAttempts < 2) {
                        requestCleanRecovery("تعذّر بدء المعاينة المباشرة — تم تحرير السطح.", allowAutoRetry = true)
                    } else {
                        liveState = CameraLiveState.ERROR
                        statusError = msg
                    }
                }
            }
        )
    }
    val telemetryMonitor = remember { CameraTelemetryMonitor(context) }

    val discoveredLenses = remember(hasCameraPerm) {
        if (hasCameraPerm) cameraCtrl.discoverLenses() else emptyList()
    }
    var activeLens by remember(discoveredLenses) {
        mutableStateOf(
            discoveredLenses.firstOrNull { !it.isFront && it.category == CameraLensCategory.WIDE }
                ?: discoveredLenses.firstOrNull()
        )
    }

    var previewSurfaceTexture by remember { mutableStateOf<SurfaceTexture?>(null) }
    var previewSize by remember { mutableStateOf(1080 to 1920) }

    val glRenderer = remember {
        CinemaGlCameraRenderer(
            onCameraSurfaceReady = { camSt ->
                val lens = activeLens
                if (lens != null && hasCameraPerm && !isLifecyclePaused) {
                    val chosen = pickSupportedSizeForProfile(lens, activeRecProfile)
                    val chosenFps = pickSupportedFpsForProfile(lens, activeRecProfile)
                    cameraCtrl.openCamera(lens, camSt, chosen.width, chosen.height, chosenFps, manualControls)
                }
            },
            onLiveFrameTelemetry = { ft ->
                telemetry = telemetry.copy(
                    avgLuma = ft.avgLuma,
                    avgWarmBias = ft.avgWarmBias,
                    highlightClipPct = ft.highlightClipPct,
                    shadowCrushPct = ft.shadowCrushPct,
                    shakeLevel = ft.shakeLevel,
                    focusScore = ft.focusScore,
                    histogramBins = ft.histogramBins,
                    waveformMin = ft.waveformMin,
                    waveformMax = ft.waveformMax,
                    waveformAvg = ft.waveformAvg
                )
            },
            onFrameRendered = { _, tsMs ->
                lastFrameMs = tsMs
                if (liveState != CameraLiveState.LIVE) {
                    liveState = CameraLiveState.LIVE
                    statusError = null
                }
            },
            onGlError = { msg ->
                scope.launch {
                    isRecording = false
                    requestCleanRecovery(msg, allowAutoRetry = true)
                }
            }
        )
    }

    // Strict lifecycle pause/resume handling (fixes phone call / home button / app switch abandonment!)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    isLifecyclePaused = true
                    if (isRecording) {
                        val saved = cameraCtrl.stopRecording(glRenderer)
                        isRecording = false
                        if (saved != null) {
                            val lens = activeLens
                            if (lens != null) {
                                val chosenSize = pickSupportedSizeForProfile(lens, activeRecProfile)
                                val chosenFps = pickSupportedFpsForProfile(lens, activeRecProfile)
                                val prof = shootingProfiles.firstOrNull { it.id == activeShootingProfileId }
                                val meta = CameraCaptureMetadata(
                                    filterId = activeFilter.id,
                                    filterName = activeFilter.nameAr,
                                    lutRef = activeFilter.lutAssetRef,
                                    lutIntensity = lutIntensity,
                                    lutEnabled = lutEnabled,
                                    lutMode = lutMode,
                                    width = chosenSize.width,
                                    height = chosenSize.height,
                                    fps = chosenFps,
                                    shutterSpeedNs = if (manualControls.shutterAuto) telemetry.liveShutterNs else manualControls.shutterSpeedNs,
                                    iso = if (manualControls.isoAuto) telemetry.liveIso.coerceAtLeast(lens.isoMin) else manualControls.iso,
                                    wbKelvin = manualControls.kelvin,
                                    wbTint = manualControls.wbTint,
                                    lensLabel = lens.category.labelAr,
                                    focalLengthMm = lens.focalLengthMm,
                                    zoomRatio = manualControls.zoomRatio,
                                    capturedAtMs = System.currentTimeMillis(),
                                    shootingProfileId = activeShootingProfileId,
                                    shootingProfileNameAr = prof?.nameAr ?: "مخصص",
                                    imageControls = imageControls
                                )
                                vm.recordCameraSessionClip(saved.first, saved.second, saved.third, meta)
                            }
                        }
                    }
                    // STRICT ORDER: close Camera2 FIRST, THEN stop GL renderer so SurfaceTexture is never abandoned under Camera2!
                    cameraCtrl.closeCamera()
                    glRenderer.stop()
                    telemetryMonitor.stopStandbyMicMeter()
                    telemetryMonitor.stopSensors()
                    liveState = CameraLiveState.PAUSED
                }
                Lifecycle.Event.ON_RESUME -> {
                    isLifecyclePaused = false
                    if (hasCameraPerm && previewSurfaceTexture != null) {
                        recoveryAttempts = 0
                        statusError = null
                        liveState = CameraLiveState.STARTING
                        restartNonce++
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Custom LUT importer (.cube / .3dl)
    val importLutLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val parsed = withContext(Dispatchers.IO) {
                    LutLibraryEngine.parseLutFromRef(context, uri.toString())
                }
                if (parsed != null) {
                    val preset = CameraFilterPreset(
                        id = "custom_${System.currentTimeMillis().toString().takeLast(5)}",
                        nameEn = parsed.title,
                        nameAr = parsed.title.take(22),
                        lutAssetRef = uri.toString(),
                        mappedStyleId = "custom_lut",
                        swatchColors = listOf(0xFF1F1C3A, 0xFF7B5EA7, 0xFFE8A838),
                        categoryAr = "مستورد",
                        isUserImported = true
                    )
                    filters = listOf(preset) + filters
                    activeFilter = preset
                    lutEnabled = true
                    activeLutAtlas?.recycle()
                    activeLutAtlas = parsed.atlasBitmap
                    glRenderer.setLutAtlas(parsed.atlasBitmap)
                    statusError = null
                } else {
                    statusError = "ملف الفلتر غير صالح (يرجى اختيار ملف .cube أو .3dl قياسي)."
                }
            }
        }
    }

    // Load active .cube LUT whenever filter changes
    LaunchedEffect(activeFilter.id) {
        val loaded = withContext(Dispatchers.IO) {
            LutLibraryEngine.parseLutFromRef(context, activeFilter.lutAssetRef)
        }
        if (loaded != null) {
            activeLutAtlas = loaded.atlasBitmap
            glRenderer.setLutAtlas(loaded.atlasBitmap)
        }
    }

    // Keep GL render state synchronized
    LaunchedEffect(lutEnabled, lutIntensity, compareBeforeAfter, monitoring, imageControls, activeLens) {
        glRenderer.state = CinemaGlCameraRenderer.RenderState(
            lutEnabled = lutEnabled,
            lutStrength = lutIntensity,
            compareBeforeAfter = compareBeforeAfter,
            zebraEnabled = monitoring.zebraExposure,
            falseColorEnabled = monitoring.falseColor,
            focusPeakingEnabled = monitoring.focusPeaking,
            imageControls = imageControls,
            mirrorFront = activeLens?.isFront == true
        )
    }

    // Cleanly re-open Camera2 + GL whenever lens, recording profile, surface, resume, or recovery changes!
    LaunchedEffect(activeLens?.cameraId, activeRecProfile, hasCameraPerm, previewSurfaceTexture, restartNonce, isLifecyclePaused) {
        if (isLifecyclePaused || !hasCameraPerm || isRecording) return@LaunchedEffect
        val st = previewSurfaceTexture ?: return@LaunchedEffect
        if (activeLens == null) return@LaunchedEffect
        if (st.isReleased) {
            liveState = CameraLiveState.ERROR
            statusError = "سطح المعاينة أُغلق — يرجى إغلاق تبويب الكاميرا وفتحه مجددًا."
            return@LaunchedEffect
        }
        if (liveState != CameraLiveState.RECOVERING) liveState = CameraLiveState.STARTING
        sessionStartMs = System.currentTimeMillis()
        lastFrameMs = 0L
        // STRICT ORDER: close old Camera2 session BEFORE restarting GL (prevents "Surface was abandoned"!)
        withContext(Dispatchers.IO) {
            cameraCtrl.closeCamera()
            glRenderer.stop()
        }
        delay(120L)
        if (!isLifecyclePaused && !st.isReleased) {
            // Re-ensure cached LUT is attached on restart
            activeLutAtlas?.takeIf { !it.isRecycled }?.let { glRenderer.setLutAtlas(it) }
            glRenderer.start(st, previewSize.first, previewSize.second)
        }
    }

    // Real frame-streaming watchdog (NEVER reports "جاهز" when frames stop arriving!)
    LaunchedEffect(hasCameraPerm, isLifecyclePaused, restartNonce) {
        if (!hasCameraPerm || isLifecyclePaused) return@LaunchedEffect
        var liveHealthyTicks = 0
        while (true) {
            delay(700L)
            if (isLifecyclePaused) break
            val now = System.currentTimeMillis()
            if (liveState == CameraLiveState.LIVE) {
                if (lastFrameMs > 0L && now - lastFrameMs > 2800L) {
                    liveHealthyTicks = 0
                    liveState = CameraLiveState.STALLED
                    requestCleanRecovery("توقّف تدفّق إطارات المعاينة — اضغط «إعادة تشغيل».", allowAutoRetry = true)
                } else {
                    liveHealthyTicks++
                    if (liveHealthyTicks >= 3) recoveryAttempts = 0
                }
            } else if (liveState == CameraLiveState.STARTING || liveState == CameraLiveState.RECOVERING) {
                if (lastFrameMs == 0L && now - sessionStartMs > 4500L) {
                    liveState = CameraLiveState.STALLED
                    requestCleanRecovery("لم تصل إطارات من الكاميرا خلال 4.5 ثوانٍ — تحقق من عدم استخدام تطبيق آخر للكاميرا.", allowAutoRetry = true)
                }
            }
        }
    }

    // Sync manual controls to Camera2
    LaunchedEffect(manualControls) {
        cameraCtrl.applyControls(manualControls)
    }

    // Telemetry ticker + AI Cinematographer updates
    LaunchedEffect(hasCameraPerm, hasAudioPerm, isRecording, cameraMode, activeShootingProfileId, isLifecyclePaused) {
        if (!hasCameraPerm || isLifecyclePaused) return@LaunchedEffect
        telemetryMonitor.startSensors()
        if (hasAudioPerm && !isRecording) telemetryMonitor.startStandbyMicMeter()
        try {
            while (true) {
                val (freeGb, batt, thermal) = telemetryMonitor.readSystemSnapshot()
                val audioPair = if (isRecording && lutMode != CameraLutMode.RECORD_WITH_LUT) {
                    val peak = cameraCtrl.getMediaRecorderAmplitude01()
                    val db = (20.0 * kotlin.math.log10(peak.coerceAtLeast(1e-4f).toDouble())).toFloat().coerceIn(-60f, 0f)
                    db to peak
                } else {
                    telemetryMonitor.standbyAudioDb to telemetryMonitor.standbyAudioPeak
                }
                telemetry = telemetry.copy(
                    storageFreeGb = freeGb,
                    batteryPct = batt.first,
                    batteryTempC = batt.second,
                    thermalStatusAr = thermal.first,
                    thermalWarning = thermal.second,
                    horizonRollDeg = telemetryMonitor.horizonRollDeg,
                    pitchDeg = telemetryMonitor.pitchDeg,
                    audioDb = audioPair.first,
                    audioPeak01 = audioPair.second
                )
                val prof = shootingProfiles.firstOrNull { it.id == activeShootingProfileId }
                val sug = AiCinematographerAssistant.analyze(telemetry, discoveredLenses, activeLens, prof)
                aiSuggestion = sug
                delay(450L)
            }
        } finally {
            telemetryMonitor.stopStandbyMicMeter()
            telemetryMonitor.stopSensors()
        }
    }

    // Recording timer
    LaunchedEffect(isRecording) {
        if (isRecording) {
            recElapsedSec = 0
            while (isRecording) {
                delay(1000L)
                recElapsedSec++
            }
        } else {
            recElapsedSec = 0
        }
    }

    // Clean up focus reticle indicator
    LaunchedEffect(focusReticle) {
        if (focusReticle != null) {
            delay(1300L)
            focusReticle = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            telemetryMonitor.stopStandbyMicMeter()
            telemetryMonitor.stopSensors()
            // STRICT ORDER: close Camera2 FIRST, THEN stop GL renderer!
            cameraCtrl.stopThread()
            glRenderer.stop()
        }
    }

    // Helper: Start / Stop recording (strictly gated on LIVE preview!)
    fun toggleRecord() {
        val lens = activeLens ?: return
        if (!isRecording) {
            if (liveState != CameraLiveState.LIVE || !cameraCtrl.isPreviewSessionActive()) {
                statusError = "المعاينة المباشرة غير جاهزة بعد — انتظر حتى تصبح الحالة «مباشر ✓» أو اضغط «إعادة تشغيل»."
                return
            }
            statusError = null
            val chosenSize = pickSupportedSizeForProfile(lens, activeRecProfile)
            val chosenFps = pickSupportedFpsForProfile(lens, activeRecProfile)
            val mbps = if (maxOf(chosenSize.width, chosenSize.height) >= 3600) {
                activeRecProfile.bitrateTier.factor4kMbps
            } else {
                activeRecProfile.bitrateTier.factor1080pMbps
            }
            telemetryMonitor.stopStandbyMicMeter()
            val started = cameraCtrl.startRecording(
                lutMode = lutMode,
                bitrateBps = mbps * 1_000_000,
                recordAudio = hasAudioPerm,
                glRenderer = glRenderer,
                onAudioLevel = { db, peak ->
                    telemetry = telemetry.copy(audioDb = db, audioPeak01 = peak)
                }
            )
            isRecording = started
        } else {
            val saved = cameraCtrl.stopRecording(glRenderer)
            isRecording = false
            if (hasAudioPerm) telemetryMonitor.startStandbyMicMeter()
            if (saved != null) {
                val (uri, name, durMs) = saved
                val chosenSize = pickSupportedSizeForProfile(lens, activeRecProfile)
                val chosenFps = pickSupportedFpsForProfile(lens, activeRecProfile)
                val prof = shootingProfiles.firstOrNull { it.id == activeShootingProfileId }
                val meta = CameraCaptureMetadata(
                    filterId = activeFilter.id,
                    filterName = activeFilter.nameAr,
                    lutRef = activeFilter.lutAssetRef,
                    lutIntensity = lutIntensity,
                    lutEnabled = lutEnabled,
                    lutMode = lutMode,
                    width = chosenSize.width,
                    height = chosenSize.height,
                    fps = chosenFps,
                    shutterSpeedNs = if (manualControls.shutterAuto) telemetry.liveShutterNs else manualControls.shutterSpeedNs,
                    iso = if (manualControls.isoAuto) telemetry.liveIso.coerceAtLeast(lens.isoMin) else manualControls.iso,
                    wbKelvin = manualControls.kelvin,
                    wbTint = manualControls.wbTint,
                    lensLabel = lens.category.labelAr,
                    focalLengthMm = lens.focalLengthMm,
                    zoomRatio = manualControls.zoomRatio,
                    capturedAtMs = System.currentTimeMillis(),
                    shootingProfileId = activeShootingProfileId,
                    shootingProfileNameAr = prof?.nameAr ?: "مخصص",
                    imageControls = imageControls
                )
                vm.recordCameraSessionClip(uri, name, durMs, meta)
            }
        }
    }

    // Helper: Apply AI suggestion (ONLY on explicit click!)
    fun applyAiSuggestion(sug: AiCinematographerSuggestion) {
        val f = filters.firstOrNull { it.id == sug.recommendedFilterId }
        if (f != null) {
            activeFilter = f
            lutEnabled = true
        }
        val matchingRec = when (sug.recommendedFps) {
            60 -> CameraRecordingProfile.SMOOTH_60
            30 -> CameraRecordingProfile.STANDARD_30
            else -> CameraRecordingProfile.HOLLYWOOD_24
        }
        activeRecProfile = matchingRec
        manualControls = manualControls.copy(
            kelvin = sug.recommendedKelvin,
            wbMode = if (activeLens?.supportsManualWbGains == true) CameraWbMode.MANUAL else CameraWbMode.AUTO,
            shutterSpeedNs = sug.recommendedShutterNs,
            exposureCompIndex = sug.suggestedExposureComp.coerceIn(activeLens?.aeCompMin ?: -4, activeLens?.aeCompMax ?: 4)
        )
        sug.recommendedLensId?.let { lid ->
            discoveredLenses.firstOrNull { it.cameraId == lid }?.let { activeLens = it }
        }
        statusError = null
    }

    // Helper: Permission Gate UI (100% Arabic)
    if (!hasCameraPerm) {
        Box(
            modifier = Modifier.fillMaxSize().background(CinemaBg).padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(CinemaSurfaceElev)
                    .border(1.dp, CinemaAccent.copy(alpha = 0.45f), RoundedCornerShape(22.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Rounded.Videocam, contentDescription = null, tint = CinemaAccentBright, modifier = Modifier.size(44.dp))
                Text("كاميرا السينما الاحترافية", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = CinemaText)
                Text(
                    "لفتح المعاينة المباشرة وتسجيل الفيديو بالفلاتر السينمائية والتحكم اليدوي، يرجى السماح بصلاحية الكاميرا والميكروفون.",
                    fontSize = 12.sp,
                    color = CinemaMuted,
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )
                Button(
                    onClick = { permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                    colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Text("منح صلاحية الكاميرا والميكروفون", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onExitCamera) {
                    Text("العودة إلى الاستوديو", color = CinemaMuted)
                }
            }
        }
        return
    }

    val chosenSize = activeLens?.let { pickSupportedSizeForProfile(it, activeRecProfile) } ?: CameraSizeOption(1920, 1080)
    val chosenFps = activeLens?.let { pickSupportedFpsForProfile(it, activeRecProfile) } ?: 30

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // ===== 1. FULL-BLEED LIVE GPU CAMERA VIEWFINDER =====
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            previewSize = w to h
                            previewSurfaceTexture = st
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                            previewSize = w to h
                            glRenderer.updatePreviewSize(w, h)
                        }
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            previewSurfaceTexture = null
                            liveState = CameraLiveState.PAUSED
                            // STRICT ORDER: close Camera2 FIRST, THEN stop GL renderer so Surface is never abandoned!
                            cameraCtrl.closeCamera()
                            glRenderer.stop()
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val nx = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val ny = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        focusReticle = pos
                        cameraCtrl.triggerTapToFocus(nx, ny)
                    }
                }
        )

        // ===== 2. LIVE VIEWFINDER OVERLAYS (Grid / Thirds / Crosshair / Safe Areas / Horizon / Reticle) =====
        if (hudVisible) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val guideColor = Color.White.copy(alpha = 0.24f)

                if (monitoring.ruleOfThirds) {
                    drawLine(guideColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = 1f)
                    drawLine(guideColor, Offset(2f * w / 3f, 0f), Offset(2f * w / 3f, h), strokeWidth = 1f)
                    drawLine(guideColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = 1f)
                    drawLine(guideColor, Offset(0f, 2f * h / 3f), Offset(w, 2f * h / 3f), strokeWidth = 1f)
                } else if (monitoring.gridLines) {
                    drawLine(guideColor, Offset(w / 2f, 0f), Offset(w / 2f, h), strokeWidth = 1f)
                    drawLine(guideColor, Offset(0f, h / 2f), Offset(w, h / 2f), strokeWidth = 1f)
                }

                if (monitoring.safeAreas) {
                    val mx1 = w * 0.05f; val my1 = h * 0.08f
                    drawRect(Color.White.copy(alpha = 0.28f), Offset(mx1, my1), Size(w - 2 * mx1, h - 2 * my1), style = Stroke(1.2f))
                    val mx2 = w * 0.10f; val my2 = h * 0.14f
                    drawRect(CinemaAccent.copy(alpha = 0.35f), Offset(mx2, my2), Size(w - 2 * mx2, h - 2 * my2), style = Stroke(1f))
                }

                if (monitoring.centerCrosshair) {
                    val cx = w / 2f; val cy = h / 2f
                    drawLine(CinemaAccentBright.copy(alpha = 0.8f), Offset(cx - 16f, cy), Offset(cx + 16f, cy), strokeWidth = 2f)
                    drawLine(CinemaAccentBright.copy(alpha = 0.8f), Offset(cx, cy - 16f), Offset(cx, cy + 16f), strokeWidth = 2f)
                }

                if (monitoring.horizonLevel) {
                    val roll = telemetry.horizonRollDeg
                    val displayRoll = when {
                        abs(roll) < 45f -> roll
                        roll > 45f && roll < 135f -> roll - 90f
                        roll < -45f && roll > -135f -> roll + 90f
                        else -> 0f
                    }
                    val isLevel = abs(displayRoll) <= 1.8f
                    val col = if (isLevel) CinemaSuccess else Color.White.copy(alpha = 0.72f)
                    val cx = w / 2f; val cy = h / 2f
                    rotate(degrees = -displayRoll, pivot = Offset(cx, cy)) {
                        drawLine(col, Offset(cx - 120f, cy), Offset(cx - 32f, cy), strokeWidth = if (isLevel) 3f else 2f, cap = StrokeCap.Round)
                        drawLine(col, Offset(cx + 32f, cy), Offset(cx + 120f, cy), strokeWidth = if (isLevel) 3f else 2f, cap = StrokeCap.Round)
                    }
                }

                focusReticle?.let { p ->
                    drawCircle(CinemaAccentBright, radius = 38f, center = p, style = Stroke(2.5f))
                }
            }
        }

        // Before / After label pill
        if (compareBeforeAfter && hudVisible) {
            Row(
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 104.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Text("بعد (مُلوَّن)", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(GlassDark).padding(horizontal = 8.dp, vertical = 2.dp))
                Text("قبل (الأصل)", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(GlassDark).padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }

        // ===== 3. TOP DARK GLASS TELEMETRY & MODE BAR =====
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xDA06080B), Color.Transparent)))
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { if (!isRecording) onExitCamera() },
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(GlassDark)
                    ) {
                        Icon(Icons.Rounded.ArrowForward, contentDescription = "العودة", tint = CinemaText, modifier = Modifier.size(18.dp))
                    }
                    if (hudVisible) {
                        // Resolution & FPS chip
                        Box(modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(GlassDark).border(1.dp, CinemaBorderStrong, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text("${chosenSize.label} • ${chosenFps} إط", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                        }
                        // Storage & Battery & Thermal
                        Box(modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(GlassDark).padding(horizontal = 7.dp, vertical = 4.dp)) {
                            val battCol = if (telemetry.thermalWarning) CinemaDanger else if (telemetry.batteryPct <= 20) CinemaWarning else CinemaText
                            Text("${"%.1f".format(telemetry.storageFreeGb)}GB • ${telemetry.batteryPct}% • ${"%.0f".format(telemetry.batteryTempC)}°", fontSize = 9.sp, color = battCol)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (hudVisible && sessionClips.isNotEmpty() && !isRecording) {
                        Button(
                            onClick = { vm.importCameraSessionAndCreateFilm() },
                            colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("اصنع فيلمي (${sessionClips.size})", fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                    IconButton(
                        onClick = { hudVisible = !hudVisible },
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(GlassDark)
                    ) {
                        Icon(if (hudVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff, contentDescription = "إخفاء أو إظهار الأدوات", tint = CinemaText, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (hudVisible) {
                // 3 Camera Modes + Live Readout
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        CameraMode.entries.forEach { m ->
                            val sel = cameraMode == m
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) CinemaAccent else GlassDark)
                                    .border(1.dp, if (sel) CinemaAccentBright else CinemaBorder, RoundedCornerShape(8.dp))
                                    .clickable { cameraMode = m }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(m.shortEn, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (sel) Color(0xFF101216) else CinemaText)
                            }
                        }
                    }
                    val shutterStr = if (telemetry.liveShutterNs > 0L) "1/${(1_000_000_000.0 / telemetry.liveShutterNs).toInt().coerceAtLeast(1)}" else "تلقائي"
                    Text(
                        "حساسية ${if (telemetry.liveIso > 0) telemetry.liveIso else "--"} • $shutterStr • ${manualControls.kelvin}K",
                        fontSize = 9.sp,
                        color = CinemaText.copy(alpha = 0.9f),
                        modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(GlassDark).padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }

                // Error banner (Arabic, honest + manual Restart button!)
                statusError?.let { err ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xE03A1215)).border(1.dp, CinemaDanger.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(err, fontSize = 10.sp, color = CinemaText, modifier = Modifier.weight(1f))
                        Text(
                            "إعادة تشغيل",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF101216),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CinemaAccent)
                                .clickable {
                                    recoveryAttempts = 0
                                    statusError = null
                                    liveState = CameraLiveState.STARTING
                                    restartNonce++
                                }
                                .padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                        Icon(Icons.Rounded.Close, contentDescription = "إغلاق التنبيه", tint = CinemaDanger, modifier = Modifier.size(16.dp).clickable { statusError = null })
                    }
                }

                // Smart Shooting Assistant Card (shown in AI mode or when alerts trigger!)
                val sug = aiSuggestion
                if (sug != null && (cameraMode == CameraMode.AI_CINEMATOGRAPHER || sug.alertsAr.isNotEmpty()) && activePanel == CameraDrawerPanel.NONE && !isRecording) {
                    Column(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(GlassElev).border(1.dp, CinemaAccent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("المساعد الذكي: ${sug.sceneHintAr}", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
                            if (cameraMode == CameraMode.AI_CINEMATOGRAPHER) {
                                Text(
                                    "تطبيق الاقتراح",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFF101216),
                                    modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(CinemaAccent).clickable { applyAiSuggestion(sug) }.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (cameraMode == CameraMode.AI_CINEMATOGRAPHER) {
                            Text("${sug.recommendedFilterNameAr} • ${sug.recommendedFps} إط • غالق ${sug.recommendedShutterLabel} • ${sug.recommendedKelvin}K", fontSize = 9.sp, color = CinemaText)
                            Text(sug.rationaleAr, fontSize = 9.sp, color = CinemaMuted)
                        }
                        sug.alertsAr.take(2).forEach { alert ->
                            Text("• $alert", fontSize = 9.sp, color = CinemaWarning)
                        }
                    }
                }
            }
        }

        // ===== 4. SIDE LIVE MONITORING WIDGETS (Audio Meter + Histogram + Waveform) =====
        if (hudVisible && monitoring.audioMeter) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GlassDark)
                    .padding(horizontal = 5.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(modifier = Modifier.width(8.dp).height(90.dp).clip(RoundedCornerShape(99.dp)).background(Color(0xFF1D2430)), contentAlignment = Alignment.BottomCenter) {
                    val fillFrac = ((telemetry.audioDb + 60f) / 60f).coerceIn(0.04f, 1f)
                    val meterColor = if (telemetry.audioDb > -4f) CinemaDanger else if (telemetry.audioDb > -14f) CinemaWarning else CinemaSuccess
                    Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(fillFrac).clip(RoundedCornerShape(99.dp)).background(meterColor))
                }
                Text("${telemetry.audioDb.roundToInt()}", fontSize = 8.sp, color = CinemaText)
            }
        }

        if (hudVisible && activePanel == CameraDrawerPanel.NONE && (monitoring.histogram || monitoring.waveform)) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 252.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (monitoring.histogram) {
                    LiveHistogramWidget(bins = telemetry.histogramBins, clipPct = telemetry.highlightClipPct)
                }
                if (monitoring.waveform) {
                    LiveWaveformWidget(min = telemetry.waveformMin, max = telemetry.waveformMax, avg = telemetry.waveformAvg)
                }
            }
        }

        // ===== 5. BOTTOM DARK GLASS CONTROL DECK + EXPANDABLE DRAWERS =====
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEC06080B))))
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Expandable Pro Panel Drawer
            if (hudVisible && activePanel != CameraDrawerPanel.NONE && !isRecording) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(GlassElev)
                        .border(1.dp, CinemaBorderStrong, RoundedCornerShape(16.dp))
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(activePanel.labelAr, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, color = CinemaAccentBright)
                        Text("إغلاق", fontSize = 11.sp, color = CinemaMuted, modifier = Modifier.clickable { activePanel = CameraDrawerPanel.NONE })
                    }

                    when (activePanel) {
                        CameraDrawerPanel.MANUAL -> ManualControlsDrawer(
                            lens = activeLens,
                            controls = manualControls,
                            imageControls = imageControls,
                            onControlsChange = { manualControls = it },
                            onImageChange = { imageControls = it }
                        )
                        CameraDrawerPanel.FILTERS -> FiltersDrawer(
                            filters = filters,
                            activeFilter = activeFilter,
                            favIds = favFilterIds,
                            lutEnabled = lutEnabled,
                            lutIntensity = lutIntensity,
                            lutMode = lutMode,
                            compareSplit = compareBeforeAfter,
                            onSelectFilter = { activeFilter = it; lutEnabled = true },
                            onToggleFav = { vm.toggleFavoriteCameraFilter(it) },
                            onToggleLut = { lutEnabled = !lutEnabled },
                            onIntensity = { lutIntensity = it },
                            onLutMode = { lutMode = it },
                            onToggleCompare = { compareBeforeAfter = !compareBeforeAfter },
                            onImportCube = { importLutLauncher.launch("*/*") }
                        )
                        CameraDrawerPanel.TOOLS -> MonitoringToolsDrawer(
                            flags = monitoring,
                            onChange = { monitoring = it }
                        )
                        CameraDrawerPanel.PROFILES -> ProfilesDrawer(
                            lens = activeLens,
                            activeRecProfile = activeRecProfile,
                            shootingProfiles = shootingProfiles,
                            activeShootingProfileId = activeShootingProfileId,
                            activeFilterId = activeFilter.id,
                            lutIntensity = lutIntensity,
                            kelvin = manualControls.kelvin,
                            imageControls = imageControls,
                            onSelectRecProfile = { activeRecProfile = it },
                            onApplyShootingProfile = { prof ->
                                activeShootingProfileId = prof.id
                                activeFilter = filters.firstOrNull { it.id == prof.filterId } ?: activeFilter
                                lutEnabled = true
                                lutIntensity = prof.lutIntensity
                                activeRecProfile = CameraRecordingProfile.entries.firstOrNull { it.id == prof.recordingProfileId } ?: activeRecProfile
                                imageControls = prof.imageControls
                                manualControls = manualControls.copy(kelvin = prof.kelvin)
                            },
                            onSaveProfileEdits = { prof ->
                                vm.saveCameraShootingProfile(
                                    prof.copy(
                                        filterId = activeFilter.id,
                                        lutIntensity = lutIntensity,
                                        recordingProfileId = activeRecProfile.id,
                                        kelvin = manualControls.kelvin,
                                        imageControls = imageControls
                                    )
                                )
                            }
                        )
                        CameraDrawerPanel.SESSION -> SessionClipsDrawer(
                            clips = sessionClips,
                            onRemove = { vm.removeCameraSessionClip(it) },
                            onCreateFilm = {
                                activePanel = CameraDrawerPanel.NONE
                                vm.importCameraSessionAndCreateFilm()
                            }
                        )
                        CameraDrawerPanel.NONE -> Unit
                    }
                }
            }

            if (hudVisible) {
                // Lens selector row (ONLY real lenses discovered on device!) + Quick Torch + Before/After
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(discoveredLenses, key = { it.cameraId }) { lens ->
                            val sel = activeLens?.cameraId == lens.cameraId
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (sel) CinemaAccent else GlassDark)
                                    .clickable(enabled = !isRecording) { activeLens = lens }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(lens.category.badge, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (sel) Color(0xFF101216) else CinemaText)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (activeLens?.supportsFlash == true) {
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(if (manualControls.torchEnabled) CinemaAccent else GlassDark).clickable {
                                    manualControls = manualControls.copy(torchEnabled = !manualControls.torchEnabled)
                                }.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(Icons.Rounded.FlashlightOn, contentDescription = "إضاءة", tint = if (manualControls.torchEnabled) Color.Black else CinemaText, modifier = Modifier.size(15.dp))
                            }
                        }
                        Box(
                            modifier = Modifier.clip(RoundedCornerShape(99.dp)).background(if (compareBeforeAfter) CinemaAccent else GlassDark).clickable {
                                compareBeforeAfter = !compareBeforeAfter
                            }.padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text("مقارنة", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = if (compareBeforeAfter) Color.Black else CinemaText)
                        }
                    }
                }

                // 5 Compact Arabic Drawer Buttons
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val tabs = listOf(
                        CameraDrawerPanel.MANUAL,
                        CameraDrawerPanel.FILTERS,
                        CameraDrawerPanel.TOOLS,
                        CameraDrawerPanel.PROFILES,
                        CameraDrawerPanel.SESSION
                    )
                    items(tabs) { p ->
                        val sel = activePanel == p
                        val label = if (p == CameraDrawerPanel.SESSION && sessionClips.isNotEmpty()) "${p.labelAr} (${sessionClips.size})" else p.labelAr
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (sel) CinemaAccentDim else GlassDark)
                                .border(1.dp, if (sel) CinemaAccent else CinemaBorder, RoundedCornerShape(10.dp))
                                .clickable(enabled = !isRecording) {
                                    activePanel = if (activePanel == p) CameraDrawerPanel.NONE else p
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) CinemaAccentBright else CinemaText)
                        }
                    }
                }
            }

            // Record Shutter Row
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Active LUT indicator pill
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start
                ) {
                    val modeTag = when (lutMode) {
                        CameraLutMode.PREVIEW_ONLY -> "معاينة فقط"
                        CameraLutMode.RECORD_WITH_LUT -> "مدمج GPU"
                        CameraLutMode.ORIGINAL_PLUS_METADATA -> "أصل+بيانات"
                    }
                    Text(if (lutEnabled) activeFilter.nameAr else "بدون فلتر", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(modeTag, fontSize = 9.sp, color = CinemaMuted)
                }

                // Pro Cinema Record Button (STRICTLY gated on REAL live frame streaming!)
                val canStartRec = liveState == CameraLiveState.LIVE
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(3.dp, if (isRecording) CinemaDanger else if (canStartRec) Color.White else Color.White.copy(alpha = 0.35f), CircleShape)
                        .clickable(enabled = isRecording || canStartRec) { toggleRecord() },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isRecording) 30.dp else 56.dp)
                            .clip(if (isRecording) RoundedCornerShape(8.dp) else CircleShape)
                            .background(if (isRecording || canStartRec) CinemaDanger else CinemaDanger.copy(alpha = 0.35f))
                    )
                }

                // Recording timer / Session count + HONEST real live health status!
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End
                ) {
                    val mm = (recElapsedSec / 60).toString().padStart(2, '0')
                    val ss = (recElapsedSec % 60).toString().padStart(2, '0')
                    Text(
                        if (isRecording) "● $mm:$ss" else "${sessionClips.size} لقطات",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (isRecording) CinemaDanger else CinemaText
                    )
                    val (statusText, statusColor) = when {
                        isRecording -> "جارٍ التسجيل..." to CinemaDanger
                        liveState == CameraLiveState.LIVE -> "مباشر ✓" to CinemaSuccess
                        liveState == CameraLiveState.STARTING || liveState == CameraLiveState.RECOVERING -> liveState.labelAr to CinemaWarning
                        liveState == CameraLiveState.STALLED || liveState == CameraLiveState.ERROR -> liveState.labelAr to CinemaDanger
                        else -> liveState.labelAr to CinemaMuted
                    }
                    Text(statusText, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = statusColor)
                }
            }
        }
    }
}

@Composable
private fun LiveHistogramWidget(bins: List<Float>, clipPct: Int) {
    Column(
        modifier = Modifier.width(116.dp).clip(RoundedCornerShape(8.dp)).background(GlassDark).border(1.dp, CinemaBorder, RoundedCornerShape(8.dp)).padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("الهيستوغرام", fontSize = 7.sp, color = CinemaMuted)
            Text(if (clipPct >= 10) "سطوع $clipPct%" else "", fontSize = 7.sp, color = CinemaWarning)
        }
        Canvas(modifier = Modifier.fillMaxWidth().height(36.dp)) {
            if (bins.isEmpty()) return@Canvas
            val bw = size.width / bins.size
            val path = Path().apply {
                moveTo(0f, size.height)
                bins.forEachIndexed { i, v ->
                    lineTo(i * bw + bw / 2f, size.height * (1f - v.coerceIn(0f, 1f)))
                }
                lineTo(size.width, size.height)
                close()
            }
            drawPath(path, color = CinemaAccentBright.copy(alpha = 0.65f))
        }
    }
}

@Composable
private fun LiveWaveformWidget(min: List<Float>, max: List<Float>, avg: List<Float>) {
    Column(
        modifier = Modifier.width(116.dp).clip(RoundedCornerShape(8.dp)).background(GlassDark).border(1.dp, CinemaBorder, RoundedCornerShape(8.dp)).padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text("موجة الإضاءة", fontSize = 7.sp, color = CinemaMuted)
        Canvas(modifier = Modifier.fillMaxWidth().height(36.dp)) {
            val n = minOf(min.size, max.size, avg.size)
            if (n <= 0) return@Canvas
            val step = size.width / n
            for (i in 0 until n) {
                val x = i * step + step / 2f
                val yTop = size.height * (1f - max[i].coerceIn(0f, 1f))
                val yBot = size.height * (1f - min[i].coerceIn(0f, 1f))
                val yMid = size.height * (1f - avg[i].coerceIn(0f, 1f))
                drawLine(CinemaSuccess.copy(alpha = 0.45f), Offset(x, yTop), Offset(x, yBot), strokeWidth = 2f)
                drawCircle(CinemaAccentBright, radius = 1.4f, center = Offset(x, yMid))
            }
        }
    }
}

@Composable
private fun ManualControlsDrawer(
    lens: CameraLensInfo?,
    controls: CameraManualControls,
    imageControls: CameraImageControls,
    onControlsChange: (CameraManualControls) -> Unit,
    onImageChange: (CameraImageControls) -> Unit
) {
    if (lens == null) {
        Text("جارٍ قراءة إمكانات كاميرا الهاتف...", fontSize = 11.sp, color = CinemaMuted)
        return
    }
    // Real hardware capability badges (android/camera-samples best practices!)
    val capsList = buildList {
        add(lens.hardwareLevelLabel)
        if (lens.supportsOis) add("تثبيت بصري")
        if (lens.supportsEis) add("تثبيت إلكتروني")
        if (lens.supportsHdr10Bit) add("HDR 10-bit")
    }
    Text("قدرات العتاد الفعلية: ${capsList.joinToString(" • ")}", fontSize = 9.sp, color = CinemaAccentBright)

    // Exposure / ISO / Shutter + Real Stabilization Toggle
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = controls.isoAuto, onClick = { onControlsChange(controls.copy(isoAuto = !controls.isoAuto)) }, label = { Text("حساسية تلقائية", fontSize = 10.sp) })
        if (lens.supportsAeLock) {
            FilterChip(selected = controls.aeLock, onClick = { onControlsChange(controls.copy(aeLock = !controls.aeLock)) }, label = { Text("قفل التعريض", fontSize = 10.sp) })
        }
        if (lens.supportsOis || lens.supportsEis) {
            FilterChip(
                selected = controls.stabilizationEnabled,
                onClick = { onControlsChange(controls.copy(stabilizationEnabled = !controls.stabilizationEnabled)) },
                label = { Text("تثبيت الفيديو", fontSize = 10.sp) }
            )
        }
    }
    if (lens.supportsManualSensor) {
        if (!controls.isoAuto) {
            LabeledSlider("الحساسية (ISO)", "${controls.iso}", controls.iso.toFloat(), lens.isoMin.toFloat()..lens.isoMax.toFloat()) {
                onControlsChange(controls.copy(iso = it.roundToInt()))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = controls.shutterAuto, onClick = { onControlsChange(controls.copy(shutterAuto = !controls.shutterAuto)) }, label = { Text("غالق تلقائي", fontSize = 10.sp) })
        }
        if (!controls.shutterAuto) {
            val denoms = listOf(24, 30, 48, 50, 60, 100, 120, 250, 500, 1000)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(denoms) { d ->
                    val ns = (1_000_000_000L / d).coerceIn(lens.exposureTimeMinNs, lens.exposureTimeMaxNs)
                    val sel = abs(controls.shutterSpeedNs - ns) < 1_000_000L
                    FilterChip(selected = sel, onClick = { onControlsChange(controls.copy(shutterSpeedNs = ns)) }, label = { Text("1/$d ث", fontSize = 10.sp) })
                }
            }
        }
    } else {
        Text("الحساسية والغالق اليدوي غير مدعومين على هذه العدسة (يتاح تعويض التعريض).", fontSize = 9.sp, color = CinemaWarning)
    }

    if (lens.supportsExposureComp) {
        LabeledSlider("تعويض التعريض (EV)", "${if (controls.exposureCompIndex > 0) "+" else ""}${controls.exposureCompIndex}", controls.exposureCompIndex.toFloat(), lens.aeCompMin.toFloat()..lens.aeCompMax.toFloat()) {
            onControlsChange(controls.copy(exposureCompIndex = it.roundToInt()))
        }
    }

    // Focus
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = controls.focusMode == CameraFocusMode.AUTO, onClick = { onControlsChange(controls.copy(focusMode = CameraFocusMode.AUTO)) }, label = { Text("تركيز تلقائي", fontSize = 10.sp) })
        if (lens.supportsManualFocus) {
            FilterChip(selected = controls.focusMode == CameraFocusMode.MANUAL, onClick = { onControlsChange(controls.copy(focusMode = CameraFocusMode.MANUAL)) }, label = { Text("تركيز يدوي", fontSize = 10.sp) })
        }
        FilterChip(selected = controls.focusMode == CameraFocusMode.LOCKED, onClick = { onControlsChange(controls.copy(focusMode = CameraFocusMode.LOCKED)) }, label = { Text("قفل التركيز", fontSize = 10.sp) })
    }
    if (lens.supportsManualFocus && controls.focusMode == CameraFocusMode.MANUAL) {
        LabeledSlider("مسافة التركيز", "${(controls.focusDistanceNorm * 100).toInt()}%", controls.focusDistanceNorm, 0f..1f) {
            onControlsChange(controls.copy(focusDistanceNorm = it))
        }
    }

    // White Balance
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(selected = controls.wbMode == CameraWbMode.AUTO, onClick = { onControlsChange(controls.copy(wbMode = CameraWbMode.AUTO)) }, label = { Text("توازن تلقائي", fontSize = 10.sp) })
        if (lens.supportsManualWbGains) {
            FilterChip(selected = controls.wbMode == CameraWbMode.MANUAL, onClick = { onControlsChange(controls.copy(wbMode = CameraWbMode.MANUAL)) }, label = { Text("كلفن يدوي", fontSize = 10.sp) })
        }
        if (lens.supportsAwbLock) {
            FilterChip(selected = controls.wbMode == CameraWbMode.LOCKED, onClick = { onControlsChange(controls.copy(wbMode = CameraWbMode.LOCKED)) }, label = { Text("قفل التوازن", fontSize = 10.sp) })
        }
    }
    if (lens.supportsManualWbGains && controls.wbMode == CameraWbMode.MANUAL) {
        LabeledSlider("حرارة الكلفن", "${controls.kelvin}K", controls.kelvin.toFloat(), 2500f..8500f) {
            onControlsChange(controls.copy(kelvin = it.roundToInt()))
        }
        LabeledSlider("الدرجة اللونية (Tint)", "${(controls.wbTint * 100).toInt()}", controls.wbTint, -1f..1f) {
            onControlsChange(controls.copy(wbTint = it))
        }
    }

    // Zoom
    LabeledSlider("التقريب", "${"%.1f".format(controls.zoomRatio)}×", controls.zoomRatio, lens.minZoom..lens.maxZoom) {
        onControlsChange(controls.copy(zoomRatio = it))
    }

    // 10 GPU Image Controls (including gpuimage-plus MIT cubic shadow/highlight, dehaze & bilateral denoise!)
    HorizontalDivider(color = CinemaBorder)
    Text("ضبط الصورة السينمائية (مباشر على GPU)", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
    LabeledSlider("التعريض", "${(imageControls.exposure * 100).toInt()}", imageControls.exposure, -1f..1f) { onImageChange(imageControls.copy(exposure = it)) }
    LabeledSlider("التباين", "${(imageControls.contrast * 100).toInt()}", imageControls.contrast, -0.5f..0.5f) { onImageChange(imageControls.copy(contrast = it)) }
    LabeledSlider("التشبع", "${(imageControls.saturation * 100).toInt()}", imageControls.saturation, -0.8f..0.8f) { onImageChange(imageControls.copy(saturation = it)) }
    LabeledSlider("الحدة", "${(imageControls.sharpness * 100).toInt()}%", imageControls.sharpness, 0f..1f) { onImageChange(imageControls.copy(sharpness = it)) }
    LabeledSlider("الإضاءات العالية", "${(imageControls.highlights * 100).toInt()}", imageControls.highlights, -0.5f..0.5f) { onImageChange(imageControls.copy(highlights = it)) }
    LabeledSlider("الظلال", "${(imageControls.shadows * 100).toInt()}", imageControls.shadows, -0.5f..0.5f) { onImageChange(imageControls.copy(shadows = it)) }
    LabeledSlider("الحرارة", "${(imageControls.temperature * 100).toInt()}", imageControls.temperature, -0.5f..0.5f) { onImageChange(imageControls.copy(temperature = it)) }
    LabeledSlider("الدرجة اللونية", "${(imageControls.tint * 100).toInt()}", imageControls.tint, -0.5f..0.5f) { onImageChange(imageControls.copy(tint = it)) }
    LabeledSlider("إزالة الضباب", "${(imageControls.dehaze * 100).toInt()}%", imageControls.dehaze, 0f..0.45f) { onImageChange(imageControls.copy(dehaze = it)) }
    LabeledSlider("تنعيم ضوضاء الليل", "${(imageControls.denoise * 100).toInt()}%", imageControls.denoise, 0f..0.80f) { onImageChange(imageControls.copy(denoise = it)) }
}

@Composable
private fun FiltersDrawer(
    filters: List<CameraFilterPreset>,
    activeFilter: CameraFilterPreset,
    favIds: Set<String>,
    lutEnabled: Boolean,
    lutIntensity: Float,
    lutMode: CameraLutMode,
    compareSplit: Boolean,
    onSelectFilter: (CameraFilterPreset) -> Unit,
    onToggleFav: (String) -> Unit,
    onToggleLut: () -> Unit,
    onIntensity: (Float) -> Unit,
    onLutMode: (CameraLutMode) -> Unit,
    onToggleCompare: () -> Unit,
    onImportCube: () -> Unit
) {
    // 3 Color Recording Modes
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(CameraLutMode.entries) { m ->
            FilterChip(
                selected = lutMode == m,
                onClick = { onLutMode(m) },
                label = { Text(m.labelAr, fontSize = 10.sp) }
            )
        }
    }
    Text(lutMode.descAr, fontSize = 9.sp, color = CinemaMuted)

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = lutEnabled, onClick = onToggleLut, label = { Text(if (lutEnabled) "الفلتر: مفعّل" else "الفلتر: متوقف", fontSize = 10.sp) })
        FilterChip(selected = compareSplit, onClick = onToggleCompare, label = { Text("مقارنة قبل/بعد", fontSize = 10.sp) })
        OutlinedButton(onClick = onImportCube, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp), modifier = Modifier.height(30.dp)) {
            Text("استيراد ملف لون", fontSize = 10.sp, color = CinemaAccentBright)
        }
    }

    LabeledSlider("شدة الفلتر", "${(lutIntensity * 100).toInt()}%", lutIntensity, 0f..1f, onValueChange = onIntensity)

    // 20 Real .cube Filters Carousel
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val sorted = filters.sortedByDescending { favIds.contains(it.id) }
        items(sorted, key = { it.id }) { f ->
            val sel = activeFilter.id == f.id && lutEnabled
            val isFav = favIds.contains(f.id)
            Column(
                modifier = Modifier
                    .width(96.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) CinemaAccentDim else CinemaSurface)
                    .border(1.dp, if (sel) CinemaAccentBright else CinemaBorder, RoundedCornerShape(10.dp))
                    .clickable { onSelectFilter(f) }
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Brush.horizontalGradient(f.swatchColors.map { Color(it) }))
                ) {
                    Icon(
                        if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "مفضلة",
                        tint = if (isFav) CinemaDanger else Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(14.dp).align(Alignment.TopStart).padding(2.dp).clickable { onToggleFav(f.id) }
                    )
                }
                Text(f.nameAr, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (sel) CinemaAccentBright else CinemaText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(f.categoryAr, fontSize = 8.sp, color = CinemaMuted, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonitoringToolsDrawer(
    flags: CameraMonitoringFlags,
    onChange: (CameraMonitoringFlags) -> Unit
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FilterChip(selected = flags.histogram, onClick = { onChange(flags.copy(histogram = !flags.histogram)) }, label = { Text("الهيستوغرام", fontSize = 10.sp) })
        FilterChip(selected = flags.waveform, onClick = { onChange(flags.copy(waveform = !flags.waveform)) }, label = { Text("موجة الإضاءة", fontSize = 10.sp) })
        FilterChip(selected = flags.zebraExposure, onClick = { onChange(flags.copy(zebraExposure = !flags.zebraExposure)) }, label = { Text("خطوط الزيبرا", fontSize = 10.sp) })
        FilterChip(selected = flags.falseColor, onClick = { onChange(flags.copy(falseColor = !flags.falseColor)) }, label = { Text("الألوان الكاذبة", fontSize = 10.sp) })
        FilterChip(selected = flags.focusPeaking, onClick = { onChange(flags.copy(focusPeaking = !flags.focusPeaking)) }, label = { Text("تحديد التركيز", fontSize = 10.sp) })
        FilterChip(selected = flags.gridLines, onClick = { onChange(flags.copy(gridLines = !flags.gridLines)) }, label = { Text("الشبكة", fontSize = 10.sp) })
        FilterChip(selected = flags.ruleOfThirds, onClick = { onChange(flags.copy(ruleOfThirds = !flags.ruleOfThirds)) }, label = { Text("قاعدة الأثلاث", fontSize = 10.sp) })
        FilterChip(selected = flags.centerCrosshair, onClick = { onChange(flags.copy(centerCrosshair = !flags.centerCrosshair)) }, label = { Text("علامة المنتصف", fontSize = 10.sp) })
        FilterChip(selected = flags.safeAreas, onClick = { onChange(flags.copy(safeAreas = !flags.safeAreas)) }, label = { Text("مناطق الأمان", fontSize = 10.sp) })
        FilterChip(selected = flags.audioMeter, onClick = { onChange(flags.copy(audioMeter = !flags.audioMeter)) }, label = { Text("مقياس الصوت", fontSize = 10.sp) })
        FilterChip(selected = flags.horizonLevel, onClick = { onChange(flags.copy(horizonLevel = !flags.horizonLevel)) }, label = { Text("مستوى الأفق", fontSize = 10.sp) })
    }
}

@Composable
private fun ProfilesDrawer(
    lens: CameraLensInfo?,
    activeRecProfile: CameraRecordingProfile,
    shootingProfiles: List<CinemaShootingProfile>,
    activeShootingProfileId: String,
    activeFilterId: String,
    lutIntensity: Float,
    kelvin: Int,
    imageControls: CameraImageControls,
    onSelectRecProfile: (CameraRecordingProfile) -> Unit,
    onApplyShootingProfile: (CinemaShootingProfile) -> Unit,
    onSaveProfileEdits: (CinemaShootingProfile) -> Unit
) {
    Text("ملفات إعدادات التسجيل (حسب دعم هاتفك):", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(CameraRecordingProfile.entries) { rp ->
            val supported = when (rp) {
                CameraRecordingProfile.RES_4K -> lens?.supports4K == true
                CameraRecordingProfile.SLOW_MO_120 -> lens?.highSpeed120Supported == true
                CameraRecordingProfile.SMOOTH_60 -> lens?.supports60Fps == true
                else -> true
            }
            FilterChip(
                selected = activeRecProfile == rp,
                enabled = supported,
                onClick = { onSelectRecProfile(rp) },
                label = { Text(if (supported) rp.labelAr else "${rp.labelAr} (غير مدعوم)", fontSize = 9.sp) }
            )
        }
    }
    Text(activeRecProfile.descAr, fontSize = 9.sp, color = CinemaMuted)

    HorizontalDivider(color = CinemaBorder)
    Text("ملفات التصوير السينمائي الخاصة بي:", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaAccentBright)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        shootingProfiles.forEach { sp ->
            val sel = sp.id == activeShootingProfileId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) CinemaAccentDim else CinemaSurface)
                    .border(1.dp, if (sel) CinemaAccent else CinemaBorder, RoundedCornerShape(10.dp))
                    .clickable { onApplyShootingProfile(sp) }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(sp.nameAr, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (sel) CinemaAccentBright else CinemaText)
                    Text(sp.descAr, fontSize = 9.sp, color = CinemaMuted)
                }
                if (sel) {
                    Text(
                        "حفظ تعديلاتي",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF101216),
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(CinemaAccent).clickable { onSaveProfileEdits(sp) }.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionClipsDrawer(
    clips: List<CameraSessionClip>,
    onRemove: (String) -> Unit,
    onCreateFilm: () -> Unit
) {
    if (clips.isEmpty()) {
        Text("لم تصوّر أي لقطة في هذه الجلسة بعد. صوّر لقطاتك ثم اضغط «اصنع فيلمي السينمائي» ليقوم المخرج الذكي بتحليلها ودمجها تلقائيًا.", fontSize = 11.sp, color = CinemaMuted)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        clips.forEachIndexed { i, sc ->
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CinemaSurface).padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("#${i + 1} • ${sc.displayName} (${"%.1f".format(sc.durationMs / 1000f)} ث)", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CinemaText)
                    Text(sc.metadata.summaryAr, fontSize = 8.sp, color = CinemaMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onRemove(sc.uriString) }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = "حذف", tint = CinemaDanger, modifier = Modifier.size(16.dp))
                }
            }
        }
        Button(
            onClick = onCreateFilm,
            colors = ButtonDefaults.buttonColors(containerColor = CinemaAccent, contentColor = Color(0xFF101216)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(42.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text("اصنع فيلمي السينمائي (${clips.size} لقطات)", fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
        }
    }
}

private fun pickSupportedSizeForProfile(lens: CameraLensInfo, profile: CameraRecordingProfile): CameraSizeOption {
    val sizes = lens.supportedVideoSizes
    if (sizes.isEmpty()) return CameraSizeOption(1920, 1080)
    if (profile == CameraRecordingProfile.RES_4K) {
        sizes.firstOrNull { maxOf(it.width, it.height) >= 3600 }?.let { return it }
    }
    sizes.firstOrNull { maxOf(it.width, it.height) in 1800..2200 }?.let { return it }
    return sizes.first()
}

private fun pickSupportedFpsForProfile(lens: CameraLensInfo, profile: CameraRecordingProfile): Int {
    val supported = lens.supportedFps
    if (supported.contains(profile.targetFps)) return profile.targetFps
    return supported.minByOrNull { abs(it - profile.targetFps) } ?: 30
}
