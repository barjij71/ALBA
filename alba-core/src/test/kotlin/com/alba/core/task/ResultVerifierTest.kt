package com.alba.core.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResultVerifierTest {

    private fun task(required: Set<String>) = AlbaTask(
        id = "t1",
        sessionId = "s1",
        title = "job",
        risk = TaskRisk.READ_ONLY,
        state = TaskState.RUNNING,
        attempt = 1,
        attemptId = "a1",
        requiredEvidence = required,
        createdAtEpochMs = 0,
        updatedAtEpochMs = 0,
    )

    @Test
    fun `success with all required evidence verifies`() {
        val result = ResultVerifier().verify(
            task(setOf("bytes_free")),
            ExecutionOutcome(success = true, evidence = mapOf("bytes_free" to "1024", "extra" to "x")),
        )
        assertEquals(Verification.Verified, result)
    }

    @Test
    fun `success with no requirements verifies on the claim alone`() {
        val result = ResultVerifier().verify(
            task(emptySet()),
            ExecutionOutcome(success = true),
        )
        assertEquals(Verification.Verified, result)
    }

    @Test
    fun `success missing evidence is not verified and names the gap`() {
        val result = ResultVerifier().verify(
            task(setOf("bytes_free", "path")),
            ExecutionOutcome(success = true, evidence = mapOf("path" to "/data")),
        )
        assertTrue(result is Verification.NotVerified)
        assertEquals(setOf("bytes_free"), (result as Verification.NotVerified).missingEvidence)
    }

    @Test
    fun `executor failure is reported with its reason`() {
        val result = ResultVerifier().verify(
            task(emptySet()),
            ExecutionOutcome(success = false, failureReason = "boom"),
        )
        assertEquals(Verification.ExecutorFailed("boom"), result)
    }
}
