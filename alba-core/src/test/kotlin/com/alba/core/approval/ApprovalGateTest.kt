package com.alba.core.approval

import org.junit.Assert.assertFalse
import org.junit.Test

class ApprovalGateTest {

    @Test
    fun `default gate denies a plain request`() {
        val gate: ApprovalGate = DenyAllApprovalGate()
        assertFalse(gate.isApproved(ApprovalRequest(action = "file.delete")))
    }

    @Test
    fun `default gate denies every action, including empty ones`() {
        val gate = DenyAllApprovalGate()
        assertFalse(gate.isApproved(ApprovalRequest(action = "")))
        assertFalse(gate.isApproved(ApprovalRequest(action = "agent.delegate", detail = "hermes")))
    }
}
