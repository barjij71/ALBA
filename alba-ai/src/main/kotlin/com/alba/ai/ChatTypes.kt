package com.alba.ai

/** Who said one turn of a conversation. */
enum class ChatRole {
    SYSTEM,
    USER,
    ASSISTANT,
}

/** One turn handed to a conversational engine. */
data class ChatTurn(
    val role: ChatRole,
    val text: String,
)

/** An engine call failed; the message says why, without secrets. */
class EngineException(message: String) : Exception(message)

/**
 * An [AiEngine] that can hold a conversation. [chat] returns the
 * assistant's reply text or throws [EngineException]; it never
 * returns a fabricated answer on failure.
 */
interface ConversationalEngine : AiEngine {
    /** The model this engine is configured to call. */
    val model: String

    suspend fun chat(turns: List<ChatTurn>): String

    /**
     * The models this provider offers THIS account, fetched
     * live with the account's own key. Empty when the provider
     * cannot be asked (no key, or the engine has no catalog).
     */
    suspend fun listModels(): List<String> = emptyList()
}
