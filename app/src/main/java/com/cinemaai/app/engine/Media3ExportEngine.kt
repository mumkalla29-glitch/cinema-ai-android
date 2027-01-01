package com.cinemaai.app.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult as M3ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.cinemaai.app.model.*
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * CINEMA AI v3.0 Hardware-Accelerated Media3 Transformer Studio Export Engine.
 * - Independent audio tracks: Original (with Wind HPF + Speech Clarity + Soft Limiter) + Music (with Ducking) + SFX
 * - Custom GPU OpenGL shader with 15 film looks, optional .cube 3D LUT atlas, real transitions, face-safe motion
 * - Real Arabic RTL intro/outro titles and photographer watermark burned onto exported video
 * - Fast Proxy Preview export mode (480p) so user can inspect the full edited cut rapidly!
 * - Saves final H.264/AAC MP4 directly into Movies/CinemaAI on the phone Gallery
 */
@OptIn(UnstableApi::class)
class Media3ExportEngine(private val context: Context) {

    suspend fun exportVideo(
        clips: List<ClipItem>,
        plan: EditPlan,
        proxyMode: Boolean = false,
        onProgress: (percent: Int, messageAr: String) -> Unit
    ): ExportResult {
        val tempOutDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val prefix = if (proxyMode) "CINEMA_AI_PREVIEW_" else "CINEMA_AI_${plan.versionPreset.id.uppercase()}_"
        val fileName = "$prefix$stamp.mp4"
        val tempOutFile = File(tempOutDir, fileName)
        if (tempOutFile.exists()) tempOutFile.delete()

        // Scale down dimensions for blazing-fast Proxy Preview
        val outW = if (proxyMode) ((plan.targetWidth * 480) / maxOf(plan.targetWidth, plan.targetHeight)).coerceAtLeast(2).let { (it / 2) * 2 } else plan.targetWidth
        val outH = if (proxyMode) ((plan.targetHeight * 480) / maxOf(plan.targetWidth, plan.targetHeight)).coerceAtLeast(2).let { (it / 2) * 2 } else plan.targetHeight

        // V9.0 FIX #1: ALWAYS load a real 3D .cube LUT for color grading (custom OR matching bundled asset LUT!)
        val effectiveLutRef: String? = when {
            !plan.lutPath.isNullOrBlank() -> plan.lutPath
            !plan.lutRefUsed.isNullOrBlank() -> plan.lutRefUsed
            plan.style != CinematicStyle.CLEAN_NATURAL -> LutLibraryEngine.defaultAssetLutRefForStyle(plan.style)
            else -> LutLibraryEngine.defaultAssetLutRefForStyle(CinematicStyle.CLEAN_NATURAL)
        }
        val lutBitmap: Bitmap? = if (!effectiveLutRef.isNullOrBlank()) {
            LutLibraryEngine.parseLutFromRef(context, effectiveLutRef)?.atlasBitmap
        } else null

        // V9.0 FIX #2: Materialize bundled res/raw music to a real cache File so Media3 Transformer extracts reliably!
        val musicUri = resolveMusicUri(plan)
        if(plan.musicTrack!=BuiltinMusicTrack.NONE && plan.musicVolume>.02f) require(musicUri!=null){"الموسيقى غير متوفرة؛ اختر ملفًا صالحًا."}
        val hasMusic = musicUri != null && plan.musicVolume > 0.02f
        val totalMs = plan.totalDurationMs.coerceAtLeast(1000L)

        // V9.0 FIX #3: Determine if ANY clip in sequences[0] actually keeps dialogue audio!
        // If ALL clips are auto-muted (most music-driven edits!), removeAudio=true cleanly across sequences[0]
        // so ZERO phone ambient noise can leak into the exported MP4!
        val anyKeptOriginalAudio = plan.keepOriginalAudio && plan.clips.any { d ->
            val clip = clips.firstOrNull { it.id == d.clipId }
            clip?.hasAudio == true && !d.originalAudioMuted && d.originalAudioGain > 0.02f
        }

        // Measure raw input average brightness & saturation BEFORE export for honest on-device proof!
        val inspector = com.cinemaai.app.data.LocalMediaInspector(context)
        val (rawAvgLuma, rawAvgSat) = measureClipsAvgLumaSat(inspector, clips, plan.clips)

        // Pre-render RTL Arabic intro/outro/watermark overlays
        val introOverlayBmp = if (plan.titleOverlay.enabled) {
            TitleBitmapRenderer.buildForPreview(plan.titleOverlay, outW, outH, isOutro = false)
        } else null
        val outroOverlayBmp = if (plan.titleOverlay.enabled && plan.titleOverlay.outroText.isNotBlank()) {
            TitleBitmapRenderer.buildForPreview(plan.titleOverlay, outW, outH, isOutro = true)
        } else null
        val watermarkOnlyBmp = if (plan.titleOverlay.enabled && plan.titleOverlay.watermarkText.isNotBlank()) {
            TitleBitmapRenderer.renderOverlayBitmap(outW, outH, "", "", plan.titleOverlay.watermarkText, showCenteredCard = false)
        } else null

        val auditLines = mutableListOf<String>()
        auditLines.add("=== CINEMA AI V9.0 RENDER AUDIT LOG ===")
        auditLines.add("EDL: #${plan.edlHash} | النمط: ${plan.productionMode.labelAr} | الطابع: ${plan.style.labelAr}")
        auditLines.add("ملف 3D LUT المطبَّق: ${effectiveLutRef ?: "fallback GLSL"} (${if (lutBitmap != null) "تم تحميل الأطلس ✓" else "لم يُحمَّل — GLSL split-tone"})")
        auditLines.add("الدقة: ${outW}×${outH} | FPS المستهدف: ${plan.targetFps} | المدة المتوقعة: ${totalMs}ms")

        var mutedCount = 0
        var keptDialogueCount = 0

        val stabilization = if(plan.enableStabilizeHint) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            plan.clips.map { d ->
                val clip=clips.firstOrNull{it.id==d.clipId}
                val span=d.trimEndMs-d.trimStartMs
                if(clip==null||span<900L)emptyList()
                else {
                    val count=(span/110L).toInt().coerceIn(8,40)
                    val frames=inspector.sampleFramesForAnalysis(Uri.parse(clip.uriString),span,count,128,d.trimStartMs)
                    try {
                        val gray=frames.map{f->
                            val small=Bitmap.createScaledBitmap(f.bitmap,64,64,true)
                            val pixels=IntArray(4096);small.getPixels(pixels,0,64,0,0,64,64)
                            if(small!==f.bitmap)small.recycle()
                            TranslationStabilizer.GrayFrame(pixels.map{c->(android.graphics.Color.red(c)*77+android.graphics.Color.green(c)*150+android.graphics.Color.blue(c)*29) shr 8}.toIntArray(),64,64)
                        }
                        if(frames.size!=count)emptyList() else OpenCvStabilizer.smooth(gray).map{c->c.copy(position=SpeedRampMath.outputFraction((c.position*(count-1)+.5f)/count,d.speedRamp))}
                    }finally{frames.forEach{it.bitmap.recycle()}}
                }
            }
        } else List(plan.clips.size){emptyList<TranslationStabilizer.Correction>()}
        val videoItems = plan.clips.mapIndexed { idx, decision ->
            val clip = clips.firstOrNull { it.id == decision.clipId } ?: error("مصدر اللقطة غير موجود؛ أعد تحليل المشروع.")
            val clipUri = Uri.parse(clip.uriString)
            val isFirst = idx == 0
            val isLast = idx == plan.clips.lastIndex

            val mediaItem = MediaItem.Builder()
                .setUri(clipUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(decision.trimStartMs)
                        .setEndPositionMs(decision.trimEndMs)
                        .build()
                )
                .build()

            val videoEffects = mutableListOf<Effect>()
            videoEffects.add(
                Presentation.createForWidthAndHeight(
                    outW,
                    outH,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            )

            val shouldMuteThisClip = !anyKeptOriginalAudio || !clip.hasAudio || decision.originalAudioMuted || decision.originalAudioGain <= 0.02f
            if (shouldMuteThisClip) mutedCount++ else keptDialogueCount++

            val audioProcessors = mutableListOf<AudioProcessor>()
            val speed = decision.speed.coerceIn(0.5f, 2.0f)
            if (decision.speedRamp.isNotEmpty()) {
                val values=decision.speedRamp
                val spanUs=((decision.trimEndMs-decision.trimStartMs)*1000L).coerceAtLeast(values.size.toLong())
                val provider=object:SpeedProvider{
                    override fun getSpeed(timeUs:Long)=values[((timeUs.coerceAtLeast(0L)*values.size)/spanUs).toInt().coerceIn(0,values.lastIndex)]
                    override fun getNextSpeedChangeTimeUs(timeUs:Long):Long{
                        for(i in 1 until values.size){val boundary=(spanUs*i+values.size-1)/values.size;if(boundary>timeUs)return boundary}
                        return C.TIME_UNSET
                    }
                }
                videoEffects.add(SpeedChangeEffect(provider))
                if(anyKeptOriginalAudio && clip.hasAudio) audioProcessors.add(SpeedChangingAudioProcessor(provider))
            } else if (kotlin.math.abs(speed - 1.0f) >= 0.001f) {
                videoEffects.add(SpeedChangeEffect(speed))
                if (anyKeptOriginalAudio && clip.hasAudio) {
                    audioProcessors.add(SonicAudioProcessor().apply { setSpeed(speed) })
                }
            }

            if (clip.fps * maxOf(speed, decision.speedRamp.maxOrNull() ?: speed) > plan.targetFps + 0.5f) {
                videoEffects.add(FrameDropEffect.createDefaultFrameDropEffect(plan.targetFps.toFloat()))
            }
            val shotOverlay = when {
                isFirst && introOverlayBmp != null -> introOverlayBmp
                isLast && outroOverlayBmp != null -> outroOverlayBmp
                watermarkOnlyBmp != null -> watermarkOnlyBmp
                else -> null
            }
            val isWmOnly = shotOverlay === watermarkOnlyBmp && shotOverlay != null

            // V12.0 Camera-to-Export Color Parity:
            // - RECORD_WITH_LUT clips already have their 3D .cube LUT baked by GPU: apply only gentle unification (22%)!
            // - ORIGINAL_PLUS_METADATA clips keep lossless pixels and apply their captured LUT cleanly if present.
            val camMeta = clip.cameraMeta
            val cameraLutBaked = camMeta != null && camMeta.lutEnabled && camMeta.lutMode == com.cinemaai.app.model.CameraLutMode.RECORD_WITH_LUT
            val effectiveClipLutStrength = if (cameraLutBaked) (decision.lutStrength * 0.22f).coerceIn(0f, 0.25f) else decision.lutStrength
            val clipLutBitmap = if (
                camMeta != null &&
                camMeta.lutEnabled &&
                camMeta.lutMode == com.cinemaai.app.model.CameraLutMode.ORIGINAL_PLUS_METADATA &&
                camMeta.lutRef.isNotBlank() &&
                effectiveLutRef.isNullOrBlank()
            ) {
                com.cinemaai.app.engine.LutLibraryEngine.parseLutFromRef(context, camMeta.lutRef)?.atlasBitmap ?: lutBitmap
            } else {
                lutBitmap
            }
            if (camMeta != null) {
                auditLines.add("  ↳ بيانات الكاميرا لمقطع #${decision.userOrder}: ${camMeta.summaryAr}")
            }

            videoEffects.add(
                CinematicShaderEffect(
                    style = CinematicStyle.fromId(decision.styleId),
                    durationUs = decision.effectiveDurationMs * 1000L,
                    exposureOffset = decision.exposureOffset,
                    whiteBalanceTemp = decision.whiteBalanceTemp,
                    zoomStart = decision.zoomStart,
                    zoomEnd = decision.zoomEnd,
                    focusX = decision.focusX,
                    focusY = decision.focusY,
                    panX = decision.panX,
                    panY = decision.panY,
                    fadeInUs = decision.fadeInMs * 1000L,
                    fadeOutUs = decision.fadeOutMs * 1000L,
                    flashInUs = decision.flashInMs * 1000L,
                    transitionKind = decision.transitionKind,
                    transitionDurationUs = decision.transitionDurationMs * 1000L,
                    lutStrength = effectiveClipLutStrength,
                    protectSkinTones = decision.protectSkinTones,
                    sharpenStrength = decision.sharpenStrength,
                    denoiseStrength = decision.denoiseStrength,
                    stabilization = stabilization[idx],
                    enableFilmLook = plan.enableFilmLook,
                    enableCinemaBars = plan.enableCinemaBars,
                    customLutAtlas = clipLutBitmap,
                    overlayBitmap = shotOverlay,
                    overlayDurationUs = (plan.titleOverlay.introDurationSec * 1_000_000L).toLong().coerceAtLeast(1_500_000L),
                    overlayPersistentWatermark = isWmOnly,
                    saturationTrim = decision.saturationTrim,
                    contrastTrim = decision.contrastTrim,
                    halationAmount = if (plan.enableFilmLook) plan.shaderFx.halationAmount else 0f,
                    bloomAmount = if (plan.enableFilmLook) plan.shaderFx.bloomAmount else 0f,
                    lensFlareAmount = if (plan.enableFilmLook && decision.isHeroShot) plan.shaderFx.lensFlareAmount else 0f,
                    dofSoftness = if (plan.enableFilmLook) plan.shaderFx.dofSoftness else 0f,
                    selectiveColorBoost = if (decision.styleId != CinematicStyle.CLEAN_NATURAL.id) plan.shaderFx.selectiveColorBoost else 0f,
                    outgoingTransitionKind = decision.outgoingTransitionKind,
                    outgoingTransitionDurationUs = decision.outgoingTransitionDurationMs * 1000L,
                    highlightRollOff = if (decision.styleId != CinematicStyle.CLEAN_NATURAL.id) plan.shaderFx.highlightRollOff else 0f
                )
            )

            // Studio original audio enhancement OR clean digital silence when muted
            if (anyKeptOriginalAudio && clip.hasAudio) {
                val origGain = if (shouldMuteThisClip) 0f else decision.originalAudioGain.coerceIn(0f, 1f)
                audioProcessors.add(
                    AudioEnhancerProcessor(
                        baseGain = origGain,
                        totalDurationMs = decision.effectiveDurationMs,
                        fadeInMs = if (isFirst) 380L else 200L,
                        fadeOutMs = if (isLast) 700L else 200L,
                        enableWindHighPass = !shouldMuteThisClip && plan.enableWindReduction,
                        enableSpeechEnhance = !shouldMuteThisClip && plan.enableAudioEnhance,
                        enableSoftLimiter = true
                    )
                )
            }

            auditLines.add(
                "#${idx + 1} [مقطع خام #${decision.userOrder}${if (decision.subShotIndex > 1) ".${decision.subShotIndex}" else ""}] " +
                    "${decision.timelineStartMs}-${decision.timelineEndMs}ms (قص ${decision.trimStartMs}-${decision.trimEndMs}ms) " +
                    "سرعة=${"%.2f".format(speed)}× | زوم=${"%.2f".format(decision.zoomStart)}→${"%.2f".format(decision.zoomEnd)} " +
                    "| دخول=${decision.transitionKind.id}(${decision.transitionDurationMs}ms) خروج=${decision.outgoingTransitionKind.id}(${decision.outgoingTransitionDurationMs}ms) " +
                    "| تعريض=${"%.2f".format(decision.exposureOffset)} WB=${"%.2f".format(decision.whiteBalanceTemp)} Sat=${"%.2f".format(decision.saturationTrim)} Con=${"%.2f".format(decision.contrastTrim)} " +
                    "| صوت=${if (shouldMuteThisClip) "MUTED(0%)" else "KEPT(${(decision.originalAudioGain * 100).toInt()}%)"} (${decision.originalAudioReasonAr})"
            )

            EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(audioProcessors, videoEffects))
                .setRemoveAudio(!anyKeptOriginalAudio || !clip.hasAudio)
                .build()
        }

        val sequences = mutableListOf(EditedMediaItemSequence(videoItems))

        // Independent Unified Music Track (real cache File URI + Emotional Arc + SPEECH-AWARE Ducking!)
        val sfxTempFile = File(tempOutDir, "sfx_mix_$stamp.wav")
        var musicAuditStr = "بدون موسيقى"
        if (hasMusic && musicUri != null) {
            val baseEnv = plan.clips.map { it.musicSegmentGain }.ifEmpty { listOf(1f, 1f) }
            val silenceAtMs = plan.hollywoodReport?.suspenseSilenceAtMs
            val dialogueWindows = if (anyKeptOriginalAudio && plan.enableAudioDucking) {
                plan.clips.filter { !it.originalAudioMuted && it.originalAudioGain > 0.02f }
                    .map { it.timelineStartMs to it.timelineEndMs }
            } else emptyList()
            val globalEnv = buildGlobalMusicEnvelope(baseEnv, totalMs, silenceAtMs, dialogueWindows)

            // When ambient noise is muted, let music play boldly at full requested level!
            val musicGain=plan.musicVolume.coerceIn(0f,1f)
            val realTrackMs=queryAudioDurationMs(musicUri)
            require(realTrackMs>0L){"تعذّر قراءة مدة الموسيقى المختارة."}
            val musicMs=minOf(totalMs,realTrackMs)
            musicAuditStr="${plan.musicTitle ?: plan.musicTrack.labelAr} • بدون تكرار"
            if(musicMs<totalMs)musicAuditStr+=" • المسار أقصر من الفيلم؛ ينتهي تدريجيًا"
            val mItem=MediaItem.Builder().setUri(musicUri).setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(0L).setEndPositionMs(musicMs).build()).build()
            val mProc=AudioEnhancerProcessor(baseGain=musicGain,totalDurationMs=musicMs,fadeInMs=450L,fadeOutMs=minOf(1400L,musicMs/3),enableSoftLimiter=true,gainEnvelopePoints=sliceEnvelope(globalEnv,0f,musicMs.toFloat()/totalMs))
            sequences.add(EditedMediaItemSequence(listOf(EditedMediaItem.Builder(mItem).setRemoveVideo(true).setEffects(Effects(listOf(mProc),emptyList())).build())))

        }
        auditLines.add("الموسيقى: $musicAuditStr")

        // Independent Sample-Accurate Stereo 44.1kHz SFX Track
        var sfxAddedCount = 0
        if (!proxyMode && plan.sfxVolume >= 0.08f && plan.sfxCues.isNotEmpty()) {
            val mixedWav = runCatching {
                SfxTrackMixer(context).buildMixedSfxWav(totalMs, plan.sfxCues, sfxTempFile)
            }.getOrNull()
            if (mixedWav != null && mixedWav.exists() && mixedWav.length() > 100L) {
                sfxAddedCount = plan.sfxCues.size
                val sfxItem = MediaItem.Builder().setUri(Uri.fromFile(mixedWav)).build()
                val sfxProc = AudioEnhancerProcessor(baseGain = 1.0f, enableSoftLimiter = true)
                sequences.add(
                    EditedMediaItemSequence(
                        listOf(
                            EditedMediaItem.Builder(sfxItem)
                                .setRemoveVideo(true)
                                .setEffects(Effects(listOf(sfxProc), emptyList()))
                                .build()
                        )
                    )
                )
            }
        }
        auditLines.add("المؤثرات الصوتية SFX: $sfxAddedCount (${plan.sfxCues.joinToString { "${it.sfxType}@${it.timestampMs}ms" }.ifBlank { "—" }})")
        auditLines.add("ملخص الصوت الأصلي: مكتوم=$mutedCount لقطة | حوار مُبقى=$keptDialogueCount لقطة")

        val composition = Composition.Builder(sequences).build()
        val mainHandler = Handler(Looper.getMainLooper())

        try {
            suspendCancellableCoroutine<Unit> { cont ->
                mainHandler.post {
                    val progressHolder = ProgressHolder()
                    lateinit var transformer: Transformer
                    var stopped = false

                    val pollRunnable = object : Runnable {
                        override fun run() {
                            if (stopped) return
                            val st = transformer.getProgress(progressHolder)
                            if (st == Transformer.PROGRESS_STATE_AVAILABLE) {
                                val pct = progressHolder.progress.coerceIn(0, 99)
                                onProgress(
                                    pct,
                                    if (proxyMode) "جاري إنشاء معاينة سريعة Proxy... $pct%" else "جاري الإخراج السينمائي والتلوين GPU... $pct%"
                                )
                            }
                            mainHandler.postDelayed(this, 240L)
                        }
                    }

                    transformer = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: M3ExportResult) {
                                stopped = true
                                mainHandler.removeCallbacks(pollRunnable)
                                onProgress(98, if (proxyMode) "تجهيز المعاينة..." else "جاري حفظ الفيلم النهائي في معرض الهاتف...")
                                if (cont.isActive) cont.resume(Unit)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: M3ExportResult,
                                exportException: ExportException
                            ) {
                                stopped = true
                                mainHandler.removeCallbacks(pollRunnable)
                                if (cont.isActive) {
                                    cont.resumeWithException(
                                        IllegalStateException(
                                            "تعذّر التصدير (${exportException.errorCodeName}): ${exportException.message ?: "تحقق من صيغة الفيديو ومساحة الهاتف"}"
                                        )
                                    )
                                }
                            }
                        })
                        .build()

                    cont.invokeOnCancellation {
                        stopped = true
                        mainHandler.removeCallbacks(pollRunnable)
                        mainHandler.post {
                            try { transformer.cancel() } catch (_: Exception) { }
                        }
                    }

                    onProgress(2, if (proxyMode) "تجهيز معاينة منخفضة الدقة..." else "بدء التلوين والانتقالات والمكساج الصوتي...")
                    transformer.start(composition, tempOutFile.absolutePath)
                    mainHandler.postDelayed(pollRunnable, 240L)
                }
            }
        } finally {
            try { if (sfxTempFile.exists()) sfxTempFile.delete() } catch (_: Exception) { }
        }

        // Real post-export MP4 verification + Before/After pixel color delta + 3-point audio continuity proof!
        onProgress(96, "التحقق من تطابق الفيلم الناتج والتلوين واستمرارية الموسيقى...")
        val verification = verifyExportedMp4(
            file = tempOutFile,
            expectedMs = totalMs,
            expectedWidth = outW, expectedHeight = outH, targetFps = plan.targetFps,
            expectAudio = hasMusic || anyKeptOriginalAudio,
            inspector = inspector,
            rawAvgLuma = rawAvgLuma,
            rawAvgSat = rawAvgSat,
            musicAuditStr = musicAuditStr,
            mutedCount = mutedCount,
            keptDialogueCount = keptDialogueCount,
            lutRefUsed = effectiveLutRef,
            originalAudioTrackRemoved = !anyKeptOriginalAudio,
            auditLines = auditLines
        )

        check(verification.verified){verification.summaryAr}
        val resultUriString: String
        val finalSize = tempOutFile.length()
        if (proxyMode) {
            resultUriString = Uri.fromFile(tempOutFile).toString()
        } else {
            val savedUri = saveToGallery(tempOutFile, fileName)
            resultUriString = savedUri.toString()
            try { tempOutFile.delete() } catch (_: Exception) { }
        }

        onProgress(100, if (proxyMode) "المعاينة جاهزة!" else "اكتمل الإخراج السينمائي وتم التحقق من الملف!")

        return ExportResult(
            galleryUriString = resultUriString,
            fileName = fileName,
            sizeBytes = finalSize,
            durationMs = if (verification.actualDurationMs > 0L) verification.actualDurationMs else totalMs,
            width = if (verification.actualWidth > 0) verification.actualWidth else outW,
            height = if (verification.actualHeight > 0) verification.actualHeight else outH,
            isProxy = proxyMode,
            plan = plan.copy(lutRefUsed = effectiveLutRef),
            verificationReport = verification
        )
    }

    private fun measureClipsAvgLumaSat(
        inspector: com.cinemaai.app.data.LocalMediaInspector,
        clips: List<ClipItem>,
        decisions: List<ClipEditDecision>
    ): Pair<Float, Float> {
        var lSum = 0f; var sSum = 0f; var n = 0
        val mmr = android.media.MediaMetadataRetriever()
        try {
            for (d in decisions.take(4)) {
                val clip = clips.firstOrNull { it.id == d.clipId } ?: continue
                runCatching {
                    mmr.setDataSource(context, Uri.parse(clip.uriString))
                    val midUs = (((d.trimStartMs + d.trimEndMs) / 2L) * 1000L).coerceAtLeast(100_000L)
                    val bmp = mmr.getFrameAtTime(midUs, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (bmp != null) {
                        val (l, s) = inspector.measureBitmapLumaSat(bmp)
                        lSum += l; sSum += s; n++
                        bmp.recycle()
                    }
                }
            }
        } finally {
            runCatching { mmr.release() }
        }
        return if (n == 0) -1f to -1f else (lSum / n) to (sSum / n)
    }

    private fun queryAudioDurationMs(uri: Uri): Long {
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                mmr.setDataSource(uri.path)
            } else {
                mmr.setDataSource(context, uri)
            }
            mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun measureVideoFps(file:File):Float {
        val extractor=android.media.MediaExtractor()
        return try{
            extractor.setDataSource(file.absolutePath)
            val track=(0 until extractor.trackCount).firstOrNull{extractor.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("video/")==true}?:return -1f
            extractor.selectTrack(track);var count=0L;var first=Long.MAX_VALUE;var last=Long.MIN_VALUE
            while(extractor.sampleTime>=0L){val t=extractor.sampleTime;first=minOf(first,t);last=maxOf(last,t);count++;if(!extractor.advance())break}
            if(count>1&&last>first)((count-1)*1_000_000.0/(last-first)).toFloat()else -1f
        }catch(_:Exception){-1f}finally{extractor.release()}
    }

    private fun verifyExportedMp4(
        file: File,
        expectedMs: Long,
        expectedWidth: Int, expectedHeight: Int, targetFps: Int,
        expectAudio: Boolean,
        inspector: com.cinemaai.app.data.LocalMediaInspector,
        rawAvgLuma: Float,
        rawAvgSat: Float,
        musicAuditStr: String,
        mutedCount: Int,
        keptDialogueCount: Int,
        lutRefUsed: String?,
        originalAudioTrackRemoved: Boolean,
        auditLines: MutableList<String>
    ): ExportVerificationReport {
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val actualMs = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val storedW = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val storedH = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation=mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?:0
            val swap=kotlin.math.abs(rotation%180)==90
            val actualW=if(swap)storedH else storedW
            val actualH=if(swap)storedW else storedH
            val actualFps=measureVideoFps(file)
            val fpsNote=if(actualFps>0) " • FPS فعلي ${"%.1f".format(actualFps)} (هدف $targetFps)" else " • FPS غير متحقق"
            val hasAudio = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val delta = kotlin.math.abs(actualMs - expectedMs)

            // Sample 3 frames from the REAL exported MP4 to verify color grading pixel shift!
            var expLuma = -1f
            var expSat = -1f
            if (actualMs > 600L) {
                var lS = 0f; var sS = 0f; var n = 0
                for (r in listOf(0.20f, 0.50f, 0.80f)) {
                    val bmp = runCatching {
                        mmr.getFrameAtTime((actualMs * r * 1000f).toLong(), android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }.getOrNull()
                    if (bmp != null) {
                        val (l, s) = inspector.measureBitmapLumaSat(bmp)
                        lS += l; sS += s; n++
                        bmp.recycle()
                    }
                }
                if (n > 0) { expLuma = lS / n; expSat = sS / n }
            }
            val colorDelta = if (rawAvgLuma >= 0f && expLuma >= 0f) {
                kotlin.math.abs(expLuma - rawAvgLuma) + kotlin.math.abs(expSat - rawAvgSat)
            } else -1f

            // V10.0: Measure REAL audio RMS at 15%, 50%, 85% of the final MP4 to prove continuous music!
            val (rmsStart, rmsMid, rmsEnd) = if (hasAudio && actualMs >= 1500L) {
                inspector.measureExportedAudioContinuity(file, actualMs)
            } else Triple(-1f, -1f, -1f)
            val audioContinuousOk = rmsStart >= 0.008f && rmsMid >= 0.008f && rmsEnd >= 0.008f

            val ok = file.exists() && file.length() > 1024L && actualMs > 0L && actualW == expectedWidth && actualH == expectedHeight && delta <= maxOf(350L,expectedMs/25) && (!expectAudio || hasAudio)
            val deltaNote = if (colorDelta >= 0f) {
                " • فرق التلوين الفعلي: ΔLuma ${"%.1f".format(expLuma - rawAvgLuma)}, ΔSat ${"%.1f".format(expSat - rawAvgSat)}"
            } else ""
            val origNote = if (originalAudioTrackRemoved) "الصوت الأصلي: محذوف كليًا 100% ✓" else "مكتوم: $mutedCount / حوار: $keptDialogueCount"
            val rmsNote = if (rmsStart >= 0f) {
                " • RMS (15%/50%/85%): ${"%.2f".format(rmsStart)} / ${"%.2f".format(rmsMid)} / ${"%.2f".format(rmsEnd)} ${if (audioContinuousOk) "مستمر ✓" else "تنبيه: انخفاض"}"
            } else ""
            auditLines.add("التحقق النهائي: المدة الفعلية=${actualMs}ms (متوقع=${expectedMs}ms) | الدقة=${actualW}×${actualH} | صوت=${hasAudio} | $origNote$rmsNote$deltaNote")

            val summary = if (ok) {
                "تم التحقق ✓ (${actualMs / 1000}ث • ${actualW}×${actualH} • $origNote$rmsNote$deltaNote$fpsNote)"
            } else {
                "تنبيه تحقق: المدة الفعلية ${actualMs / 1000}ث مقابل ${expectedMs / 1000}ث (صوت: ${if (hasAudio) "موجود" else "غير موجود"})$deltaNote"
            }
            ExportVerificationReport(
                verified = ok,
                actualDurationMs = actualMs,
                expectedDurationMs = expectedMs,
                durationDeltaMs = delta,
                hasAudioTrack = hasAudio,
                actualWidth = actualW,
                actualHeight = actualH,
                summaryAr = summary,
                musicTrackUsedAr = musicAuditStr,
                mutedShotsCount = mutedCount,
                keptDialogueShotsCount = keptDialogueCount,
                lutRefUsed = lutRefUsed,
                rawAvgLuma = rawAvgLuma,
                exportAvgLuma = expLuma,
                rawAvgSat = rawAvgSat,
                exportAvgSat = expSat,
                colorDeltaMeasured = colorDelta,
                renderAuditLogAr = auditLines.joinToString("\n"),
                originalAudioTrackRemoved = originalAudioTrackRemoved,
                exportAudioRmsStart = rmsStart,
                exportAudioRmsMid = rmsMid,
                exportAudioRmsEnd = rmsEnd,
                exportAudioContinuousVerified = audioContinuousOk, actualFps=actualFps, targetFps=targetFps
            )
        } catch (e: Exception) {
            auditLines.add("خطأ تحقق: ${e.message}")
            ExportVerificationReport(
                false, 0L, expectedMs, expectedMs, false, 0, 0,
                "تعذّر فحص الملف الناتج: ${e.message}",
                musicTrackUsedAr = musicAuditStr,
                mutedShotsCount = mutedCount,
                keptDialogueShotsCount = keptDialogueCount,
                lutRefUsed = lutRefUsed,
                renderAuditLogAr = auditLines.joinToString("\n"),
                originalAudioTrackRemoved = originalAudioTrackRemoved
            )
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun buildGlobalMusicEnvelope(
        baseEnv: List<Float>,
        totalMs: Long,
        silenceAtMs: Long?,
        dialogueWindows: List<Pair<Long, Long>>
    ): List<Float> {
        val bins = (totalMs / 300L).toInt().coerceIn(36, 128)
        val dur = totalMs.coerceAtLeast(1000L).toFloat()
        return List(bins) { idx ->
            val r = idx.toFloat() / (bins - 1).toFloat()
            val pos = r * (baseEnv.size - 1).coerceAtLeast(1)
            val i0 = pos.toInt().coerceIn(0, baseEnv.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(baseEnv.lastIndex)
            val frac = pos - i0
            var g = (baseEnv[i0] + (baseEnv[i1] - baseEnv[i0]) * frac).coerceIn(0.72f, 1.15f)
            val tMs = r * dur

            // Real speech-aware Audio Ducking: smoothly lower music ONLY during clips with kept dialogue!
            if (dialogueWindows.any { (s, e) -> tMs >= s && tMs <= e }) {
                g *= 0.34f
            } else if (dialogueWindows.any { (s, e) -> tMs in (s.toFloat() - 250f)..s.toFloat() || tMs in e.toFloat()..(e.toFloat() + 250f) }) {
                g *= 0.62f
            }

            // Carve real brief dramatic silence breath right before climax/trailer drop!
            if (silenceAtMs != null && silenceAtMs > 2000L) {
                val diff = silenceAtMs - tMs
                if (diff in 0f..680f) g = 0.08f
            }
            g.coerceIn(0.06f, 1.20f)
        }
    }

    private fun sliceEnvelope(globalEnv: List<Float>, r0: Float, r1: Float): List<Float> {
        if (globalEnv.size < 2) return globalEnv
        val samples = 16
        return List(samples) { i ->
            val r = (r0 + (r1 - r0) * (i.toFloat() / (samples - 1).toFloat())).coerceIn(0f, 1f)
            val pos = r * (globalEnv.size - 1)
            val i0 = pos.toInt().coerceIn(0, globalEnv.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(globalEnv.lastIndex)
            globalEnv[i0] + (globalEnv[i1] - globalEnv[i0]) * (pos - i0)
        }
    }

    /**
     * V9.0 FIX: Materialize bundled raw m4a tracks into cacheDir/audio_cache/
     * and return Uri.fromFile(...) for 100% reliable Media3 Transformer & MediaMetadataRetriever extraction!
     */
    fun resolveMusicUri(plan: EditPlan): Uri? {
        return when (plan.musicTrack) {
            BuiltinMusicTrack.NONE -> null
            BuiltinMusicTrack.CUSTOM -> {
                val rawStr = plan.musicUriString?.takeIf { it.isNotBlank() } ?: return null
                val parsed = Uri.parse(rawStr)
                if (parsed.scheme == "content") {
                    try {
                        val cacheDir = File(context.cacheDir, "audio_cache").apply { mkdirs() }
                        val hash = Integer.toHexString(rawStr.hashCode())
                        val cached = File(cacheDir, "custom_music_$hash.audio")
                        if (!cached.exists() || cached.length() < 1024L) {
                            context.contentResolver.openInputStream(parsed)?.use { inp ->
                                cached.outputStream().use { out -> inp.copyTo(out) }
                            }
                        }
                        if (cached.exists() && cached.length() >= 1024L) Uri.fromFile(cached) else parsed
                    } catch (_: Exception) {
                        parsed
                    }
                } else parsed
            }
            else -> {
                val resName = plan.musicTrack.rawResName
                val resId = context.resources.getIdentifier(resName, "raw", context.packageName)
                if (resId == 0) return null
                return try {
                    val cacheDir = File(context.cacheDir, "audio_cache").apply { mkdirs() }
                    val outFile = File(cacheDir, "$resName.m4a")
                    if (!outFile.exists() || outFile.length() < 1024L) {
                        context.resources.openRawResource(resId).use { inp ->
                            outFile.outputStream().use { out -> inp.copyTo(out) }
                        }
                    }
                    Uri.fromFile(outFile)
                } catch (_: Exception) {
                    Uri.parse("android.resource://${context.packageName}/$resId")
                }
            }
        }
    }

    private fun saveToGallery(sourceFile: File, displayName: String): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CinemaAI")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val outUri = resolver.insert(collection, values)
            ?: throw IllegalStateException("تعذّر إنشاء ملف الفيديو داخل معرض الهاتف.")

        resolver.openOutputStream(outUri)?.use { out ->
            sourceFile.inputStream().use { input -> input.copyTo(out, bufferSize = 256 * 1024) }
        } ?: throw IllegalStateException("تعذّر الكتابة إلى معرض الهاتف.")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(outUri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        }
        return outUri
    }
}
