package com.alba.ai

/**
 * A conversational AI engine ALBA can talk through.
 *
 * Standing rule: an engine is only ever used after [probe] has verified it
 * actually works. Being registered is not evidence of working.
 */
interface AiEngine {
    /** Stable identifier, e.g. "gemini". */
    val id: String

    /** Human-readable name for pickers and status lines. */
    val displayName: String

    /**
     * Live check that this engine answers right now.
     * Returns true only on a real successful round-trip.
     */
    suspend fun probe(): Boolean
}

/** Truthful snapshot of the registry's connection state. */
sealed interface EngineStatus {
    /** No engine has passed a probe; ALBA cannot answer intelligently yet. */
    data object NoEngineConnected : EngineStatus

    /** The engine with this id passed its most recent probe. */
    data class Connected(val engineId: String) : EngineStatus
}
