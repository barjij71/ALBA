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

    private class CountingEngine(
        override val id: String,
        var probeResult: Boolean,
    ) : ConversationalEngine {
        override val displayName: String = id
        override val model: String = "stub-model"
        var probeCalls = 0
        override suspend fun probe(): Boolean {
            probeCalls++
            return probeResult
        }
        override suspend fun chat(turns: List<ChatTurn>): String = "from $id"
    }

    @Test
    fun `a fresh probe winner is cached - no re-probe inside the window`() = runBlocking {
        var now = 0L
        val registry = EngineRegistry()
        val engine = CountingEngine("gemini", true)
        registry.register(engine)
        val router = EngineRouter(registry) { now }
        assertEquals("gemini", router.activeEngine()?.id)
        assertEquals("gemini", router.cachedEngineId())
        now = 30_000L
        assertEquals("gemini", router.cachedEngineId())
        assertEquals("gemini", router.activeEngine()?.id)
        assertEquals(1, engine.probeCalls)
    }

    @Test
    fun `the cache expires and re-probes after the window`() = runBlocking {
        var now = 0L
        val registry = EngineRegistry()
        val engine = CountingEngine("gemini", true)
        registry.register(engine)
        val router = EngineRouter(registry) { now }
        router.activeEngine()
        now = EngineRouter.PROBE_CACHE_TTL_MS + 1
        assertNull(router.cachedEngineId())
        router.activeEngine()
        assertEquals(2, engine.probeCalls)
    }

    @Test
    fun `status respects the probe cache, then tells the truth after it`() = runBlocking {
        // Changed 2026-12-09: status() used to invalidate the
        // cache and re-probe on EVERY call — the chat header
        // asks on every screen appearance, and each probe round
        // burned the chat models' quotas (Gemini's 5/minute
        // first), which then made the probe itself fail and
        // handed his conversation to a slower engine. Within
        // the TTL the cached winner stands; past it, status
        // probes again and reports what it finds.
        var now = 0L
        val registry = EngineRegistry()
        val engine = CountingEngine("gemini", true)
        registry.register(engine)
        val router = EngineRouter(registry) { now }
        router.activeEngine()
        engine.probeResult = false
        assertEquals(EngineStatus.Connected("gemini"), router.status())
        assertEquals(1, engine.probeCalls)
        now = EngineRouter.PROBE_CACHE_TTL_MS + 1
        assertEquals(EngineStatus.NoEngineConnected, router.status())
        assertTrue(engine.probeCalls >= 2)
    }

    private class EyesEngine(
        override val id: String,
        private val probeResult: Boolean,
        override val capabilities: Set<EngineCapability>,
    ) : AttachmentEngine {
        override val displayName: String = id
        override val model: String = "stub-model"
        override suspend fun probe(): Boolean = probeResult
        override suspend fun chat(turns: List<ChatTurn>): String = "from $id"
        override suspend fun chatWithAttachment(
            turns: List<ChatTurn>,
            mimeType: String,
            base64Data: String,
        ): String = "saw it via $id"
    }

    @Test
    fun `capability work goes to a capable probing engine, not merely the preferred one`() = runBlocking {
        val router = routerWith(
            StubEngine("groq", true),
            EyesEngine("openai", true, setOf(EngineCapability.VISION)),
            EyesEngine("gemini", true, setOf(EngineCapability.VISION, EngineCapability.DOCUMENT)),
        )
        router.switchTo("groq")
        // Preferred groq has no eyes; first capable that probes serves.
        assertEquals("openai", router.activeEngineFor(EngineCapability.VISION)?.id)
        // Only gemini reads documents.
        assertEquals("gemini", router.activeEngineFor(EngineCapability.DOCUMENT)?.id)
    }

    @Test
    fun `a preferred capable engine wins capability work`() = runBlocking {
        val router = routerWith(
            EyesEngine("openai", true, setOf(EngineCapability.VISION)),
            EyesEngine("gemini", true, setOf(EngineCapability.VISION)),
        )
        router.switchTo("gemini")
        assertEquals("gemini", router.activeEngineFor(EngineCapability.VISION)?.id)
    }

    @Test
    fun `no capable probing engine means honestly none`() = runBlocking {
        val router = routerWith(
            StubEngine("groq", true),
            EyesEngine("gemini", false, setOf(EngineCapability.VISION)),
        )
        assertNull(router.activeEngineFor(EngineCapability.VISION))
    }

    @Test
    fun `the council seats probing engines, preferred first, capped`() = runBlocking {
        val router = routerWith(
            StubEngine("a", true),
            StubEngine("b", false),
            StubEngine("c", true),
            StubEngine("d", true),
            StubEngine("e", true),
        )
        router.switchTo("c")
        assertEquals(listOf("c", "a", "d"), router.councilEngines().map { it.id })
    }

    private class FailingEngine(override val id: String) : ConversationalEngine {
        override val displayName: String = id
        override val model: String = "stub-model"
        override suspend fun probe(): Boolean = true
        override suspend fun chat(turns: List<ChatTurn>): String =
            throw EngineException("$id down")
    }

    @Test
    fun `failover answers from the next probing engine and says so`() = runBlocking {
        val router = routerWith(FailingEngine("gemini"), StubEngine("nvidia", true))
        val reply = router.chatWithFailover(emptyList())
        assertEquals("from nvidia", reply.text)
        assertEquals("nvidia", reply.engineId)
        assertTrue(reply.failedOver)
    }

    @Test
    fun `no failover flag when the active engine answers`() = runBlocking {
        val router = routerWith(StubEngine("gemini", true), StubEngine("nvidia", true))
        val reply = router.chatWithFailover(emptyList())
        assertEquals("gemini", reply.engineId)
        assertFalse(reply.failedOver)
    }

    @Test
    fun `when every engine fails the first failure is reported`() = runBlocking {
        val router = routerWith(FailingEngine("gemini"), FailingEngine("nvidia"))
        try {
            router.chatWithFailover(emptyList())
            throw AssertionError("expected EngineException")
        } catch (e: EngineException) {
            assertEquals("gemini down", e.message)
        }
    }
}
