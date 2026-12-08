package com.alba.assistant.ui.chat

import androidx.lifecycle.ViewModel
import com.alba.core.session.SessionManager
import com.alba.memory.ChatMessage
import com.alba.memory.ConversationStore
import com.alba.memory.InMemoryConversationStore
import com.alba.memory.MessageAuthor
import java.util.UUID
import kotlinx.coroutines.flow.StateFlow

/**
 * Chat state for Phase 0.
 *
 * Sending a message really appends it to the conversation store under the
 * current session. ALBA's side of the conversation is one honest canned
 * reply — the AI engine is not connected yet, and she says so instead of
 * faking intelligence.
 */
class ChatViewModel(
    private val sessionManager: SessionManager = SessionManager(),
    private val conversationStore: ConversationStore = InMemoryConversationStore(),
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) : ViewModel() {

    private val sessionId: String = sessionManager.requireCurrentSession().id

    val messages: StateFlow<List<ChatMessage>> = conversationStore.observe(sessionId)

    /**
     * Appends the user's [text] and ALBA's honest not-connected reply
     * (localized by the caller). Blank text is ignored.
     */
    fun send(text: String, engineNotConnectedReply: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        conversationStore.append(
            ChatMessage(
                id = idGenerator(),
                sessionId = sessionId,
                author = MessageAuthor.USER,
                text = trimmed,
                timestampEpochMs = clock(),
            ),
        )
        conversationStore.append(
            ChatMessage(
                id = idGenerator(),
                sessionId = sessionId,
                author = MessageAuthor.ALBA,
                text = engineNotConnectedReply,
                timestampEpochMs = clock(),
            ),
        )
    }
}
