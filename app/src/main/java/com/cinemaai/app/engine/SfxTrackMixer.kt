package com.cinemaai.app.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.cinemaai.app.model.SfxCue
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Sample-accurate on-device PCM SFX track mixer!
 * Decodes our tiny bundled royalty-free SFX assets (whoosh / riser / impact) into mono 44.1kHz PCM
 * and mixes EVERY SfxCue at its EXACT millisecond timestamp into a single lightweight WAV file
 * fed as an independent audio sequence into Media3 Transformer.
 *
 * Fixes the v3/v4 limitation where only the first SFX cue played at t=0!
 */
class SfxTrackMixer(private val context: Context) {

    fun buildMixedSfxWav(totalDurationMs: Long, cues: List<SfxCue>, outFile: File): File? {
        if (cues.isEmpty() || totalDurationMs <= 500L) return null
        // 44.1kHz stereo matches bundled .m4a music tracks cleanly inside Media3 Transformer AudioMixer!
        val targetRate = 44100
        val maxDurMs = totalDurationMs.coerceAtMost(120_000L) // cap 2 min (~20 MB max for stereo PCM)
        val totalSamples = ((maxDurMs * targetRate) / 1000L).toInt()
        if (totalSamples <= 0) return null

        val pcmCache = mutableMapOf<String, ShortArray>()
        val mix = FloatArray(totalSamples)
        var placedAny = false

        for (cue in cues) {
            val resName = when (cue.sfxType) {
                "whoosh" -> "sfx_whoosh"
                "riser" -> "sfx_riser"
                "impact" -> "sfx_impact"
                else -> continue
            }
            val clipPcm = pcmCache.getOrPut(resName) {
                decodeRawResToMonoPcm(resName, targetRate)
            }
            if (clipPcm.isEmpty()) continue

            val startSample = ((cue.timestampMs.coerceAtLeast(0L) * targetRate) / 1000L).toInt()
            if (startSample >= totalSamples) continue
            val vol = cue.volume.coerceIn(0f, 0.85f)
            val copyLen = minOf(clipPcm.size, totalSamples - startSample)
            for (i in 0 until copyLen) {
                mix[startSample + i] += (clipPcm[i].toFloat() / 32768f) * vol
            }
            placedAny = true
        }

        if (!placedAny) return null
        if (outFile.exists()) outFile.delete()
        writeWav16Stereo(outFile, targetRate, mix)
        return outFile
    }

    private fun decodeRawResToMonoPcm(resName: String, targetRate: Int): ShortArray {
        val resId = context.resources.getIdentifier(resName, "raw", context.packageName)
        if (resId == 0) return ShortArray(0)
        // Copy raw resource to real cache file for 100% reliable MediaExtractor decoding on all Android versions
        val cacheDir = File(context.cacheDir, "audio_cache").apply { mkdirs() }
        val rawFile = File(cacheDir, "$resName.m4a")
        if (!rawFile.exists() || rawFile.length() < 64L) {
            context.resources.openRawResource(resId).use { inp ->
                FileOutputStream(rawFile).use { out -> inp.copyTo(out) }
            }
        }

        val extractor = MediaExtractor()
        val rawSamples = ArrayList<Short>()
        var srcRate = 44100
        var channels = 2

        try {
            extractor.setDataSource(rawFile.absolutePath)
            var trackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    trackIdx = i; format = f; break
                }
            }
            if (trackIdx < 0 || format == null) return ShortArray(0)
            extractor.selectTrack(trackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inDone = false
            var outDone = false
            try {
                while (!outDone) {
                    if (!inDone) {
                        val inIdx = codec.dequeueInputBuffer(8000L)
                        if (inIdx >= 0) {
                            val buf = codec.getInputBuffer(inIdx)!!
                            val read = extractor.readSampleData(buf, 0)
                            if (read < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 8000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val frameBytes = channels * 2
                            while (outBuf.remaining() >= frameBytes) {
                                var sum = 0
                                for (c in 0 until channels) sum += outBuf.short.toInt()
                                rawSamples.add((sum / channels).toShort())
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inDone) {
                        outDone = true
                    }
                }
            } finally {
                try { codec.stop() } catch (_: Exception) { }
                try { codec.release() } catch (_: Exception) { }
            }
        } catch (_: Exception) {
            return ShortArray(0)
        } finally {
            try { extractor.release() } catch (_: Exception) { }
        }

        if (rawSamples.isEmpty()) return ShortArray(0)
        if (srcRate == targetRate) return rawSamples.toShortArray()

        // Linear resample to targetRate
        val ratio = srcRate.toFloat() / targetRate.toFloat()
        val outLen = (rawSamples.size / ratio).toInt().coerceAtLeast(1)
        return ShortArray(outLen) { i ->
            val srcPos = (i * ratio).toInt().coerceIn(0, rawSamples.lastIndex)
            rawSamples[srcPos]
        }
    }

    private fun writeWav16Stereo(file: File, sampleRate: Int, monoSamples: FloatArray) {
        val channels = 2
        val dataBytes = monoSamples.size * channels * 2
        val byteBuf = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        byteBuf.put("RIFF".toByteArray())
        byteBuf.putInt(36 + dataBytes)
        byteBuf.put("WAVE".toByteArray())
        byteBuf.put("fmt ".toByteArray())
        byteBuf.putInt(16) // PCM chunk size
        byteBuf.putShort(1) // PCM format
        byteBuf.putShort(channels.toShort()) // Stereo
        byteBuf.putInt(sampleRate)
        byteBuf.putInt(sampleRate * channels * 2) // byte rate
        byteBuf.putShort((channels * 2).toShort()) // block align
        byteBuf.putShort(16) // bits per sample
        byteBuf.put("data".toByteArray())
        byteBuf.putInt(dataBytes)

        FileOutputStream(file).use { fos ->
            fos.write(byteBuf.array())
            val outChunk = ByteBuffer.allocate(minOf(16384, dataBytes.coerceAtLeast(4))).order(ByteOrder.LITTLE_ENDIAN)
            for (s in monoSamples) {
                val clamped = s.coerceIn(-0.98f, 0.98f)
                val v = (clamped * 32767f).toInt().toShort()
                if (outChunk.remaining() < 4) {
                    fos.write(outChunk.array(), 0, outChunk.position())
                    outChunk.clear()
                }
                outChunk.putShort(v)
                outChunk.putShort(v)
            }
            if (outChunk.position() > 0) {
                fos.write(outChunk.array(), 0, outChunk.position())
            }
        }
        // Ensure WAV header matches written byte length
        try {
            RandomAccessFile(file, "rw").use { raf ->
                val actualData = (file.length() - 44L).coerceAtLeast(0L).toInt()
                raf.seek(4)
                raf.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(36 + actualData).array())
                raf.seek(40)
                raf.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(actualData).array())
            }
        } catch (_: Exception) {
            // safe ignore
        }
    }
}
