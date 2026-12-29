package com.cinemaai.app.camera

import android.annotation.SuppressLint
import android.media.*
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import android.view.Surface
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware MediaCodec H.264 surface video encoder + optional AudioRecord AAC encoder -> MediaMuxer.
 * Receives live GPU-graded frames directly from CinemaGlCameraRenderer so "Record with LUT"
 * genuinely bakes the selected 3D .cube LUT and image controls into the recorded MP4!
 */
class GlVideoAudioRecorder(
    private val width: Int,
    private val height: Int,
    private val fps: Int,
    private val bitrateBps: Int,
    private val orientationHint: Int,
    private val recordAudio: Boolean,
    private val outputFd: FileDescriptor,
    private val onAudioLevel: (db: Float, peak01: Float) -> Unit = { _, _ -> },
    private val onError: (String) -> Unit = {}
) {
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var muxer: MediaMuxer? = null

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private val muxerLock = Any()

    private val isRunning = AtomicBoolean(false)
    private var videoDrainThread: Thread? = null
    private var audioThread: Thread? = null
    private var basePtsUs = -1L

    var inputSurface: Surface? = null
        private set

    fun start(): Boolean {
        return try {
            val mimeVideo = MediaFormat.MIMETYPE_VIDEO_AVC
            val safeW = (width / 16) * 16
            val safeH = (height / 16) * 16
            val vFmt = MediaFormat.createVideoFormat(mimeVideo, safeW.coerceAtLeast(320), safeH.coerceAtLeast(240)).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps.coerceIn(4_000_000, 100_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, fps.coerceIn(15, 120))
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                }
            }

            val vEnc = MediaCodec.createEncoderByType(mimeVideo)
            vEnc.configure(vFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = vEnc.createInputSurface()
            vEnc.start()
            videoEncoder = vEnc

            val mx = MediaMuxer(outputFd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            mx.setOrientationHint(orientationHint)
            muxer = mx

            var audioReady = false
            if (recordAudio) {
                audioReady = setupAudio()
            }

            isRunning.set(true)
            videoDrainThread = Thread({ drainVideoLoop() }, "CinemaGlVideoDrain").apply { start() }
            if (audioReady) {
                audioThread = Thread({ recordAndEncodeAudioLoop() }, "CinemaGlAudioEnc").apply { start() }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start GlVideoAudioRecorder", e)
            onError("تعذّر بدء تسجيل الفلتر المدمج عبر GPU: ${e.message ?: "خطأ مشفّر"}")
            releaseAll()
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupAudio(): Boolean {
        return try {
            val sampleRate = 48000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, AudioFormat.ENCODING_PCM_16BIT)
            val bufSize = maxOf(minBuf * 2, 8192)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.CAMCORDER,
                sampleRate,
                channelConfig,
                AudioFormat.ENCODING_PCM_16BIT,
                bufSize
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                return false
            }

            val aFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, bufSize)
            }
            val aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aEnc.configure(aFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aEnc.start()
            rec.startRecording()

            audioRecord = rec
            audioEncoder = aEnc
            true
        } catch (e: Exception) {
            Log.w(TAG, "Audio unavailable during LUT recording; continuing video-only", e)
            audioRecord?.release()
            audioRecord = null
            audioEncoder?.release()
            audioEncoder = null
            false
        }
    }

    private fun expectedTrackCount(): Int = if (audioEncoder != null) 2 else 1

    private fun tryStartMuxerLocked() {
        if (muxerStarted) return
        val ready = (videoTrackIndex >= 0) && (audioEncoder == null || audioTrackIndex >= 0)
        if (ready) {
            muxer?.start()
            muxerStarted = true
        }
    }

    private fun drainVideoLoop() {
        val enc = videoEncoder ?: return
        val info = MediaCodec.BufferInfo()
        var eosSeen = false
        try {
            while (!eosSeen) {
                val outIdx = enc.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!isRunning.get()) continue
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        synchronized(muxerLock) {
                            if (videoTrackIndex < 0) {
                                videoTrackIndex = muxer?.addTrack(enc.outputFormat) ?: -1
                                tryStartMuxerLocked()
                            }
                        }
                    }
                    outIdx >= 0 -> {
                        val buf = enc.getOutputBuffer(outIdx)
                        if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            synchronized(muxerLock) {
                                if (!muxerStarted) {
                                    // Wait briefly if audio track format hasn't arrived yet
                                    if (videoTrackIndex >= 0 && expectedTrackCount() == 1) tryStartMuxerLocked()
                                }
                                if (muxerStarted && videoTrackIndex >= 0) {
                                    val ptsUs = normalizePtsUs(info.presentationTimeUs)
                                    val writeInfo = MediaCodec.BufferInfo().apply {
                                        set(info.offset, info.size, ptsUs, info.flags)
                                    }
                                    buf.position(info.offset)
                                    buf.limit(info.offset + info.size)
                                    muxer?.writeSampleData(videoTrackIndex, buf, writeInfo)
                                }
                            }
                        }
                        enc.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            eosSeen = true
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Video drain error", e)
            onError("انقطع تشفير الفيديو: ${e.message ?: "خطأ"}")
        }
    }

    private fun recordAndEncodeAudioLoop() {
        val rec = audioRecord ?: return
        val enc = audioEncoder ?: return
        val pcmBuf = ByteArray(2048)
        val info = MediaCodec.BufferInfo()
        var eosSent = false
        var eosDone = false
        val startNs = System.nanoTime()

        try {
            while (!eosDone) {
                if (isRunning.get()) {
                    val read = rec.read(pcmBuf, 0, pcmBuf.size)
                    if (read > 0) {
                        // Real live RMS meter
                        var sumSq = 0.0
                        var peak = 0
                        var i = 0
                        while (i + 1 < read) {
                            val s = ((pcmBuf[i + 1].toInt() shl 8) or (pcmBuf[i].toInt() and 0xFF)).toShort().toInt()
                            val av = if (s < 0) -s else s
                            if (av > peak) peak = av
                            sumSq += (s * s).toDouble()
                            i += 2
                        }
                        val rms = Math.sqrt(sumSq / maxOf(1, read / 2)) / 32768.0
                        val db = (20.0 * Math.log10(rms.coerceAtLeast(1e-4))).toFloat().coerceIn(-60f, 0f)
                        onAudioLevel(db, (peak / 32768f).coerceIn(0f, 1f))

                        val inIdx = enc.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf: ByteBuffer? = enc.getInputBuffer(inIdx)
                            inBuf?.clear()
                            inBuf?.put(pcmBuf, 0, read)
                            val ptsUs = (System.nanoTime() - startNs) / 1000L
                            enc.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                        }
                    }
                } else if (!eosSent) {
                    val inIdx = enc.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val ptsUs = (System.nanoTime() - startNs) / 1000L
                        enc.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eosSent = true
                    }
                }

                // Drain available audio packets
                while (true) {
                    val outIdx = enc.dequeueOutputBuffer(info, if (eosSent) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            synchronized(muxerLock) {
                                if (audioTrackIndex < 0) {
                                    audioTrackIndex = muxer?.addTrack(enc.outputFormat) ?: -1
                                    tryStartMuxerLocked()
                                }
                            }
                        }
                        outIdx >= 0 -> {
                            val buf = enc.getOutputBuffer(outIdx)
                            if (buf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                synchronized(muxerLock) {
                                    if (muxerStarted && audioTrackIndex >= 0) {
                                        val ptsUs = normalizePtsUs(info.presentationTimeUs)
                                        val writeInfo = MediaCodec.BufferInfo().apply {
                                            set(info.offset, info.size, ptsUs, info.flags)
                                        }
                                        buf.position(info.offset)
                                        buf.limit(info.offset + info.size)
                                        muxer?.writeSampleData(audioTrackIndex, buf, writeInfo)
                                    }
                                }
                            }
                            enc.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                eosDone = true
                                break
                            }
                        }
                        else -> break
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio encode loop stopped with error", e)
        }
    }

    private fun normalizePtsUs(rawPtsUs: Long): Long {
        if (basePtsUs < 0L) basePtsUs = rawPtsUs
        return (rawPtsUs - basePtsUs).coerceAtLeast(0L)
    }

    fun stop(): Boolean {
        if (!isRunning.compareAndSet(true, false)) {
            releaseAll()
            return false
        }
        return try {
            // Signal video encoder EOS cleanly
            try {
                videoEncoder?.signalEndOfInputStream()
            } catch (_: Exception) {}
            audioThread?.join(2500L)
            videoDrainThread?.join(3500L)
            val hadValidMux = synchronized(muxerLock) { muxerStarted }
            if (hadValidMux) {
                try {
                    muxer?.stop()
                } catch (e: Exception) {
                    Log.e(TAG, "Muxer stop error", e)
                }
            }
            hadValidMux
        } finally {
            releaseAll()
        }
    }

    private fun releaseAll() {
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
        try { audioEncoder?.stop() } catch (_: Exception) {}
        try { audioEncoder?.release() } catch (_: Exception) {}
        audioEncoder = null
        try { videoEncoder?.stop() } catch (_: Exception) {}
        try { videoEncoder?.release() } catch (_: Exception) {}
        videoEncoder = null
        try { muxer?.release() } catch (_: Exception) {}
        muxer = null
        try { inputSurface?.release() } catch (_: Exception) {}
        inputSurface = null
        muxerStarted = false
        videoTrackIndex = -1
        audioTrackIndex = -1
        basePtsUs = -1L
    }

    companion object {
        private const val TAG = "GlVideoAudioRecorder"
    }
}
