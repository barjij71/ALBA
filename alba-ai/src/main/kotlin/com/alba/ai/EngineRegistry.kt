package com.alba.ai

/**
 * Provider-neutral registry of AI engines.
 *
 * Phase 0: the registry starts empty and reports [EngineStatus] honestly —
 * "no engine connected" — until a real connector is registered in Phase 2
 * and passes its probe. Registration alone never marks an engine connected.
 */
class EngineRegistry {

    private val engines = LinkedHashMap<String, AiEngine>()

    /** Registers [engine] under its id, replacing any engine with that id. */
    fun register(engine: AiEngine) {
        engines[engine.id] = engine
    }

    /** Removes the engine with [id], if present. */
    fun unregister(id: String) {
        engines.remove(id)
    }

    /** All registered engines, in registration order. Possibly empty. */
    fun registeredEngines(): List<AiEngine> = engines.values.toList()

    /**
     * Probes registered engines in order and returns the first that truly
     * answers, or null when none does.
     */
    suspend fun connectedEngine(): AiEngine? {
        for (engine in engines.values) {
            if (engine.probe()) return engine
        }
        return null
    }

    /** Current truthful status, derived from a live probe pass. */
    suspend fun status(): EngineStatus {
        val connected = connectedEngine() ?: return EngineStatus.NoEngineConnected
        return EngineStatus.Connected(connected.id)
    }
}
