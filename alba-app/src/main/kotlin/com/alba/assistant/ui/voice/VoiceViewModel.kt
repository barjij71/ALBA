package com.alba.assistant.ui.voice

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alba.assistant.AppGraph
import com.alba.assistant.settings.LanguageStore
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

    private val languageTag = LanguageStore.current(context).tag

    private val speechToText = AndroidSpeechToText(
        context.applicationContext,
        languageTag = languageTag,
    )

    private val textToSpeech = AndroidTextToSpeech(
        context.applicationContext,
        language = Locale.forLanguageTag(languageTag),
    )

    private val replyProvider = ReplyProvider { userText ->
        val sessionId = graph.sessionManager.requireCurrentSession().id
        appendToConversation(sessionId, MessageAuthor.USER, userText)
        val reply = graph.answerLastUserMessage(sessionId)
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
