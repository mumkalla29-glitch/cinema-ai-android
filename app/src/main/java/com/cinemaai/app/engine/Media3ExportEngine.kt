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
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.RgbMatrix
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult as M3ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.cinemaai.app.model.CinematicStyle
import com.cinemaai.app.model.ClipItem
import com.cinemaai.app.model.EditPlan
import com.cinemaai.app.model.ExportResult
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Hardware-accelerated on-device video rendering engine powered by Android Media3 Transformer.
 * Reads clips directly from local storage URIs (zero upload, zero server RAM limit) and saves
 * the final H.264/AAC MP4 straight into the phone Gallery (Movies/CinemaAI).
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

        val videoItems = plan.clips.mapIndexed { idx, decision ->
            val clip = clips.firstOrNull { it.id == decision.clipId } ?: clips[idx]
            val clipUri = Uri.parse(clip.uriString)

            val mediaItem = MediaItem.Builder()
                .setUri(clipUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(decision.trimStartMs)
                        .setEndPositionMs(decision.trimEndMs)
                        .build()
                )
                .build()

            val videoEffects = buildVideoEffects(
                style = CinematicStyle.fromId(decision.styleId),
                exposureOffset = decision.exposureOffset,
                width = plan.targetWidth,
                height = plan.targetHeight
            )

            EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(emptyList(), videoEffects))
                .setRemoveAudio(!plan.keepOriginalAudio || !clip.hasAudio)
                .build()
        }

        val sequences = mutableListOf(EditedMediaItemSequence(videoItems))

        // Add optional user-selected background music from device storage
        if (!plan.musicUriString.isNullOrBlank()) {
            val musicUri = Uri.parse(plan.musicUriString)
            val totalMs = plan.totalDurationMs.coerceAtLeast(1000L)
            val musicItem = MediaItem.Builder()
                .setUri(musicUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(0L)
                        .setEndPositionMs(totalMs)
                        .build()
                )
                .build()
            val editedMusic = EditedMediaItem.Builder(musicItem)
                .setRemoveVideo(true)
                .build()
            sequences.add(EditedMediaItemSequence(listOf(editedMusic)))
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
                        val state = transformer.getProgress(progressHolder)
                        if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                            val pct = progressHolder.progress.coerceIn(0, 99)
                            onProgress(pct, "جاري التصدير على معالج الهاتف... $pct%")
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
                            onProgress(98, "جاري حفظ الفيديو في معرض الهاتف...")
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
                                        "تعذّر تصدير الفيديو (${exportException.errorCodeName}): ${exportException.message ?: "تحقق من صيغة الفيديو ومساحة الهاتف"}"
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
                        try {
                            transformer.cancel()
                        } catch (_: Exception) {
                            // ignore
                        }
                    }
                }

                onProgress(2, "بدء المعالجة والتلوين على معالج الهاتف...")
                transformer.start(composition, tempOutFile.absolutePath)
                mainHandler.postDelayed(pollRunnable, 250L)
            }
        }

        // Copy final MP4 directly into phone Gallery (Movies/CinemaAI)
        val savedUri = saveToGallery(tempOutFile, fileName)
        val finalSize = tempOutFile.length()
        try {
            tempOutFile.delete()
        } catch (_: Exception) {
            // ignore
        }

        onProgress(100, "اكتمل التصدير وحُفظ الفيديو في المعرض!")

        return ExportResult(
            galleryUriString = savedUri.toString(),
            fileName = fileName,
            sizeBytes = finalSize,
            durationMs = plan.totalDurationMs,
            width = plan.targetWidth,
            height = plan.targetHeight,
            plan = plan
        )
    }

    private fun buildVideoEffects(
        style: CinematicStyle,
        exposureOffset: Float,
        width: Int,
        height: Int
    ): List<Effect> {
        val effects = mutableListOf<Effect>()

        // Exact aspect framing on GPU
        effects.add(
            Presentation.createForWidthAndHeight(
                width,
                height,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
            )
        )

        val lightnessAdjust = (exposureOffset * 45f).coerceIn(-15f, 15f)
        when (style) {
            CinematicStyle.WARM_FILM -> {
                effects.add(Contrast(0.10f))
                effects.add(HslAdjustment.Builder().adjustSaturation(10f).adjustLightness(lightnessAdjust).build())
                effects.add(colorTintMatrix(r = 1.07f, g = 1.01f, b = 0.92f))
            }
            CinematicStyle.TEAL_ORANGE -> {
                effects.add(Contrast(0.16f))
                effects.add(HslAdjustment.Builder().adjustSaturation(18f).adjustLightness(lightnessAdjust).build())
                effects.add(colorTintMatrix(r = 1.05f, g = 1.00f, b = 1.06f))
            }
            CinematicStyle.MOODY_NOIR -> {
                effects.add(Contrast(0.22f))
                effects.add(HslAdjustment.Builder().adjustSaturation(-26f).adjustLightness(lightnessAdjust - 4f).build())
                effects.add(colorTintMatrix(r = 0.96f, g = 0.98f, b = 1.05f))
            }
            CinematicStyle.GOLDEN_HOUR -> {
                effects.add(Contrast(0.08f))
                effects.add(HslAdjustment.Builder().adjustSaturation(16f).adjustLightness(lightnessAdjust + 2f).build())
                effects.add(colorTintMatrix(r = 1.11f, g = 1.04f, b = 0.87f))
            }
            CinematicStyle.BW_CLASSIC -> {
                effects.add(RgbFilter.createGrayscaleFilter())
                effects.add(Contrast(0.28f))
                if (lightnessAdjust != 0f) {
                    effects.add(HslAdjustment.Builder().adjustLightness(lightnessAdjust).build())
                }
            }
            CinematicStyle.NATURAL, CinematicStyle.AUTO -> {
                if (lightnessAdjust != 0f) {
                    effects.add(HslAdjustment.Builder().adjustLightness(lightnessAdjust).build())
                }
                effects.add(Contrast(0.05f))
            }
        }
        return effects
    }

    private fun colorTintMatrix(r: Float, g: Float, b: Float): RgbMatrix {
        val matrix = floatArrayOf(
            r, 0f, 0f, 0f,
            0f, g, 0f, 0f,
            0f, 0f, b, 0f,
            0f, 0f, 0f, 1f
        )
        return object : RgbMatrix {
            override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = matrix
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
            sourceFile.inputStream().use { input ->
                input.copyTo(out, bufferSize = 256 * 1024)
            }
        } ?: throw IllegalStateException("تعذّر الكتابة إلى معرض الهاتف.")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val doneValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(outUri, doneValues, null, null)
        }
        return outUri
    }
}
