package com.alba.core.task

/** The verifier's judgement of one finished attempt. */
sealed interface Verification {
    /** The outcome succeeded AND carried every required evidence key. */
    data object Verified : Verification

    /** The executor itself reported failure. */
    data class ExecutorFailed(val reason: String) : Verification

    /**
     * The executor claimed success but the evidence does not prove
     * it — an unverified claim is never a completion.
     */
    data class NotVerified(val missingEvidence: Set<String>) : Verification
}

/**
 * ALBA's result verifier — the single authority that decides
 * whether an executed attempt actually completed.
 *
 * The rule is deliberately strict: success without the required
 * evidence is NOT verified, and NOT verified never becomes
 * COMPLETED. What the evidence must contain is declared by the
 * task itself ([AlbaTask.requiredEvidence]).
 */
class ResultVerifier {
    fun verify(task: AlbaTask, outcome: ExecutionOutcome): Verification {
        if (!outcome.success) {
            return Verification.ExecutorFailed(
                outcome.failureReason ?: "executor reported failure",
            )
        }
        val missing = task.requiredEvidence - outcome.evidence.keys
        return if (missing.isEmpty()) {
            Verification.Verified
        } else {
            Verification.NotVerified(missing)
        }
    }
}
