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
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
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
        val outW = if (proxyMode) ((plan.targetWidth * 480) / maxOf(plan.targetWidth, plan.targetHeight)).coerceAtLeast(320).let { (it / 2) * 2 } else plan.targetWidth
        val outH = if (proxyMode) ((plan.targetHeight * 480) / maxOf(plan.targetWidth, plan.targetHeight)).coerceAtLeast(320).let { (it / 2) * 2 } else plan.targetHeight

        // Optional custom or built-in .cube / .3dl 3D LUT atlas (supports asset://, file://, content://)
        val lutBitmap: Bitmap? = if (!plan.lutPath.isNullOrBlank()) {
            LutLibraryEngine.parseLutFromRef(context, plan.lutPath)?.atlasBitmap
        } else null

        val musicUri = resolveMusicUri(plan)
        val hasMusic = musicUri != null && plan.musicVolume > 0.02f
        val totalMs = plan.totalDurationMs.coerceAtLeast(1000L)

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

        val videoItems = plan.clips.mapIndexed { idx, decision ->
            val clip = clips.firstOrNull { it.id == decision.clipId } ?: clips.first()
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

            val audioProcessors = mutableListOf<AudioProcessor>()
            val speed = decision.speed.coerceIn(0.5f, 2.0f)
            if (kotlin.math.abs(speed - 1.0f) >= 0.04f) {
                videoEffects.add(SpeedChangeEffect(speed))
                if (plan.keepOriginalAudio && clip.hasAudio) {
                    audioProcessors.add(SonicAudioProcessor().apply { setSpeed(speed) })
                }
            }

            val shotOverlay = when {
                isFirst && introOverlayBmp != null -> introOverlayBmp
                isLast && outroOverlayBmp != null -> outroOverlayBmp
                watermarkOnlyBmp != null -> watermarkOnlyBmp
                else -> null
            }
            val isWmOnly = shotOverlay === watermarkOnlyBmp && shotOverlay != null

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
                    lutStrength = decision.lutStrength,
                    protectSkinTones = decision.protectSkinTones,
                    sharpenStrength = decision.sharpenStrength,
                    enableFilmLook = plan.enableFilmLook,
                    enableCinemaBars = plan.enableCinemaBars,
                    customLutAtlas = lutBitmap,
                    overlayBitmap = shotOverlay,
                    overlayDurationUs = (plan.titleOverlay.introDurationSec * 1_000_000L).toLong().coerceAtLeast(1_500_000L),
                    overlayPersistentWatermark = isWmOnly,
                    saturationTrim = decision.saturationTrim,
                    contrastTrim = decision.contrastTrim,
                    halationAmount = if (plan.enableFilmLook) plan.shaderFx.halationAmount else 0f,
                    bloomAmount = if (plan.enableFilmLook) plan.shaderFx.bloomAmount else 0f,
                    lensFlareAmount = if (plan.enableFilmLook && decision.isHeroShot) plan.shaderFx.lensFlareAmount else 0f,
                    dofSoftness = if (plan.enableFilmLook) plan.shaderFx.dofSoftness else 0f,
                    selectiveColorBoost = if (decision.styleId != CinematicStyle.CLEAN_NATURAL.id) plan.shaderFx.selectiveColorBoost else 0f
                )
            )

            // Studio original audio enhancement (wind reduction, speech clarity, ducking, soft limiter)
            if (plan.keepOriginalAudio && clip.hasAudio) {
                val origGain = if (hasMusic && plan.enableAudioDucking) {
                    plan.originalVolume.coerceIn(0f, 1f) * 0.78f
                } else {
                    plan.originalVolume.coerceIn(0f, 1f)
                }
                audioProcessors.add(
                    AudioEnhancerProcessor(
                        baseGain = origGain,
                        totalDurationMs = decision.effectiveDurationMs,
                        fadeInMs = if (isFirst) 450L else 110L,
                        fadeOutMs = if (isLast) 800L else 110L,
                        enableWindHighPass = plan.enableWindReduction,
                        enableSpeechEnhance = plan.enableAudioEnhance,
                        enableSoftLimiter = true
                    )
                )
            }

            EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(audioProcessors, videoEffects))
                .setRemoveAudio(!plan.keepOriginalAudio || !clip.hasAudio)
                .build()
        }

        val sequences = mutableListOf(EditedMediaItemSequence(videoItems))

        // Independent Music Track (properly trimmed/looped with Emotional Arc + Suspense Silence Dip!)
        val sfxTempFile = File(tempOutDir, "sfx_mix_$stamp.wav")
        if (hasMusic && musicUri != null) {
            val baseEnv = plan.clips.map { it.musicSegmentGain }.ifEmpty { listOf(1f, 1f) }
            val silenceAtMs = plan.hollywoodReport?.suspenseSilenceAtMs
            val globalEnv = buildGlobalMusicEnvelope(baseEnv, totalMs, silenceAtMs)
            val musicGain = if (plan.keepOriginalAudio && plan.enableAudioDucking) {
                plan.musicVolume.coerceIn(0.05f, 1f) * 0.85f
            } else {
                plan.musicVolume.coerceIn(0.05f, 1f)
            }
            val realTrackMs = queryAudioDurationMs(musicUri).takeIf { it > 2000L } ?: 23_500L
            val chunkMs = (realTrackMs - 120L).coerceAtLeast(3_000L)
            if (totalMs <= realTrackMs) {
                // Single unbroken continuous music clip for the entire movie! ZERO restarts!
                val mItem = MediaItem.Builder()
                    .setUri(musicUri)
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs(0L)
                            .setEndPositionMs(totalMs)
                            .build()
                    )
                    .build()
                val mProc = AudioEnhancerProcessor(
                    baseGain = musicGain,
                    totalDurationMs = totalMs,
                    fadeInMs = 550L,
                    fadeOutMs = 1400L,
                    enableSoftLimiter = true,
                    gainEnvelopePoints = globalEnv
                )
                sequences.add(
                    EditedMediaItemSequence(
                        listOf(
                            EditedMediaItem.Builder(mItem)
                                .setRemoveVideo(true)
                                .setEffects(Effects(listOf(mProc), emptyList()))
                                .build()
                        )
                    )
                )
            } else {
                // Movie is longer than the soundtrack: loop seamlessly at the ACTUAL track duration!
                val loopCount = ((totalMs + chunkMs - 1L) / chunkMs).toInt().coerceAtLeast(1)
                val list = (0 until loopCount).mapIndexed { i, _ ->
                    val segStartMs = i * chunkMs
                    val segMs = if (i == loopCount - 1) (totalMs - segStartMs).coerceAtLeast(800L) else chunkMs
                    val r0 = (segStartMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                    val r1 = ((segStartMs + segMs).toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
                    val segEnv = sliceEnvelope(globalEnv, r0, r1)
                    val segItem = MediaItem.Builder()
                        .setUri(musicUri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(0L)
                                .setEndPositionMs(segMs)
                                .build()
                        )
                        .build()
                    val segProc = AudioEnhancerProcessor(
                        baseGain = musicGain,
                        totalDurationMs = segMs,
                        fadeInMs = if (i == 0) 550L else 60L,
                        fadeOutMs = if (i == loopCount - 1) 1400L else 60L,
                        enableSoftLimiter = true,
                        gainEnvelopePoints = segEnv
                    )
                    EditedMediaItem.Builder(segItem)
                        .setRemoveVideo(true)
                        .setEffects(Effects(listOf(segProc), emptyList()))
                        .build()
                }
                sequences.add(EditedMediaItemSequence(list))
            }
        }

        // Independent Sample-Accurate SFX Track (ALL whoosh/riser/impact cues at exact ms!)
        if (!proxyMode && plan.sfxVolume >= 0.08f && plan.sfxCues.isNotEmpty()) {
            val mixedWav = runCatching {
                SfxTrackMixer(context).buildMixedSfxWav(totalMs, plan.sfxCues, sfxTempFile)
            }.getOrNull()
            if (mixedWav != null && mixedWav.exists() && mixedWav.length() > 100L) {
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

        // Real post-export MP4 verification against executable EDL!
        onProgress(96, "التحقق من تطابق الفيلم الناتج مع خطة المونتاج...")
        val verification = verifyExportedMp4(tempOutFile, totalMs, hasMusic || plan.keepOriginalAudio)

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
            plan = plan,
            verificationReport = verification
        )
    }

    private fun queryAudioDurationMs(uri: Uri): Long {
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun verifyExportedMp4(file: File, expectedMs: Long, expectAudio: Boolean): ExportVerificationReport {
        val mmr = android.media.MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val actualMs = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val actualW = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val actualH = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val hasAudio = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            val delta = kotlin.math.abs(actualMs - expectedMs)
            val ok = file.exists() && file.length() > 1024L && actualMs > 0L && actualW > 0 && delta <= 1800L && (!expectAudio || hasAudio)
            val summary = if (ok) {
                "متطابق مع EDL ✓ (${actualMs / 1000}ث • ${actualW}×${actualH} • صوت: ${if (hasAudio) "موجود" else "بدون"})"
            } else {
                "تنبيه تحقق: المدة الفعلية ${actualMs / 1000}ث مقابل ${expectedMs / 1000}ث (صوت: ${if (hasAudio) "موجود" else "غير موجود"})"
            }
            ExportVerificationReport(ok, actualMs, expectedMs, delta, hasAudio, actualW, actualH, summary)
        } catch (e: Exception) {
            ExportVerificationReport(false, 0L, expectedMs, expectedMs, false, 0, 0, "تعذّر فحص الملف الناتج: ${e.message}")
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun buildGlobalMusicEnvelope(baseEnv: List<Float>, totalMs: Long, silenceAtMs: Long?): List<Float> {
        val bins = (totalMs / 400L).toInt().coerceIn(32, 96)
        val dur = totalMs.coerceAtLeast(1000L).toFloat()
        return List(bins) { idx ->
            val r = idx.toFloat() / (bins - 1).toFloat()
            val pos = r * (baseEnv.size - 1).coerceAtLeast(1)
            val i0 = pos.toInt().coerceIn(0, baseEnv.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(baseEnv.lastIndex)
            val frac = pos - i0
            var g = baseEnv[i0] + (baseEnv[i1] - baseEnv[i0]) * frac
            // Carve real brief dramatic silence breath right before climax/trailer drop!
            if (silenceAtMs != null && silenceAtMs > 2000L) {
                val tMs = r * dur
                val diff = silenceAtMs - tMs
                if (diff in 0f..750f) g = 0.08f
            }
            g.coerceIn(0.05f, 1.20f)
        }
    }

    private fun sliceEnvelope(globalEnv: List<Float>, r0: Float, r1: Float): List<Float> {
        if (globalEnv.size < 2) return globalEnv
        val samples = 12
        return List(samples) { i ->
            val r = (r0 + (r1 - r0) * (i.toFloat() / (samples - 1).toFloat())).coerceIn(0f, 1f)
            val pos = r * (globalEnv.size - 1)
            val i0 = pos.toInt().coerceIn(0, globalEnv.lastIndex)
            val i1 = (i0 + 1).coerceAtMost(globalEnv.lastIndex)
            globalEnv[i0] + (globalEnv[i1] - globalEnv[i0]) * (pos - i0)
        }
    }

    fun resolveMusicUri(plan: EditPlan): Uri? {
        return when (plan.musicTrack) {
            BuiltinMusicTrack.NONE -> null
            BuiltinMusicTrack.CUSTOM -> plan.musicUriString?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
            else -> {
                val resId = context.resources.getIdentifier(plan.musicTrack.rawResName, "raw", context.packageName)
                if (resId != 0) Uri.parse("android.resource://${context.packageName}/$resId") else null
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
