package com.alba.integrations

/**
 * Whether an external agent can really take work right now.
 *
 * Standing rule: an agent is only [Ready] when a live check proved it.
 * Presence in a list is never success, and never readiness.
 */
sealed interface Availability {
    data object Ready : Availability
    data class Unavailable(val reason: String) : Availability
}

/** Outcome of a delegated task. */
sealed interface DelegationResult {
    data class Completed(val output: String) : DelegationResult
    data class Failed(val reason: String) : DelegationResult
}

/**
 * Adapter to one external agent (Hermes, AntiGem, …).
 *
 * Adapters speak only documented, supported interfaces of their agent and
 * never modify the agent's installation or configuration. ALBA works fully
 * when no adapter exists or every adapter reports [Availability.Unavailable].
 */
interface AgentAdapter {
    /** Stable identifier, e.g. "hermes". */
    val agentId: String

    /** Live availability check; must not claim readiness it did not verify. */
    suspend fun availability(): Availability

    /** Delegates [task] and returns the agent's real result. */
    suspend fun delegate(task: String): DelegationResult
}
