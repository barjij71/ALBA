package com.alba.core.approval

/** A request for approval of a sensitive operation, decided by ALBA herself. */
data class ApprovalRequest(
    val action: String,
    val detail: String = "",
)

/**
 * The single approval boundary for sensitive operations.
 *
 * Standing rule: approvals live in alba-core, never inside an external
 * agent or tool. Implementations decide; callers must not bypass the gate.
 */
interface ApprovalGate {
    fun isApproved(request: ApprovalRequest): Boolean
}

/**
 * Default Phase 0 gate: approves nothing.
 *
 * Until the real approval flow lands (Phase 1), every sensitive operation
 * is refused rather than silently allowed.
 */
class DenyAllApprovalGate : ApprovalGate {
    override fun isApproved(request: ApprovalRequest): Boolean = false
}
