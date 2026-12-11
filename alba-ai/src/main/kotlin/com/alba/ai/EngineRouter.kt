package com.alba.ai

/**
 * Chooses which conversational engine serves a turn.
 *
 * The user's explicit choice («انتقل إلى Gemini») wins while
 * that engine truly answers its probe; when it does not, the
 * router falls back to the first registered engine that does.
 * Nothing is ever marked connected on registration alone — the
 * probe is the only evidence, exactly as the registry rules say.
 *
 * Speed (Hassan's hardening order, 2026-12-08): a probe is a
 * real network round trip, so re-probing on every message made
 * every reply pay for two trips. A probe winner is therefore
 * cached for [PROBE_CACHE_TTL_MS]; within the window the cached
 * engine serves immediately. The cache never manufactures
 * truth: [status] reports the cached probe winner, a chat failure
 * invalidates the cache via [invalidateCache], and switching
 * engines clears it at once.
 */
class EngineRouter(
    private val registry: EngineRegistry,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile
    private var preferredId: String? = null

    @Volatile
    private var cachedEngine: ConversationalEngine? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    /** The engine id the user last chose, if any. */
    fun preferredEngineId(): String? = preferredId

    /**
     * Returns the already-probed engine while its cache is fresh.
     * Diagnostics can inspect routing state without triggering another
     * network probe or changing the router's cache.
     */
    fun cachedEngineId(): String? =
        cachedEngine?.takeIf { clock() - cachedAtMs < PROBE_CACHE_TTL_MS }?.id

    /**
     * Records the user's engine choice. Returns false when no
     * engine with [engineId] is registered — the choice is not
     * stored, so a later turn never waits on a phantom engine.
     */
    fun switchTo(engineId: String): Boolean {
        val known = registry.registeredEngines().any { it.id == engineId }
        if (known) {
            preferredId = engineId
            invalidateCache()
        }
        return known
    }

    /** Clears the user's choice; probe order decides again. */
    fun clearPreference() {
        preferredId = null
        invalidateCache()
    }

    /** Drops the probe cache; the next selection probes fresh. */
    fun invalidateCache() {
        cachedEngine = null
        cachedAtMs = 0L
    }

    /**
     * The engine to serve now: the cached probe winner while it
     * is fresh, otherwise the preferred engine when it probes
     * true, otherwise the first registered conversational engine
     * that does, otherwise null.
     */
    suspend fun activeEngine(): ConversationalEngine? {
        val cached = cachedEngine
        if (cached != null && clock() - cachedAtMs < PROBE_CACHE_TTL_MS) {
            return cached
        }
        val conversational = registry.registeredEngines()
            .filterIsInstance<ConversationalEngine>()
        val preferred = preferredId?.let { id -> conversational.firstOrNull { it.id == id } }
        val winner = when {
            preferred != null && preferred.probe() -> preferred
            else -> conversational.firstOrNull { it.probe() }
        }
        cachedEngine = winner
        cachedAtMs = if (winner != null) clock() else 0L
        return winner
    }

    /**
     * The engine for work needing [capability] (Phase 15 —
     * her eyes): the user's preferred engine when it declares
     * the capability and probes true, otherwise the first
     * registered engine that does both, otherwise null. The
     * everyday probe cache is untouched: capability work is
     * rarer and its choice must be capability-true, not
     * cache-true.
     */
    suspend fun activeEngineFor(capability: EngineCapability): AttachmentEngine? {
        val capable = registry.registeredEngines()
            .filterIsInstance<AttachmentEngine>()
            .filter { capability in it.capabilities }
        val preferred = preferredId?.let { id -> capable.firstOrNull { it.id == id } }
        if (preferred != null && preferred.probe()) return preferred
        return capable.firstOrNull { it.probe() }
    }

    /**
     * Up to [limit] engines that probe true right now, the
     * preferred one first — the model council's membership.
     * Fewer than two means no council; the caller says so
     * honestly instead of dressing one voice as many.
     */
    suspend fun councilEngines(limit: Int = 3): List<ConversationalEngine> {
        val conversational = registry.registeredEngines()
            .filterIsInstance<ConversationalEngine>()
        val ordered = conversational.sortedByDescending { it.id == preferredId }
        val members = mutableListOf<ConversationalEngine>()
        for (engine in ordered) {
            if (members.size >= limit) break
            if (engine.probe()) members += engine
        }
        return members
    }

    /**
     * Truthful status, cache-respecting: Connected only for an
     * engine that probes true, with the probe at most
     * [PROBE_CACHE_TTL_MS] old. (This used to invalidate the
     * cache and re-probe on EVERY call — the chat header asks
     * on every screen appearance, and each probe round burned
     * the chat models' quotas, Gemini's tiny one first. The
     * Doctor's per-engine probes remain the fresh, deep
     * examination; this is the everyday status.)
     */
    /**
     * Chat with honest failover (Master Prompt P1): the active
     * engine answers first; when it fails mid-turn, the cache
     * is invalidated and the next engines that probe true are
     * tried in order (preferred first). The reply names which
     * engine actually answered, so failover is never silent.
     * When every engine fails, the first failure is rethrown —
     * the error he sees is the real one, not a substitute.
     */
    suspend fun chatWithFailover(turns: List<ChatTurn>): FailoverReply {
        val first = activeEngine()
            ?: throw EngineException("no engine connected")
        var firstFailure: EngineException? = null
        try {
            return FailoverReply(first.chat(turns), first.id, failedOver = false)
        } catch (e: EngineException) {
            firstFailure = e
            invalidateCache()
        }
        for (engine in councilEngines(limit = 5)) {
            if (engine.id == first.id) continue
            try {
                val reply = engine.chat(turns)
                cachedEngine = engine
                cachedAtMs = clock()
                return FailoverReply(reply, engine.id, failedOver = true)
            } catch (e: EngineException) {
                // Next engine; the first failure stays the report.
            }
        }
        throw firstFailure ?: EngineException("no engine connected")
    }

    /** A reply plus which engine truly produced it. */
    data class FailoverReply(
        val text: String,
        val engineId: String,
        val failedOver: Boolean,
    )

    suspend fun status(): EngineStatus {
        val active = activeEngine() ?: return EngineStatus.NoEngineConnected
        return EngineStatus.Connected(active.id)
    }

    companion object {
        const val PROBE_CACHE_TTL_MS = 60_000L
    }
}
