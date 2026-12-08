package com.alba.ai

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineRegistryTest {

    private class FakeEngine(
        override val id: String,
        private val probeResult: Boolean,
    ) : AiEngine {
        override val displayName: String = id
        var probeCalls = 0
        override suspend fun probe(): Boolean {
            probeCalls++
            return probeResult
        }
    }

    @Test
    fun `empty registry reports no engine connected`() = runTest {
        val registry = EngineRegistry()
        assertTrue(registry.registeredEngines().isEmpty())
        assertNull(registry.connectedEngine())
        assertEquals(EngineStatus.NoEngineConnected, registry.status())
    }

    @Test
    fun `a registered engine that fails its probe is not connected`() = runTest {
        val registry = EngineRegistry()
        registry.register(FakeEngine("gemini", probeResult = false))
        assertNull(registry.connectedEngine())
        assertEquals(EngineStatus.NoEngineConnected, registry.status())
    }

    @Test
    fun `the first engine passing its probe is the connected one`() = runTest {
        val registry = EngineRegistry()
        val dead = FakeEngine("dead", probeResult = false)
        val alive = FakeEngine("alive", probeResult = true)
        registry.register(dead)
        registry.register(alive)
        assertEquals(alive, registry.connectedEngine())
        assertEquals(EngineStatus.Connected("alive"), registry.status())
        assertTrue(dead.probeCalls > 0)
    }

    @Test
    fun `unregister removes the engine`() = runTest {
        val registry = EngineRegistry()
        registry.register(FakeEngine("gemini", probeResult = true))
        registry.unregister("gemini")
        assertTrue(registry.registeredEngines().isEmpty())
        assertNull(registry.connectedEngine())
    }
}
