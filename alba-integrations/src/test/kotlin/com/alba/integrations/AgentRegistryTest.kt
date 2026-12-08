package com.alba.integrations

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentRegistryTest {

    private class FakeAdapter(
        override val agentId: String,
        private val availability: Availability,
    ) : AgentAdapter {
        override suspend fun availability(): Availability = availability
        override suspend fun delegate(task: String): DelegationResult =
            DelegationResult.Failed("not implemented in fake")
    }

    @Test
    fun `empty registry reports nothing`() = runTest {
        val registry = AgentRegistry()
        assertTrue(registry.registeredAdapters().isEmpty())
        assertTrue(registry.availabilityReport().isEmpty())
    }

    @Test
    fun `availability report passes each adapter's real answer through`() = runTest {
        val registry = AgentRegistry()
        registry.register(FakeAdapter("hermes", Availability.Unavailable("not installed")))
        registry.register(FakeAdapter("other", Availability.Ready))
        val report = registry.availabilityReport()
        assertEquals(Availability.Unavailable("not installed"), report["hermes"])
        assertEquals(Availability.Ready, report["other"])
    }
}
