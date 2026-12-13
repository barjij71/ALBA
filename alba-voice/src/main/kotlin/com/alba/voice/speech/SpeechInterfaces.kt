package com.alba.voice.speech

import kotlinx.coroutines.flow.Flow

/** Events from one listening session. */
sealed interface SttEvent {
    /** Live loudness 0f..1f for the voice ring. */
    data class Level(val amplitude: Float) : SttEvent

    /** A partial (still-changing) recognition hypothesis. */
    data class Partial(val text: String) : SttEvent

    /** The final recognized text for this session. */
    data class Final(val text: String) : SttEvent

    /** Recognition could not proceed; [reason] says why, honestly. */
    data class Error(val reason: String) : SttEvent
}

/**
 * Speech-to-text seam. [listen] emits level/partial events and
 * exactly one terminal event (Final or Error) per session.
 */
interface SpeechToText {
    fun listen(): Flow<SttEvent>
    fun stopListening()
}

/** Events from one spoken utterance. */
sealed interface TtsEvent {
    data object Started : TtsEvent
    data object Done : TtsEvent

    /**
     * Speech failed. [afterAudio] is true when some of the
     * reply was already heard before the failure — a fallback
     * voice must not re-speak what he already heard.
     */
    data class Error(val reason: String, val afterAudio: Boolean = false) : TtsEvent
}

/** Text-to-speech seam. [speak] completes its flow with Done or Error. */
interface TextToSpeech {
    fun speak(text: String): Flow<TtsEvent>
    fun stopSpeaking()
}

/** Where a recognized utterance goes for its reply (the AI engine). */
fun interface ReplyProvider {
    suspend fun replyTo(userText: String): String
}

/**
 * Streaming reply seam: [onPartial] receives the reply-so-far
 * as the engine writes it, so speech can start on the first
 * complete sentence instead of waiting for the whole reply.
 * Returns the full reply text.
 */
interface StreamingReplyProvider {
    suspend fun replyStreaming(
        userText: String,
        onPartial: suspend (String) -> Unit,
    ): String
}
