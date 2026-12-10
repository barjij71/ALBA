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
 * What an engine can actually do beyond text (Phase 15).
 * Declared honestly per engine family: a capability listed
 * here must be implemented, and routing only ever sends work
 * to an engine that declares it AND probes true.
 */
enum class EngineCapability {
    /** Can look at an attached image. */
    VISION,

    /** Can read an attached document (PDF). */
    DOCUMENT,
}

/**
 * An [AiEngine] that can hold a conversation. [chat] returns the
 * assistant's reply text or throws [EngineException]; it never
 * returns a fabricated answer on failure.
 */
interface ConversationalEngine : AiEngine {
    /** The model this engine is configured to call. */
    val model: String

    /** Declared capabilities beyond text; empty means text-only. */
    val capabilities: Set<EngineCapability>
        get() = emptySet()

    suspend fun chat(turns: List<ChatTurn>): String

    /**
     * The models this provider offers THIS account, fetched
     * live with the account's own key. Empty when the provider
     * cannot be asked (no key, or the engine has no catalog).
     */
    suspend fun listModels(): List<String> = emptyList()
}

/**
 * An engine that can answer with a binary attachment in the
 * last user turn — her eyes, whichever provider provides them.
 * Implementations declare [EngineCapability.VISION] and/or
 * [EngineCapability.DOCUMENT] to match what they truly accept.
 */
interface AttachmentEngine : ConversationalEngine {
    suspend fun chatWithAttachment(
        turns: List<ChatTurn>,
        mimeType: String,
        base64Data: String,
    ): String
}
