package com.alba.assistant.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alba.ai.EngineStatus
import com.alba.assistant.AppGraph
import com.alba.core.session.SessionManager
import com.alba.memory.ChatMessage
import com.alba.memory.ConversationStore
import com.alba.memory.InMemoryConversationStore
import com.alba.memory.MessageAuthor
import com.alba.voice.speech.ReplyProvider
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Chat state.
 *
 * Sending appends the user's message at once. When a
 * [replyProvider] is wired (the app's engine graph), ALBA's
 * reply is the engine's real answer; a provider failure lands
 * in the conversation as itself — the not-connected text only
 * when no engine truly answers, the provider's own error
 * otherwise. With no provider wired, the honest not-connected
 * reply is appended synchronously, exactly as Phase 0 behaved.
 */
class ChatViewModel(
    private val sessionManager: SessionManager = SessionManager(),
    private val conversationStore: ConversationStore = InMemoryConversationStore(),
    private val replyProvider: ReplyProvider? = null,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val sessionId: String = sessionManager.requireCurrentSession().id

    val messages: StateFlow<List<ChatMessage>> = conversationStore.observe(sessionId)

    private val _engineStatus = MutableStateFlow<EngineStatus>(EngineStatus.NoEngineConnected)

    /** Last probed engine status; the header shows this, not a claim. */
    val engineStatus: StateFlow<EngineStatus> = _engineStatus.asStateFlow()

    /** Re-probes the engines (via the caller's router status) on demand. */
    fun refreshEngineStatus(probe: suspend () -> EngineStatus) {
        viewModelScope.launch {
            _engineStatus.value = try {
                probe()
            } catch (e: Exception) {
                EngineStatus.NoEngineConnected
            }
        }
    }

    fun send(text: String, engineNotConnectedReply: String, toolApprovalReply: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        append(MessageAuthor.USER, trimmed)
        val provider = replyProvider
        if (provider == null) {
            append(MessageAuthor.ALBA, engineNotConnectedReply)
            return
        }
        viewModelScope.launch {
            val reply = try {
                provider.replyTo(trimmed)
            } catch (e: Exception) {
                when (e.message) {
                    AppGraph.NO_ENGINE_CONNECTED -> engineNotConnectedReply
                    AppGraph.TOOL_APPROVAL_REQUIRED -> toolApprovalReply
                    else -> e.message ?: engineNotConnectedReply
                }
            }
            append(MessageAuthor.ALBA, reply)
        }
    }

    private fun append(author: MessageAuthor, text: String) {
        conversationStore.append(
            ChatMessage(
                id = idGenerator(),
                sessionId = sessionId,
                author = author,
                text = text,
                timestampEpochMs = clock(),
            ),
        )
    }
}
