package com.alba.integrations

/**
 * Registry of external-agent adapters.
 *
 * Phase 0: empty by default — no agent is claimed available. The Hermes
 * adapter lands in Phase 6 behind this same contract.
 */
class AgentRegistry {

    private val adapters = LinkedHashMap<String, AgentAdapter>()

    fun register(adapter: AgentAdapter) {
        adapters[adapter.agentId] = adapter
    }

    fun unregister(agentId: String) {
        adapters.remove(agentId)
    }

    /** All registered adapters, in registration order. Possibly empty. */
    fun registeredAdapters(): List<AgentAdapter> = adapters.values.toList()

    /** Live availability of every registered adapter, keyed by agent id. */
    suspend fun availabilityReport(): Map<String, Availability> {
        val report = LinkedHashMap<String, Availability>()
        for (adapter in adapters.values) {
            report[adapter.agentId] = adapter.availability()
        }
        return report
    }
}
