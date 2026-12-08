package com.alba.voice.audio

/**
 * Microphone capture seam: reports the live level of every
 * buffer and — when a chunk sink is given — hands over a copy
 * of the raw PCM16 samples (16 kHz mono). Level-only users
 * (the original metering path) pass no sink and pay nothing.
 */
interface PcmCapture {
    fun start(
        onLevel: (Float) -> Unit,
        onChunk: ((ShortArray, Int) -> Unit)? = null,
    )

    fun stop()
}
