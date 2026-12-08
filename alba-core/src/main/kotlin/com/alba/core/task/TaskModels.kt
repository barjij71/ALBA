package com.alba.core.task

/** How much trust a task needs before it may run. */
enum class TaskRisk {
    /** Read-only work: runs without an approval. */
    READ_ONLY,

    /** Sensitive work: passes the approval broker before it runs. */
    SENSITIVE,
}

/** The lifecycle states a task moves through — never backwards. */
enum class TaskState {
    CREATED,
    QUEUED,
    RUNNING,
    WAITING_APPROVAL,
    COMPLETED,
    FAILED,
    CANCELLED,
}

/**
 * One unit of work owned by ALBA's management engine.
 *
 * A retry never edits this record's attempt: it creates a new
 * attempt with a new [attemptId], so the history of what was
 * tried stays auditable.
 */
data class AlbaTask(
    val id: String,
    val sessionId: String,
    val title: String,
    val risk: TaskRisk,
    val state: TaskState,
    val attempt: Int,
    val attemptId: String,
    val requiredEvidence: Set<String> = emptySet(),
    val payload: Map<String, String> = emptyMap(),
    val resultText: String? = null,
    val detail: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
) {
    val isTerminal: Boolean
        get() = state == TaskState.COMPLETED ||
            state == TaskState.FAILED ||
            state == TaskState.CANCELLED
}

/** What an executor reports back: success must carry evidence. */
data class ExecutionOutcome(
    val success: Boolean,
    val output: String = "",
    val evidence: Map<String, String> = emptyMap(),
    val failureReason: String? = null,
)

/** Executes one task attempt. Implemented by the gateway in Phase 5. */
fun interface TaskExecutor {
    suspend fun execute(task: AlbaTask): ExecutionOutcome
}

/** One recorded state transition, in the order it happened. */
data class TaskJournalEntry(
    val taskId: String,
    val attemptId: String,
    val toState: TaskState,
    val atEpochMs: Long,
    val note: String = "",
)
