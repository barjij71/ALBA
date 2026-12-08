package com.alba.memory

/** Who authored a conversation message. */
enum class MessageAuthor {
    USER,
    ALBA,
}

/** One immutable message inside a conversation session. */
data class ChatMessage(
    val id: String,
    val sessionId: String,
    val author: MessageAuthor,
    val text: String,
    val timestampEpochMs: Long,
)
