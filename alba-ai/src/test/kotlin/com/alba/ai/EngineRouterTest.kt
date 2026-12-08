package com.alba.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineRouterTest {

    private class StubEngine(
        override val id: String,
        private val probeResult: Boolean,
    ) : ConversationalEngine {
        override val displayName: String = id
        override val model: String = "stub-model"
        override suspend fun probe(): Boolean = probeResult
        override suspend fun chat(turns: List<ChatTurn>): String = "from $id"
    }

    private fun routerWith(vararg engines: ConversationalEngine): EngineRouter {
        val registry = EngineRegistry()
        engines.forEach { registry.register(it) }
        return EngineRouter(registry)
    }

    @Test
    fun `the first probing engine serves when nothing is preferred`() = runBlocking {
        val router = routerWith(StubEngine("openai", false), StubEngine("gemini", true))
        assertEquals("gemini", router.activeEngine()?.id)
        assertEquals(EngineStatus.Connected("gemini"), router.status())
    }

    @Test
    fun `the user choice wins while it truly answers`() = runBlocking {
        val router = routerWith(StubEngine("openai", true), StubEngine("gemini", true))
        assertTrue(router.switchTo("gemini"))
        assertEquals("gemini", router.activeEngine()?.id)
    }

    @Test
    fun `a preferred engine that stops answering falls back honestly`() = runBlocking {
        val router = routerWith(StubEngine("openai", true), StubEngine("gemini", false))
        assertTrue(router.switchTo("gemini"))
        assertEquals("openai", router.activeEngine()?.id)
    }

    @Test
    fun `switching to an unregistered engine is refused and not stored`() = runBlocking {
        val router = routerWith(StubEngine("openai", true))
        assertFalse(router.switchTo("claude"))
        assertNull(router.preferredEngineId())
        assertEquals("openai", router.activeEngine()?.id)
    }

    @Test
    fun `no probing engine means no engine connected`() = runBlocking {
        val router = routerWith(StubEngine("openai", false), StubEngine("gemini", false))
        assertNull(router.activeEngine())
        assertEquals(EngineStatus.NoEngineConnected, router.status())
    }
}
