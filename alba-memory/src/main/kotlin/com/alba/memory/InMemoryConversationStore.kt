package com.alba.memory

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-memory [ConversationStore]: messages live only for the process
 * lifetime. Thread-safe; each session is isolated from the others.
 */
class InMemoryConversationStore : ConversationStore {

    private val flows = ConcurrentHashMap<String, MutableStateFlow<List<ChatMessage>>>()

    private fun flowFor(sessionId: String): MutableStateFlow<List<ChatMessage>> =
        flows.computeIfAbsent(sessionId) { MutableStateFlow(emptyList()) }

    override fun append(message: ChatMessage) {
        val flow = flowFor(message.sessionId)
        synchronized(flow) {
            flow.value = flow.value + message
        }
    }

    override fun messages(sessionId: String): List<ChatMessage> = flowFor(sessionId).value

    override fun observe(sessionId: String): StateFlow<List<ChatMessage>> = flowFor(sessionId)

    override fun clear(sessionId: String) {
        val flow = flowFor(sessionId)
        synchronized(flow) {
            flow.value = emptyList()
        }
    }

    override fun removeMessage(sessionId: String, messageId: String) {
        val flow = flowFor(sessionId)
        synchronized(flow) {
            flow.value = flow.value.filterNot { it.id == messageId }
        }
    }

    override fun updateMessageText(sessionId: String, messageId: String, newText: String) {
        val flow = flowFor(sessionId)
        synchronized(flow) {
            flow.value = flow.value.map {
                if (it.id == messageId) it.copy(text = newText) else it
            }
        }
    }
}
