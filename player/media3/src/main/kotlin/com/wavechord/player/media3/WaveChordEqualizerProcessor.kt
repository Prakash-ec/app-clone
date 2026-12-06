package com.wavechord.player.media3

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.wavechord.core.model.CrossfadeMath
import com.wavechord.core.model.EqualizerState
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin 5-band parametric biquad equalizer + soft-clipping limiter running inside Media3's
 * AudioSink pipeline. Shared identically across dual ExoPlayer decks during crossfades.
 */
@OptIn(UnstableApi::class)
class WaveChordEqualizerProcessor : BaseAudioProcessor() {

    private class BiquadCoeffs(
        var b0: Double = 1.0,
        var b1: Double = 0.0,
        var b2: Double = 0.0,
        var a1: Double = 0.0,
        var a2: Double = 0.0,
    )

    @Volatile
    private var state: EqualizerState = EqualizerState()

    @Volatile
    private var coeffsDirty = true

    private val coeffs = Array(BAND_COUNT) { BiquadCoeffs() }
    private var z1 = Array(BAND_COUNT) { DoubleArray(0) }
    private var z2 = Array(BAND_COUNT) { DoubleArray(0) }

    fun updateState(newState: EqualizerState) {
        state = newState
        coeffsDirty = true
    }

    fun currentState(): EqualizerState = state

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        val ch = inputAudioFormat.channelCount
        if (z1[0].size != ch) {
            z1 = Array(BAND_COUNT) { DoubleArray(ch) }
            z2 = Array(BAND_COUNT) { DoubleArray(ch) }
        }
        coeffsDirty = true
        return AudioFormat(inputAudioFormat.sampleRate, ch, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush() {
        for (b in 0 until BAND_COUNT) {
            z1[b].fill(0.0)
            z2[b].fill(0.0)
        }
    }

    override fun onReset() {
        onFlush()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val snapshot = state
        val inFormat = inputAudioFormat
        val channels = inFormat.channelCount.coerceAtLeast(1)
        val isFloatIn = inFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSampleIn = if (isFloatIn) 4 else 2
        val frameCount = remaining / (bytesPerSampleIn * channels)
        if (frameCount <= 0) return

        if (coeffsDirty) {
            recomputeCoefficients(inFormat.sampleRate.toDouble(), snapshot)
            coeffsDirty = false
        }

        val outBuf = replaceOutputBuffer(frameCount * channels * 2)
        val preampGain = CrossfadeMath.dbToLinear(snapshot.preampDb).toDouble()
        val activeEq = snapshot.enabled

        for (frame in 0 until frameCount) {
            for (ch in 0 until channels) {
                var sample = if (isFloatIn) {
                    inputBuffer.getFloat().toDouble()
                } else {
                    inputBuffer.getShort().toDouble() / 32768.0
                }

                if (activeEq) {
                    sample *= preampGain
                    for (b in 0 until BAND_COUNT) {
                        val c = coeffs[b]
                        val out = c.b0 * sample + z1[b][ch]
                        z1[b][ch] = c.b1 * sample - c.a1 * out + z2[b][ch]
                        z2[b][ch] = c.b2 * sample - c.a2 * out
                        sample = out
                    }
                    // Smooth soft-knee limiter prevents harsh 16-bit wraparound when boosting
                    if (sample > 0.92 || sample < -0.92) {
                        sample = tanh(sample)
                    }
                }

                val clamped = (sample * 32767.0).toInt().coerceIn(-32768, 32767)
                outBuf.putShort(clamped.toShort())
            }
        }
        outBuf.flip()
    }

    private fun recomputeCoefficients(sampleRate: Double, eq: EqualizerState) {
        if (sampleRate <= 0.0) return
        val freqs = EqualizerState.CENTER_FREQUENCIES_HZ
        for (b in 0 until BAND_COUNT) {
            val gainDb = eq.bandLevelsDb.getOrElse(b) { 0f }
                .coerceIn(EqualizerState.MIN_DB, EqualizerState.MAX_DB)
                .toDouble()
            val fc = freqs[b].toDouble().coerceAtMost(sampleRate * 0.45)
            coeffs[b] = when (b) {
                0 -> lowShelf(fc, gainDb, sampleRate)
                BAND_COUNT - 1 -> highShelf(fc, gainDb, sampleRate)
                else -> peakingEq(fc, gainDb, Q_PEAK, sampleRate)
            }
        }
    }

    private fun peakingEq(fc: Double, gainDb: Double, q: Double, fs: Double): BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc / fs
        val alpha = sin(w0) / (2.0 * q)
        val cosW0 = cos(w0)
        val a0 = 1.0 + alpha / a
        return BiquadCoeffs(
            b0 = (1.0 + alpha * a) / a0,
            b1 = (-2.0 * cosW0) / a0,
            b2 = (1.0 - alpha * a) / a0,
            a1 = (-2.0 * cosW0) / a0,
            a2 = (1.0 - alpha / a) / a0,
        )
    }

    private fun lowShelf(fc: Double, gainDb: Double, fs: Double): BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
        return BiquadCoeffs(
            b0 = (a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
            b1 = (2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
            b2 = (a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
            a1 = (-2.0 * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
            a2 = ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0,
        )
    }

    private fun highShelf(fc: Double, gainDb: Double, fs: Double): BiquadCoeffs {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / sqrt(2.0)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
        val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
        return BiquadCoeffs(
            b0 = (a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)) / a0,
            b1 = (-2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)) / a0,
            b2 = (a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)) / a0,
            a1 = (2.0 * ((a - 1.0) - (a + 1.0) * cosW0)) / a0,
            a2 = ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha) / a0,
        )
    }

    companion object {
        private const val BAND_COUNT = 5
        private const val Q_PEAK = 1.15
    }
}
