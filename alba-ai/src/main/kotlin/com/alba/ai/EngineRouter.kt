package com.alba.ai

/**
 * Chooses which conversational engine serves a turn.
 *
 * The user's explicit choice («انتقل إلى Gemini») wins while
 * that engine truly answers its probe; when it does not, the
 * router falls back to the first registered engine that does.
 * Nothing is ever marked connected on registration alone — the
 * probe is the only evidence, exactly as the registry rules say.
 */
class EngineRouter(
    private val registry: EngineRegistry,
) {
    @Volatile
    private var preferredId: String? = null

    /** The engine id the user last chose, if any. */
    fun preferredEngineId(): String? = preferredId

    /**
     * Records the user's engine choice. Returns false when no
     * engine with [engineId] is registered — the choice is not
     * stored, so a later turn never waits on a phantom engine.
     */
    fun switchTo(engineId: String): Boolean {
        val known = registry.registeredEngines().any { it.id == engineId }
        if (known) preferredId = engineId
        return known
    }

    /** Clears the user's choice; probe order decides again. */
    fun clearPreference() {
        preferredId = null
    }

    /**
     * The engine to serve now: the preferred one when it probes
     * true, otherwise the first registered conversational engine
     * that does, otherwise null.
     */
    suspend fun activeEngine(): ConversationalEngine? {
        val conversational = registry.registeredEngines()
            .filterIsInstance<ConversationalEngine>()
        val preferred = preferredId?.let { id -> conversational.firstOrNull { it.id == id } }
        if (preferred != null && preferred.probe()) return preferred
        return conversational.firstOrNull { it.probe() }
    }

    /** Truthful status: Connected only when an engine probes true. */
    suspend fun status(): EngineStatus {
        val active = activeEngine() ?: return EngineStatus.NoEngineConnected
        return EngineStatus.Connected(active.id)
    }
}
