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
 *
 * Responsiveness (Hassan's hardening order, 2026-12-08): the
 * reply is split into sentences and each sentence is
 * synthesized and played in turn, so ALBA starts speaking on
 * the FIRST sentence while the rest is still being made —
 * she never waits for a whole paragraph to render. A stop
 * ends the current chunk AND the queue behind it.
 */
class CloudTextToSpeech(
    private val synthesizer: suspend (String) -> ByteArray,
    private val player: PcmPlayer,
    private val sampleRate: Int = 24_000,
) : TextToSpeech {

    @Volatile
    private var stopped = false

    override fun speak(text: String): Flow<TtsEvent> = flow {
        stopped = false
        emit(TtsEvent.Started)
        var playedAny = false
        try {
            val chunks = splitIntoSentences(text)
            if (chunks.isEmpty()) {
                emit(TtsEvent.Error("There is nothing to say"))
                return@flow
            }
            for (chunk in chunks) {
                if (stopped) break
                val pcm = synthesizer(chunk)
                if (pcm.isEmpty()) {
                    emit(
                        TtsEvent.Error(
                            "The voice engine returned no audio",
                            afterAudio = playedAny,
                        ),
                    )
                    return@flow
                }
                if (stopped) break
                player.play(pcm, sampleRate)
                playedAny = true
            }
            emit(TtsEvent.Done)
        } catch (e: Exception) {
            emit(TtsEvent.Error(e.message ?: "The voice engine failed", afterAudio = playedAny))
        }
    }

    override fun stopSpeaking() {
        stopped = true
        player.stop()
    }

    companion object {
        private const val MAX_CHUNK_CHARS = 240

        /**
         * Sentence-sized chunks: split after ., !, ?, ؟, … and
         * newlines; merge fragments that are too short to stand
         * alone; hard-split over-long sentences at a space.
         */
        fun splitIntoSentences(text: String): List<String> {
            val sentences = mutableListOf<String>()
            val current = StringBuilder()
            fun flush() {
                val piece = current.toString().trim()
                if (piece.isNotEmpty()) sentences.add(piece)
                current.clear()
            }
            for (ch in text) {
                current.append(ch)
                if (ch in ".!?؟…\n") flush()
            }
            flush()
            val merged = mutableListOf<String>()
            for (sentence in sentences) {
                // Only a tiny orphan fragment («واخا.», "Yes.")
                // joins the next sentence; a real first sentence
                // stands alone so she starts speaking at once.
                if (merged.isNotEmpty() && merged.last().length < 8) {
                    merged[merged.lastIndex] = merged.last() + " " + sentence
                } else {
                    merged.add(sentence)
                }
            }
            return merged.flatMap { splitLong(it) }
        }

        private fun splitLong(sentence: String): List<String> {
            if (sentence.length <= MAX_CHUNK_CHARS) return listOf(sentence)
            val parts = mutableListOf<String>()
            var rest = sentence
            while (rest.length > MAX_CHUNK_CHARS) {
                val cut = rest.lastIndexOf(' ', MAX_CHUNK_CHARS).takeIf { it > 40 }
                    ?: MAX_CHUNK_CHARS
                parts.add(rest.substring(0, cut).trim())
                rest = rest.substring(cut).trim()
            }
            if (rest.isNotEmpty()) parts.add(rest)
            return parts
        }
    }
}

/**
 * Two voices, one promise: she speaks. The primary (her cloud
 * voice) goes first; when it fails BEFORE any audio was heard
 * — a quota wall, a model the account cannot reach, a network
 * cut — the fallback (the phone's own engine) says the same
 * reply instead of leaving her mute, which is exactly the
 * failure Hassan hit on 2026-12-09: the answer sat in chat,
 * spoken by no one. A failure after some audio already played
 * is NOT retried on the second voice (he would hear the first
 * half twice); it surfaces as the error it is.
 */
class FallbackTextToSpeech(
    private val primary: TextToSpeech,
    private val fallback: TextToSpeech,
) : TextToSpeech {

    override fun speak(text: String): Flow<TtsEvent> = flow {
        var failure: TtsEvent.Error? = null
        primary.speak(text).collect { event ->
            if (event is TtsEvent.Error) {
                failure = event
            } else {
                emit(event)
            }
        }
        val failed = failure ?: return@flow
        if (failed.afterAudio) {
            emit(failed)
            return@flow
        }
        fallback.speak(text).collect { event -> emit(event) }
    }

    override fun stopSpeaking() {
        primary.stopSpeaking()
        fallback.stopSpeaking()
    }
}
