package com.alba.core.task

import com.alba.core.approval.ApprovalBroker
import com.alba.core.approval.ApprovalDecision
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * ALBA's task engine — the single execution authority of the
 * management core.
 *
 * A submitted task is queued, then driven through its lifecycle
 * by [processQueue]: sensitive tasks wait at the [ApprovalBroker]
 * until the user decides; execution itself is delegated to the
 * [TaskExecutor]; and no attempt becomes COMPLETED until the
 * [ResultVerifier] verifies its evidence. Failed attempts stay
 * failed — a retry is a new attempt with a new attempt id.
 */
class TaskEngine(
    private val executor: TaskExecutor,
    private val approvals: ApprovalBroker,
    private val verifier: ResultVerifier = ResultVerifier(),
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
    /**
     * The user's autonomy policy (JARVIS program Phase 8):
     * when it approves a sensitive task, the task runs
     * without parking for approval — the journal shows
     * QUEUED → RUNNING directly, so the policy's effect is
     * always visible in the record. Default: never.
     */
    private val autoApprove: (AlbaTask) -> Boolean = { false },
) {
    private val mutex = Mutex()
    private val queue = ArrayDeque<String>()
    private val cancelRequested = mutableSetOf<String>()

    private val _tasks = MutableStateFlow<List<AlbaTask>>(emptyList())
    val tasks: StateFlow<List<AlbaTask>> = _tasks.asStateFlow()

    private val _journal = MutableStateFlow<List<TaskJournalEntry>>(emptyList())
    val journal: StateFlow<List<TaskJournalEntry>> = _journal.asStateFlow()

    /** Creates a task in [sessionId] and queues it for processing. */
    suspend fun submit(
        sessionId: String,
        title: String,
        risk: TaskRisk,
        requiredEvidence: Set<String> = emptySet(),
        payload: Map<String, String> = emptyMap(),
    ): AlbaTask {
        val now = clock()
        val task = AlbaTask(
            id = idGenerator(),
            sessionId = sessionId,
            title = title,
            risk = risk,
            state = TaskState.CREATED,
            attempt = 1,
            attemptId = idGenerator(),
            requiredEvidence = requiredEvidence,
            payload = payload,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        mutex.withLock {
            _tasks.value = _tasks.value + task
            recordLocked(task, TaskState.CREATED)
            transitionLocked(task.id, TaskState.QUEUED)
            queue.addLast(task.id)
        }
        return task
    }

    /** Drives every queued task to a terminal state, in order. */
    suspend fun processQueue() {
        while (true) {
            val nextId = mutex.withLock {
                if (queue.isEmpty()) null else queue.removeFirst()
            } ?: return
            runTask(nextId)
        }
    }

    /**
     * Cancels a task that has not finished. A queued task is
     * dropped; a task waiting for approval has its request
     * withdrawn; a running task is flagged and stops at its next
     * transition. Returns false for unknown or terminal tasks.
     */
    suspend fun cancel(taskId: String): Boolean {
        val task = taskById(taskId) ?: return false
        if (task.isTerminal) return false
        mutex.withLock {
            cancelRequested += taskId
            queue.remove(taskId)
        }
        if (task.state == TaskState.WAITING_APPROVAL) {
            approvals.pendingFor(taskId)?.let { approvals.cancel(it.id) }
        }
        if (task.state == TaskState.QUEUED || task.state == TaskState.CREATED) {
            mutex.withLock { transitionLocked(taskId, TaskState.CANCELLED, "cancelled by user") }
        }
        return true
    }

    /**
     * Retries a FAILED or CANCELLED task as a NEW attempt: same
     * task id and title, attempt number +1, a fresh attempt id.
     * Returns the updated task, or null when retry is not allowed.
     */
    suspend fun retry(taskId: String): AlbaTask? {
        val current = taskById(taskId) ?: return null
        if (current.state != TaskState.FAILED && current.state != TaskState.CANCELLED) {
            return null
        }
        mutex.withLock {
            val retried = current.copy(
                state = TaskState.QUEUED,
                attempt = current.attempt + 1,
                attemptId = idGenerator(),
                resultText = null,
                detail = null,
                updatedAtEpochMs = clock(),
            )
            replaceLocked(retried)
            recordLocked(retried, TaskState.QUEUED, "retry of attempt ${current.attempt}")
            queue.addLast(taskId)
            return retried
        }
    }

    /**
     * Restores a task that was still open when the previous
     * process died (Phase 14) — typically one parked at the
     * approval card. It re-enters as QUEUED with its identity,
     * attempt and payload intact, and [processQueue] parks it
     * at the broker again: resuming means re-presenting it for
     * the user's decision, never executing it on the strength
     * of a decision that was never made. Terminal tasks and
     * tasks already known are refused.
     */
    suspend fun restore(task: AlbaTask): Boolean {
        if (task.isTerminal) return false
        mutex.withLock {
            if (_tasks.value.any { it.id == task.id }) return false
            val restored = task.copy(
                state = TaskState.QUEUED,
                resultText = null,
                updatedAtEpochMs = clock(),
            )
            _tasks.value = _tasks.value + restored
            recordLocked(restored, TaskState.QUEUED, "restored after restart — awaiting decision again")
            queue.addLast(task.id)
        }
        return true
    }

    fun taskById(taskId: String): AlbaTask? = _tasks.value.firstOrNull { it.id == taskId }

    private suspend fun runTask(taskId: String) {
        var task = taskById(taskId) ?: return
        if (task.state != TaskState.QUEUED) return

        if (task.risk == TaskRisk.SENSITIVE && !autoApprove(task)) {
            mutex.withLock { transitionLocked(taskId, TaskState.WAITING_APPROVAL) }
            val decision = approvals.request(
                taskId = taskId,
                action = task.title,
                detail = task.payload["detail"] ?: task.title,
            )
            task = taskById(taskId) ?: return
            val wasCancelled = mutex.withLock { cancelRequested.remove(taskId) }
            if (decision != ApprovalDecision.APPROVED) {
                val note = if (wasCancelled) "cancelled by user" else "approval denied"
                mutex.withLock { transitionLocked(taskId, TaskState.CANCELLED, note) }
                return
            }
        }

        // Check cancellation and enter RUNNING atomically. Otherwise a
        // cancel arriving between the check and transition could still
        // allow an executor to start after the user cancelled the task.
        val shouldExecute = mutex.withLock {
            if (cancelRequested.remove(taskId)) {
                transitionLocked(taskId, TaskState.CANCELLED, "cancelled by user")
                false
            } else {
                transitionLocked(taskId, TaskState.RUNNING)
                true
            }
        }
        if (!shouldExecute) return

        task = taskById(taskId) ?: return
        val outcome = try {
            executor.execute(task)
        } catch (cancelled: CancellationException) {
            // Cancellation is control flow, not an executor failure.
            // Persist the terminal state even though this coroutine is cancelled.
            withContext(NonCancellable) {
                mutex.withLock {
                    cancelRequested.remove(taskId)
                    transitionLocked(taskId, TaskState.CANCELLED, "execution coroutine cancelled")
                }
            }
            throw cancelled
        } catch (e: Exception) {
            ExecutionOutcome(success = false, failureReason = e.message ?: "executor crashed")
        }
        val verification = verifier.verify(task, outcome)

        // A running executor may not be immediately interruptible. Still,
        // never report success after a cancellation request: serialize the
        // final cancellation check with the terminal state transition.
        mutex.withLock {
            if (cancelRequested.remove(taskId)) {
                transitionLocked(taskId, TaskState.CANCELLED, "cancelled by user")
            } else {
                when (verification) {
                    is Verification.Verified -> transitionLocked(
                        taskId, TaskState.COMPLETED,
                        note = "verified",
                        resultText = outcome.output,
                    )
                    is Verification.ExecutorFailed -> transitionLocked(
                        taskId, TaskState.FAILED, note = verification.reason,
                    )
                    is Verification.NotVerified -> transitionLocked(
                        taskId, TaskState.FAILED,
                        note = "unverified: missing evidence ${verification.missingEvidence}",
                    )
                }
            }
        }
    }

    /** Caller must hold [mutex]. */
    private fun transitionLocked(
        taskId: String,
        toState: TaskState,
        note: String = "",
        resultText: String? = null,
    ) {
        val current = _tasks.value.firstOrNull { it.id == taskId } ?: return
        val updated = current.copy(
            state = toState,
            detail = note.ifBlank { current.detail },
            resultText = resultText ?: current.resultText,
            updatedAtEpochMs = clock(),
        )
        replaceLocked(updated)
        recordLocked(updated, toState, note)
    }

    /** Caller must hold [mutex]. */
    private fun replaceLocked(task: AlbaTask) {
        _tasks.value = _tasks.value.map { if (it.id == task.id) task else it }
    }

    /** Caller must hold [mutex]. */
    private fun recordLocked(task: AlbaTask, toState: TaskState, note: String = "") {
        _journal.value = _journal.value + TaskJournalEntry(
            taskId = task.id,
            attemptId = task.attemptId,
            toState = toState,
            atEpochMs = clock(),
            note = note,
        )
    }
}
