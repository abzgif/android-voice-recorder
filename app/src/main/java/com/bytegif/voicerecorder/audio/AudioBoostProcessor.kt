package com.bytegif.voicerecorder.audio

import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Applies real-time volume gain to 16-bit PCM samples with a smooth
 * soft-clipping limiter to prevent harsh digital distortion.
 */
object AudioBoostProcessor {

    private const val LIMITER_KNEE = 0.80f
    private const val LIMITER_HEADROOM = 1.0f - LIMITER_KNEE

    /**
     * Boosts [samples] in place by [gain] and returns the post-boost
     * normalized RMS amplitude in [0f, 1f] for UI level metering.
     */
    fun processInPlace(samples: ShortArray, count: Int, gain: Float): Float {
        if (count <= 0) return 0f

        val safeGain = gain.coerceIn(1.0f, 5.0f)
        var sumSquares = 0.0

        for (i in 0 until count) {
            val normalized = samples[i] / 32768.0f
            val amplified = normalized * safeGain
            val limited = softLimit(amplified)

            sumSquares += limited * limited

            val pcm = (limited * 32767.0f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            samples[i] = pcm.toShort()
        }

        val rms = sqrt(sumSquares / count).toFloat()
        return rms.coerceIn(0f, 1f)
    }

    private fun softLimit(value: Float): Float {
        val magnitude = abs(value)
        if (magnitude <= LIMITER_KNEE) return value

        val excess = (magnitude - LIMITER_KNEE) / LIMITER_HEADROOM
        val compressed = LIMITER_KNEE + LIMITER_HEADROOM * tanh(excess.toDouble()).toFloat()
        return compressed * sign(value)
    }
}
