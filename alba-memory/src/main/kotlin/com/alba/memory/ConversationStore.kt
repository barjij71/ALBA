package com.alba.memory

import kotlinx.coroutines.flow.StateFlow

/**
 * Storage contract for conversation history.
 *
 * Phase 0 ships an in-memory implementation; Phase 4 adds persistence
 * behind this same interface without changing callers.
 */
interface ConversationStore {
    /** Appends [message] to its session, preserving insertion order. */
    fun append(message: ChatMessage)

    /** Returns a snapshot of the session's messages, oldest first. */
    fun messages(sessionId: String): List<ChatMessage>

    /** Observes the session's messages; emits the current list immediately. */
    fun observe(sessionId: String): StateFlow<List<ChatMessage>>

    /** Removes all messages of the session. */
    fun clear(sessionId: String)

    /** Removes one message by id (a failed reply being retried). */
    fun removeMessage(sessionId: String, messageId: String)

    /** Replaces one message's text (a reply streaming in, token by token). */
    fun updateMessageText(sessionId: String, messageId: String, newText: String)
}
