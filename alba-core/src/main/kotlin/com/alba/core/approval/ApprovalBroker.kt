package com.alba.core.approval

import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How the user decided one pending approval. */
enum class ApprovalDecision {
    APPROVED,
    DENIED,
}

/** One approval waiting for the user's decision, shown by the UI. */
data class PendingApproval(
    val id: String,
    val taskId: String,
    val action: String,
    val detail: String,
    val requestedAtEpochMs: Long,
)

/**
 * The approval broker — alba-core's single approval boundary.
 *
 * A sensitive task registers a request here and suspends until
 * the user decides in ALBA's own UI. Every request carries a
 * unique id; deciding an unknown or already-decided id changes
 * nothing and reports false. Approvals never live inside an
 * external tool or agent — this class is the only door.
 */
class ApprovalBroker(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val mutex = Mutex()
    private val waiters = mutableMapOf<String, CompletableDeferred<ApprovalDecision>>()

    private val _pending = MutableStateFlow<List<PendingApproval>>(emptyList())
    val pending: StateFlow<List<PendingApproval>> = _pending.asStateFlow()

    /**
     * Registers a request for [taskId] and suspends until
     * [decide] or [cancel] resolves it. Returns the decision.
     */
    suspend fun request(taskId: String, action: String, detail: String): ApprovalDecision {
        val id = idGenerator()
        val deferred = CompletableDeferred<ApprovalDecision>()
        mutex.withLock {
            waiters[id] = deferred
            _pending.value = _pending.value + PendingApproval(
                id = id,
                taskId = taskId,
                action = action,
                detail = detail,
                requestedAtEpochMs = clock(),
            )
        }
        return try {
            deferred.await()
        } finally {
            // If the waiter died while parked (its coroutine
            // was cancelled — navigation, a newer request, the
            // engine moving on), the card must die with it: a
            // pending entry nobody can resolve is a zombie
            // button on his screen. A decided request already
            // removed itself; this only sweeps the abandoned.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                mutex.withLock {
                    waiters.remove(id)
                    _pending.value = _pending.value.filterNot { it.id == id }
                }
            }
        }
    }

    /** Resolves the request [id] with [decision]. False if unknown. */
    suspend fun decide(id: String, decision: ApprovalDecision): Boolean {
        val deferred = mutex.withLock {
            _pending.value = _pending.value.filterNot { it.id == id }
            waiters.remove(id)
        } ?: return false
        deferred.complete(decision)
        return true
    }

    /** Withdraws the request [id], resolving its waiter as DENIED. */
    suspend fun cancel(id: String): Boolean = decide(id, ApprovalDecision.DENIED)

    /** The pending request belonging to [taskId], if one is waiting. */
    fun pendingFor(taskId: String): PendingApproval? =
        _pending.value.firstOrNull { it.taskId == taskId }
}
