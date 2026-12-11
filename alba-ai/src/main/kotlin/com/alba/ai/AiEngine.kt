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

    /**
     * Diagnostic probe with a human-readable failure reason.
     * Providers can override this to expose safe HTTP/network errors;
     * the default preserves compatibility with simple engines.
     */
    suspend fun probeDiagnostic(): String =
        if (probe()) "answers ✓" else "does not answer ✗"
}

/** Truthful snapshot of the registry's connection state. */
sealed interface EngineStatus {
    /** No engine has passed a probe; ALBA cannot answer intelligently yet. */
    data object NoEngineConnected : EngineStatus

    /** The engine with this id passed its most recent probe. */
    data class Connected(val engineId: String) : EngineStatus
}
