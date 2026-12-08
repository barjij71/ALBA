package com.alba.voice.audio

import kotlin.math.sqrt

/**
 * Turns raw PCM16 samples into a normalized level in [0f, 1f].
 *
 * Pure math, kept separate from the recorder so the voice screen's ring
 * and waveform are driven by real measured amplitude — and so this is
 * unit-testable without a microphone.
 */
object AmplitudeCalculator {

    /**
     * Root-mean-square level of the first [count] samples of [samples],
     * scaled so a loud sustained signal approaches 1f. Empty input is 0f.
     */
    fun rmsLevel(samples: ShortArray, count: Int = samples.size): Float {
        val n = count.coerceIn(0, samples.size)
        if (n == 0) return 0f
        var sumSquares = 0.0
        for (i in 0 until n) {
            val v = samples[i].toDouble() / Short.MAX_VALUE
            sumSquares += v * v
        }
        val rms = sqrt(sumSquares / n)
        // RMS of a full-scale sine is ~0.707; scale up and clamp.
        return (rms * 1.6).toFloat().coerceIn(0f, 1f)
    }

    /** Peak level of the first [count] samples, in [0f, 1f]. */
    fun peakLevel(samples: ShortArray, count: Int = samples.size): Float {
        val n = count.coerceIn(0, samples.size)
        var peak = 0
        for (i in 0 until n) {
            val v = kotlin.math.abs(samples[i].toInt())
            if (v > peak) peak = v
        }
        return (peak.toFloat() / Short.MAX_VALUE).coerceIn(0f, 1f)
    }
}
