package com.cinemaai.app.engine

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.cinemaai.app.model.MusicAnalysis
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Section 10: Real On-Device PCM Audio Beat Sync Analyzer.
 * Decodes up to 35s of any built-in or user-imported audio track using MediaExtractor+MediaCodec
 * to extract real RMS energy envelope, onset flux, BPM, beats, downbeats, quiet sections,
 * beat drop timestamp, and normalized waveform bars for the Timeline UI.
 */
class MusicBeatAnalyzer(private val context: Context) {

    fun analyzeTrack(uri: Uri, uriKey: String, bpmHint: Int = 100): MusicAnalysis {
        return try {
            decodeAndAnalyze(uri, uriKey, bpmHint)
        } catch (_: Exception) {
            // Safe deterministic beat grid fallback if codec can't decode unusual format
            fallbackBeatGrid(uriKey, 30_000L, bpmHint.coerceIn(70, 150))
        }
    }

    private fun decodeAndAnalyze(uri: Uri, uriKey: String, bpmHint: Int): MusicAnalysis {
        val extractor = MediaExtractor()
        val energyFrames = mutableListOf<Float>()
        var sampleRate = 44100
        var channels = 2
        var durationMs = 0L

        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    format = f
                    break
                }
            }
            if (audioTrackIdx < 0 || format == null) {
                return fallbackBeatGrid(uriKey, 30_000L, bpmHint)
            }

            extractor.selectTrack(audioTrackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            durationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1000L else 30_000L

            val hopMs = 25L // 40 envelope frames/sec
            val samplesPerHop = ((sampleRate * hopMs) / 1000L).toInt().coerceAtLeast(256)
            var accSq = 0.0
            var accCount = 0

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val bufInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val maxDecodeUs = 60_000_000L // V11.0: decode up to 60s for accurate phone-music beat & drop analysis

            try {
                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(8000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val read = extractor.readSampleData(inBuf, 0)
                            if (read < 0 || extractor.sampleTime > maxDecodeUs) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufInfo, 8000L)
                    if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufInfo.size > 0) {
                            outBuf.position(bufInfo.offset)
                            outBuf.limit(bufInfo.offset + bufInfo.size)
                            val frameBytes = channels * 2
                            while (outBuf.remaining() >= frameBytes) {
                                var mono = 0f
                                for (c in 0 until channels) {
                                    mono += outBuf.short.toFloat() / 32768f
                                }
                                mono /= channels.toFloat()
                                accSq += (mono * mono)
                                accCount++
                                if (accCount >= samplesPerHop) {
                                    energyFrames.add(sqrt(accSq / accCount).toFloat())
                                    accSq = 0.0
                                    accCount = 0
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                        outputDone = true
                    }
                }
            } finally {
                try { codec.stop() } catch (_: Exception) { }
                try { codec.release() } catch (_: Exception) { }
            }
        } finally {
            try { extractor.release() } catch (_: Exception) { }
        }

        if (energyFrames.size < 20) {
            return fallbackBeatGrid(uriKey, durationMs.coerceAtLeast(10_000L), bpmHint)
        }

        val hopMs = 25L
        val maxE = (energyFrames.maxOrNull() ?: 1f).coerceAtLeast(0.001f)
        val normEnergy = energyFrames.map { (it / maxE).coerceIn(0f, 1f) }

        // librosa-inspired (ISC) log-compressed onset strength envelope (handles quiet + loud passages fairly!)
        val logEnergy = FloatArray(normEnergy.size) { i -> kotlin.math.ln(1f + 9f * normEnergy[i]) }
        val onset = FloatArray(normEnergy.size)
        for (i in 1 until logEnergy.size) {
            onset[i] = max(0f, logEnergy[i] - logEnergy[i - 1])
        }
        val maxOnset = (onset.maxOrNull() ?: 1f).coerceAtLeast(0.001f)
        for (i in onset.indices) onset[i] = (onset[i] / maxOnset).coerceIn(0f, 1f)

        // librosa-style autocorrelation BPM estimation WITH Gaussian log-tempo prior (reduces half/double-time errors!)
        val priorCenter = 112.0
        val priorSigmaOctaves = 0.65
        var bestBpm = bpmHint.coerceIn(70, 150)
        var bestScore = -1f
        for (bpm in 70..160 step 2) {
            val lag = ((60_000f / bpm) / hopMs).toInt().coerceAtLeast(8)
            if (lag >= onset.size) continue
            var sum = 0f
            var cnt = 0
            for (i in 0 until onset.size - lag) {
                sum += onset[i] * onset[i + lag]
                cnt++
            }
            val rawCorr = if (cnt > 0) sum / cnt else 0f
            val logDist = kotlin.math.log2(bpm.toDouble() / priorCenter)
            val tempoPrior = kotlin.math.exp(-0.5 * (logDist / priorSigmaOctaves) * (logDist / priorSigmaOctaves)).toFloat()
            val score = rawCorr * (0.45f + 0.55f * tempoPrior)
            if (score > bestScore) {
                bestScore = score
                bestBpm = bpm
            }
        }

        // librosa-style adaptive local-mean/median peak picking (prevents missing soft downbeats or double-triggering drops!)
        val minGapMs = ((60_000f / bestBpm) * 0.68f).toLong().coerceAtLeast(280L)
        val winHalf = 10 // ±250ms local window
        val beats = mutableListOf<Long>()
        var lastBeatMs = -minGapMs
        for (i in 1 until onset.size - 1) {
            val tMs = i * hopMs
            val lo = max(0, i - winHalf)
            val hi = minOf(onset.lastIndex, i + winHalf)
            var localSum = 0f
            for (j in lo..hi) localSum += onset[j]
            val localMean = localSum / (hi - lo + 1)
            val adaptiveThresh = (localMean * 1.48f + 0.055f).coerceAtLeast(0.08f)
            if (onset[i] >= adaptiveThresh && onset[i] >= onset[i - 1] && onset[i] >= onset[i + 1] && (tMs - lastBeatMs) >= minGapMs) {
                beats.add(tMs)
                lastBeatMs = tMs
            }
        }

        // If very ambient track had sparse beats, synthesize clean phase grid at detected BPM
        val finalBeats = if (beats.size >= 6) beats else buildGrid(durationMs.coerceAtLeast(15_000L), bestBpm)
        val downbeats = finalBeats.filterIndexed { idx, _ -> idx % 4 == 0 }

        // Detect Beat Drop (biggest sustained energy jump)
        var dropMs = (durationMs * 0.35f).toLong()
        var bestJump = 0f
        val win = 24 // 0.6s
        if (normEnergy.size > win * 2) {
            for (i in win until normEnergy.size - win) {
                val before = normEnergy.subList(i - win, i).average().toFloat()
                val after = normEnergy.subList(i, i + win).average().toFloat()
                val jump = after - before
                if (jump > bestJump) {
                    bestJump = jump
                    dropMs = i * hopMs
                }
            }
        }

        // Quiet sections (low energy spans > 1.5s)
        val quietSections = mutableListOf<Pair<Long, Long>>()
        var qStart = -1L
        for (i in normEnergy.indices) {
            if (normEnergy[i] < 0.25f) {
                if (qStart < 0) qStart = i * hopMs
            } else if (qStart >= 0) {
                val qEnd = i * hopMs
                if (qEnd - qStart >= 1500L) quietSections.add(qStart to qEnd)
                qStart = -1L
            }
        }

        // Downsample to 64 bars for smooth Timeline waveform display
        val bars = 64
        val waveform = List(bars) { b ->
            val s = (b * normEnergy.size) / bars
            val e = (((b + 1) * normEnergy.size) / bars).coerceAtLeast(s + 1).coerceAtMost(normEnergy.size)
            normEnergy.subList(s, e).maxOrNull() ?: 0.2f
        }

        return MusicAnalysis(
            uriKey = uriKey,
            bpm = bestBpm,
            durationMs = durationMs.coerceAtLeast(1000L),
            beatTimestampsMs = finalBeats,
            downbeatTimestampsMs = downbeats,
            dropTimestampMs = dropMs,
            quietSectionsMs = quietSections,
            waveformPeaks = waveform,
            analyzedRealPcm = true
        )
    }

    private fun buildGrid(durationMs: Long, bpm: Int): List<Long> {
        val step = (60_000f / bpm.coerceIn(60, 180)).toLong().coerceAtLeast(320L)
        val out = mutableListOf<Long>()
        var t = 0L
        while (t < durationMs) {
            out.add(t)
            t += step
        }
        return out
    }

    private fun fallbackBeatGrid(uriKey: String, durationMs: Long, bpm: Int): MusicAnalysis {
        val beats = buildGrid(durationMs, bpm)
        val wave = List(64) { i ->
            val x = i / 64f
            (0.32f + 0.55f * abs(kotlin.math.sin(x * Math.PI * 6.0)).toFloat()).coerceIn(0.15f, 0.98f)
        }
        return MusicAnalysis(
            uriKey = uriKey,
            bpm = bpm,
            durationMs = durationMs,
            beatTimestampsMs = beats,
            downbeatTimestampsMs = beats.filterIndexed { idx, _ -> idx % 4 == 0 },
            dropTimestampMs = (durationMs * 0.35f).toLong(),
            quietSectionsMs = emptyList(),
            waveformPeaks = wave,
            analyzedRealPcm = false
        )
    }
}
