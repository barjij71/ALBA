package com.alba.assistant.ui.voice

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alba.assistant.AppGraph
import com.alba.memory.ChatMessage
import com.alba.memory.MessageAuthor
import com.alba.voice.session.VoiceSessionController
import com.alba.voice.session.VoiceUiState
import com.alba.voice.speech.AndroidSpeechToText
import com.alba.voice.speech.AndroidTextToSpeech
import com.alba.voice.speech.ReplyProvider
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.StateFlow

/**
 * Owns the voice session for the voice screen: the device's
 * real recognizer and speech engine, driven by
 * [VoiceSessionController], with replies served by the app's
 * engine graph. Every heard utterance and every spoken reply
 * also lands in the shared conversation store, so the chat
 * screen shows the same conversation.
 */
class VoiceViewModel(
    context: Context,
    private val graph: AppGraph,
) : ViewModel() {

    // Recognition follows his VOICE, not his menus: Darija by
    // default, changeable in Settings (VoiceStore).
    private val recognitionTag = com.alba.assistant.settings.VoiceStore(context).recognitionTag()

    // Her ears: with a Gemini key, recognition is Gemini
    // transcription — it understands Moroccan Darija, which
    // the device recognizer provably does not (error 11 on
    // Hassan's phone). Without the key, the device recognizer
    // remains as the honest fallback.
    private val speechToText: com.alba.voice.speech.SpeechToText =
        if (graph.vault.has(com.alba.assistant.data.KeystoreVault.KEY_GEMINI)) {
            com.alba.voice.speech.CloudSpeechToText(
                capture = com.alba.voice.audio.MicLevelRecorder(),
                transcriber = { pcm, rate -> graph.geminiTranscriber.transcribe(pcm, rate) },
            )
        } else {
            AndroidSpeechToText(
                context.applicationContext,
                languageTag = recognitionTag,
            )
        }

    // Her real voice when a Gemini key exists — the provider's
    // synthesized speech, not the phone's built-in engine. The
    // device engine remains only as the honest fallback.
    private val textToSpeech: com.alba.voice.speech.TextToSpeech =
        if (graph.vault.has(com.alba.assistant.data.KeystoreVault.KEY_GEMINI)) {
            com.alba.voice.speech.CloudTextToSpeech(
                synthesizer = { text -> graph.geminiSpeech.synthesize(text) },
                player = com.alba.voice.speech.AndroidPcmPlayer(),
                sampleRate = com.alba.ai.GeminiSpeechSynthesizer.SAMPLE_RATE,
            )
        } else {
            AndroidTextToSpeech(
                context.applicationContext,
                language = Locale.forLanguageTag(recognitionTag),
            )
        }

    private val replyProvider = ReplyProvider { userText ->
        val sessionId = graph.sessionManager.requireCurrentSession().id
        appendToConversation(sessionId, MessageAuthor.USER, userText)
        val reply = try {
            // The reply language is pinned to the recognition
            // language: a Darija call is answered in Arabic
            // alone, never in a mix.
            graph.answerLastUserMessage(sessionId, replyLanguageTag = recognitionTag)
        } catch (e: com.alba.ai.EngineException) {
            if (e.message == AppGraph.TOOL_APPROVAL_REQUIRED) {
                // Said aloud, in his language: the gate is real
                // and she names it instead of bypassing it.
                context.getString(com.alba.assistant.R.string.chat_tool_needs_approval)
            } else if (e.message == com.alba.ai.RateLimits.RATE_LIMITED) {
                // Said aloud, in his language: the engine is at
                // its momentary limit — a short human sentence,
                // never the provider's raw log.
                context.getString(com.alba.assistant.R.string.chat_rate_limited)
            } else {
                throw e
            }
        }
        appendToConversation(sessionId, MessageAuthor.ALBA, reply)
        reply
    }

    private val controller = VoiceSessionController(
        speechToText = speechToText,
        textToSpeech = textToSpeech,
        replyProvider = replyProvider,
        scope = viewModelScope,
    )

    val state: StateFlow<VoiceUiState> = controller.state

    fun pushToTalk() = controller.pushToTalk()

    /** Release of the PTT button: finalize what was heard so far. */
    fun finishListening() = speechToText.stopListening()

    fun startLive() = controller.startLive()

    fun stopAll() = controller.stop()

    private fun appendToConversation(sessionId: String, author: MessageAuthor, text: String) {
        graph.conversationStore.append(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                author = author,
                text = text,
                timestampEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    override fun onCleared() {
        controller.stop()
        super.onCleared()
    }
}
