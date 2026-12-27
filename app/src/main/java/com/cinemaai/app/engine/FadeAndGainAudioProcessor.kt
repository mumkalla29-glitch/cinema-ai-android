package com.cinemaai.app.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Studio 16-bit PCM audio processor applying:
 * - Constant volume gain (e.g., ducking original clip audio under soundtrack)
 * - Smooth fade-in and fade-out ramps so cuts and endings never pop or click
 */
@OptIn(UnstableApi::class)
class FadeAndGainAudioProcessor(
    private val baseGain: Float = 1.0f,
    private val totalDurationMs: Long = 0L,
    private val fadeInMs: Long = 0L,
    private val fadeOutMs: Long = 0L
) : BaseAudioProcessor() {

    private var sampleRate = 48000
    private var channelCount = 2
    private var processedFrames: Long = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000)
        channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        processedFrames = 0L
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val bytesPerFrame = channelCount * 2
        val frameCount = remaining / bytesPerFrame
        val outBuf = replaceOutputBuffer(remaining).order(ByteOrder.nativeOrder())

        val totalFrames = (totalDurationMs * sampleRate) / 1000L
        val fadeInFrames = ((fadeInMs * sampleRate) / 1000L).coerceAtLeast(0L)
        val fadeOutFrames = ((fadeOutMs * sampleRate) / 1000L).coerceAtLeast(0L)

        for (f in 0 until frameCount) {
            val frameIdx = processedFrames + f
            var env = baseGain
            if (fadeInFrames > 0L && frameIdx < fadeInFrames) {
                val t = frameIdx.toFloat() / fadeInFrames.toFloat()
                env *= t.coerceIn(0f, 1f)
            }
            if (fadeOutFrames > 0L && totalFrames > fadeOutFrames) {
                val rem = totalFrames - frameIdx
                if (rem <= fadeOutFrames) {
                    val t = (rem.toFloat() / fadeOutFrames.toFloat()).coerceIn(0f, 1f)
                    env *= t
                }
            }

            for (ch in 0 until channelCount) {
                if (inputBuffer.remaining() >= 2) {
                    val sample = inputBuffer.short.toFloat()
                    val scaled = (sample * env).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    outBuf.putShort(scaled.toShort())
                }
            }
        }
        // Drain any leftover odd byte safely
        while (inputBuffer.hasRemaining()) {
            outBuf.put(inputBuffer.get())
        }
        processedFrames += frameCount
        outBuf.flip()
    }

    override fun onFlush() {
        processedFrames = 0L
    }
}
