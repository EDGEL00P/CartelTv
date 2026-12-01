@file:UnstableApi

package com.carteltv.tv.engine.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow

/** The night-mode curve: whispers come up, blasts come down, and nothing leaves louder than [CEILING]. */
internal object NightMode {
    /** Full scale is 1. Below this (−30 dBFS) a sound only gets the make-up gain. */
    const val THRESHOLD = 0.031622777f

    /** Above the threshold every 4 dB in is 1 dB out. */
    const val RATIO = 4f

    /** +12 dB on everything, so the quiet half of the mix is heard at a low volume. */
    const val MAKEUP = 3.9810717f

    /** What a full-scale peak leaves as (≈ −10.5 dBFS): the loudest the output of in-range PCM can be. */
    val CEILING = gain(1f)

    /** How long the gain takes to come most of the way back up after a loud moment. */
    const val RELEASE_SECONDS = 0.25f

    /** The low-frequency effects channel loses another 6 dB: the rumble is what carries through walls. */
    const val LFE_TRIM = 0.5f

    /** Where the LFE sits in a decoded 5.1 / 6.1 / 7.1 frame (L R C LFE …); narrower frames carry none. */
    const val LFE_CHANNEL = 3
    const val LFE_MIN_CHANNELS = 6

    /** The gain a signal peaking at [level] plays at. */
    fun gain(level: Float): Float = if (level <= THRESHOLD) MAKEUP else MAKEUP * (level / THRESHOLD).pow(1f / RATIO - 1f)

    /** What the level follower keeps of itself each sample at [sampleRate] while the sound is falling. */
    fun releaseCoefficient(sampleRate: Int): Float = exp(-1f / (RELEASE_SECONDS * sampleRate))
}

/**
 * Night mode: a compressor on decoded PCM. One gain for the whole frame, so the mix keeps its balance; it
 * follows the loudest channel, dropping the instant a peak arrives and easing back over [NightMode.RELEASE_SECONDS].
 */
class NightModeProcessor : BaseAudioProcessor() {
    private var channels = 0
    private var isFloat = false
    private var release = 0f
    private var level = 0f

    @Throws(AudioProcessor.UnhandledAudioFormatException::class)
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        channels = inputAudioFormat.channelCount
        isFloat = encoding == C.ENCODING_PCM_FLOAT
        release = NightMode.releaseCoefficient(inputAudioFormat.sampleRate)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val sampleBytes = if (isFloat) 4 else 2
        val frameBytes = channels * sampleBytes
        val base = inputBuffer.position()
        // Whole frames only: a partial frame left at the end waits for the rest of it.
        val frames = if (frameBytes <= 0) 0 else inputBuffer.remaining() / frameBytes
        val out = replaceOutputBuffer(frames * frameBytes).order(inputBuffer.order())
        val lfe = if (channels >= NightMode.LFE_MIN_CHANNELS) NightMode.LFE_CHANNEL else -1
        for (frame in 0 until frames) {
            val at = base + frame * frameBytes
            var peak = 0f
            for (ch in 0 until channels) peak = maxOf(peak, abs(sample(inputBuffer, at + ch * sampleBytes)))
            level = maxOf(peak, level * release)
            val gain = NightMode.gain(level)
            for (ch in 0 until channels) {
                val v = sample(inputBuffer, at + ch * sampleBytes) * gain * (if (ch == lfe) NightMode.LFE_TRIM else 1f)
                if (isFloat) out.putFloat(v) else out.putShort((v * FULL_SCALE_16).toInt().coerceIn(-32768, 32767).toShort())
            }
        }
        inputBuffer.position(base + frames * frameBytes)
        out.flip()
    }

    /** The sample at [index], full scale as 1. */
    private fun sample(
        buffer: ByteBuffer,
        index: Int,
    ): Float = if (isFloat) buffer.getFloat(index) else buffer.getShort(index) / FULL_SCALE_16

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        level = 0f
    }

    override fun onReset() {
        channels = 0
        level = 0f
    }

    private companion object {
        const val FULL_SCALE_16 = 32768f
    }
}
