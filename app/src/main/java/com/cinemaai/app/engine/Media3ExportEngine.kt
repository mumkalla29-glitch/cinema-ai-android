package com.cinemaai.app.engine

import android.content.ContentValues
import android.content.Context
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
 * CINEMA AI v2.0 Hardware-Accelerated Media3 Transformer Export Engine.
 * - Real custom OpenGL ES 2.0 cinematic shader (split-tone grade, zoom, vignette, grain, dip/flash, 2.35:1 bars)
 * - Real video + pitch-preserved audio speed changes (SpeedChangeEffect + SonicAudioProcessor)
 * - Real studio audio mixing (FadeAndGainAudioProcessor ducking clip audio under embedded/custom soundtrack + fade-in/out)
 * - Saves final H.264/AAC MP4 directly to Movies/CinemaAI on the phone Gallery
 */
@OptIn(UnstableApi::class)
class Media3ExportEngine(private val context: Context) {

    suspend fun exportVideo(
        clips: List<ClipItem>,
        plan: EditPlan,
        onProgress: (percent: Int, messageAr: String) -> Unit
    ): ExportResult {
        val tempOutDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "CINEMA_AI_$stamp.mp4"
        val tempOutFile = File(tempOutDir, fileName)
        if (tempOutFile.exists()) tempOutFile.delete()

        val musicUri = resolveMusicUri(plan)
        val hasMusic = musicUri != null
        val totalMs = plan.totalDurationMs.coerceAtLeast(1000L)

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
            // 1) Hardware aspect-ratio framing
            videoEffects.add(
                Presentation.createForWidthAndHeight(
                    plan.targetWidth,
                    plan.targetHeight,
                    Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                )
            )
            // 2) Real speed change (slow-mo / fast-mo)
            val audioProcessors = mutableListOf<AudioProcessor>()
            val speed = decision.speed.coerceIn(0.5f, 2.0f)
            if (kotlin.math.abs(speed - 1.0f) >= 0.04f) {
                videoEffects.add(SpeedChangeEffect(speed))
                if (plan.keepOriginalAudio && clip.hasAudio) {
                    audioProcessors.add(SonicAudioProcessor().apply { setSpeed(speed) })
                }
            }
            // 3) Custom GPU cinematic shader (split-tone grade, zoom, vignette, grain, transitions, 2.35:1 bars)
            videoEffects.add(
                CinematicShaderEffect(
                    style = CinematicStyle.fromId(decision.styleId),
                    durationUs = decision.effectiveDurationMs * 1000L,
                    exposureOffset = decision.exposureOffset,
                    zoomStart = decision.zoomStart,
                    zoomEnd = decision.zoomEnd,
                    fadeInUs = decision.fadeInMs * 1000L,
                    fadeOutUs = decision.fadeOutMs * 1000L,
                    flashInUs = decision.flashInMs * 1000L,
                    enableFilmLook = plan.enableFilmLook,
                    enableCinemaBars = plan.enableCinemaBars
                )
            )

            // 4) Balanced original audio (ducked under music with smooth fades)
            if (plan.keepOriginalAudio && clip.hasAudio) {
                audioProcessors.add(
                    FadeAndGainAudioProcessor(
                        baseGain = if (hasMusic) 0.35f else 0.95f,
                        totalDurationMs = decision.effectiveDurationMs,
                        fadeInMs = if (isFirst) 450L else 120L,
                        fadeOutMs = if (isLast) 800L else 120L
                    )
                )
            }

            EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(audioProcessors, videoEffects))
                .setRemoveAudio(!plan.keepOriginalAudio || !clip.hasAudio)
                .build()
        }

        val sequences = mutableListOf(EditedMediaItemSequence(videoItems))

        // Add looping embedded or custom soundtrack clipped accurately to final duration
        if (musicUri != null) {
            val musicItem = MediaItem.Builder()
                .setUri(musicUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(totalMs.coerceAtMost(31_500L))
                        .build()
                )
                .build()
            val musicProcessor = FadeAndGainAudioProcessor(
                baseGain = if (plan.keepOriginalAudio) 0.72f else 0.92f,
                totalDurationMs = totalMs,
                fadeInMs = 550L,
                fadeOutMs = 1400L
            )
            val editedMusic = EditedMediaItem.Builder(musicItem)
                .setRemoveVideo(true)
                .setEffects(Effects(listOf(musicProcessor), emptyList()))
                .build()

            // For videos longer than the 32s loop, repeat safely to cover full duration
            if (totalMs <= 31_500L) {
                sequences.add(EditedMediaItemSequence(listOf(editedMusic)))
            } else {
                val loopCount = ((totalMs / 31_000L) + 1).toInt()
                val rawLoopItem = MediaItem.Builder().setUri(musicUri).build()
                val musicList = (0 until loopCount).map {
                    EditedMediaItem.Builder(rawLoopItem)
                        .setRemoveVideo(true)
                        .setEffects(Effects(listOf(FadeAndGainAudioProcessor(baseGain = if (plan.keepOriginalAudio) 0.72f else 0.92f)), emptyList()))
                        .build()
                }
                sequences.add(EditedMediaItemSequence(musicList))
            }
        }

        val composition = Composition.Builder(sequences).build()
        val mainHandler = Handler(Looper.getMainLooper())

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
                            onProgress(pct, "جاري الإخراج والتلوين على معالج الهاتف... $pct%")
                        }
                        mainHandler.postDelayed(this, 250L)
                    }
                }

                transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: M3ExportResult) {
                            stopped = true
                            mainHandler.removeCallbacks(pollRunnable)
                            onProgress(98, "جاري حفظ الفيلم النهائي في معرض الهاتف...")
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

                onProgress(2, "تطبيق التلوين السينمائي وحركة الكاميرا والانتقالات...")
                transformer.start(composition, tempOutFile.absolutePath)
                mainHandler.postDelayed(pollRunnable, 250L)
            }
        }

        val savedUri = saveToGallery(tempOutFile, fileName)
        val finalSize = tempOutFile.length()
        try { tempOutFile.delete() } catch (_: Exception) { }

        onProgress(100, "اكتمل الإخراج السينمائي وحُفظ في المعرض!")

        return ExportResult(
            galleryUriString = savedUri.toString(),
            fileName = fileName,
            sizeBytes = finalSize,
            durationMs = totalMs,
            width = plan.targetWidth,
            height = plan.targetHeight,
            plan = plan
        )
    }

    private fun resolveMusicUri(plan: EditPlan): Uri? {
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
