package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OpenAiEngineTest {

    private val replyJson =
        """{"choices":[{"message":{"role":"assistant","content":"Hello from OpenAI"}}]}"""

    @Test
    fun `chat posts the OpenAI shape and returns the reply`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = OpenAiEngine(apiKeyProvider = { "sk-test" }, transport = transport)

        val reply = engine.chat(
            listOf(
                ChatTurn(ChatRole.SYSTEM, "You are ALBA"),
                ChatTurn(ChatRole.USER, "hi"),
            ),
        )

        assertEquals("Hello from OpenAI", reply)
        val (url, headers, body) = transport.requests.single()
        assertEquals("https://api.openai.com/v1/chat/completions", url)
        assertEquals("Bearer sk-test", headers["Authorization"])
        val parsed = MiniJson.parse(body) as Map<*, *>
        assertEquals(OpenAiEngine.DEFAULT_MODEL, parsed["model"])
        val messages = parsed["messages"] as List<*>
        assertEquals(2, messages.size)
        assertEquals("system", (messages[0] as Map<*, *>)["role"])
        assertEquals("user", (messages[1] as Map<*, *>)["role"])
    }

    @Test
    fun `probe is true only on a real successful round trip`() = runBlocking {
        val ok = OpenAiEngine({ "k" }, FakeTransport(HttpResult(200, replyJson)))
        assertTrue(ok.probe())
        val rejected = OpenAiEngine(
            { "k" },
            FakeTransport(HttpResult(401, """{"error":{"message":"bad key"}}""")),
        )
        assertFalse(rejected.probe())
    }

    @Test
    fun `probe counts a rate limit as alive — the provider answered`() =
        kotlinx.coroutines.test.runTest {
            val transport = FakeTransport(HttpResult(429, "{}"), HttpResult(429, "{}"))
            assertTrue(OpenAiEngine({ "k" }, transport).probe())
        }

    @Test
    fun `without a key nothing is sent and chat refuses`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = OpenAiEngine(apiKeyProvider = { null }, transport = transport)

        assertFalse(engine.probe())
        try {
            engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))
            fail("chat must refuse without a key")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("not configured"))
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `an HTTP failure surfaces its status and the provider hint`() = runBlocking {
        // A 400 stands in for non-retryable failures; the 429
        // path (wait, retry once, then the RATE_LIMITED marker)
        // is covered by RateLimitRetryTest.
        val engine = OpenAiEngine(
            { "k" },
            FakeTransport(HttpResult(400, """{"error":{"message":"bad request shape"}}""")),
        )
        try {
            engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))
            fail("chat must throw on HTTP 400")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("400"))
            assertTrue(e.message!!.contains("bad request shape"))
        }
        Unit
    }
}
