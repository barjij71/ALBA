package com.alba.voice.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * Plays raw PCM through the device's audio output. Streaming
 * writes in small chunks so [stop] interrupts speech promptly
 * — that prompt stop is what makes barge-in feel real.
 */
interface PcmPlayer {
    suspend fun play(pcm: ByteArray, sampleRate: Int)
    fun stop()
}

/** [PcmPlayer] over Android's [AudioTrack]. */
class AndroidPcmPlayer : PcmPlayer {

    @Volatile
    private var stopped = false

    override suspend fun play(pcm: ByteArray, sampleRate: Int) = withContext(Dispatchers.IO) {
        stopped = false
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setBufferSizeInBytes(maxOf(minBuffer, CHUNK_BYTES))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        try {
            track.play()
            var offset = 0
            while (offset < pcm.size && !stopped) {
                val length = minOf(CHUNK_BYTES, pcm.size - offset)
                val written = track.write(pcm, offset, length)
                if (written < 0) break
                offset += written
            }
            if (!stopped) {
                // Let the tail drain before reporting completion.
                val remainingMs = ((pcm.size - offset).coerceAtLeast(0) / 2 * 1000L) / sampleRate
                if (remainingMs > 0) Thread.sleep(remainingMs)
            }
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    }

    override fun stop() {
        stopped = true
    }

    private companion object {
        const val CHUNK_BYTES = 8_192
    }
}

/**
 * Text-to-speech backed by a cloud synthesizer (a provider's
 * real voice) instead of the phone's built-in engine. The
 * synthesizer is a seam so the class is unit-testable and the
 * provider can change without touching the voice session.
 */
class CloudTextToSpeech(
    private val synthesizer: suspend (String) -> ByteArray,
    private val player: PcmPlayer,
    private val sampleRate: Int = 24_000,
) : TextToSpeech {

    override fun speak(text: String): Flow<TtsEvent> = flow {
        emit(TtsEvent.Started)
        try {
            val pcm = synthesizer(text)
            if (pcm.isEmpty()) {
                emit(TtsEvent.Error("The voice engine returned no audio"))
                return@flow
            }
            player.play(pcm, sampleRate)
            emit(TtsEvent.Done)
        } catch (e: Exception) {
            emit(TtsEvent.Error(e.message ?: "The voice engine failed"))
        }
    }

    override fun stopSpeaking() {
        player.stop()
    }
}
