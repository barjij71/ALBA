package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class GeminiEngineTest {

    private val replyJson =
        """{"candidates":[{"content":{"role":"model","parts":[{"text":"Hello from Gemini"}]}}]}"""

    @Test
    fun `chat posts the Gemini shape and returns the reply`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = GeminiEngine(apiKeyProvider = { "gm-test" }, transport = transport)

        val reply = engine.chat(
            listOf(
                ChatTurn(ChatRole.SYSTEM, "You are ALBA"),
                ChatTurn(ChatRole.USER, "hi"),
                ChatTurn(ChatRole.ASSISTANT, "hello"),
                ChatTurn(ChatRole.USER, "again"),
            ),
        )

        assertEquals("Hello from Gemini", reply)
        val (url, headers, body) = transport.requests.single()
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/${GeminiEngine.DEFAULT_MODEL}:generateContent",
            url,
        )
        assertEquals("gm-test", headers["x-goog-api-key"])
        val parsed = MiniJson.parse(body) as Map<*, *>
        val system = parsed["systemInstruction"] as Map<*, *>
        assertEquals("You are ALBA", ((system["parts"] as List<*>)[0] as Map<*, *>)["text"])
        val contents = parsed["contents"] as List<*>
        assertEquals(3, contents.size)
        assertEquals("user", (contents[0] as Map<*, *>)["role"])
        assertEquals("model", (contents[1] as Map<*, *>)["role"])
        assertEquals("user", (contents[2] as Map<*, *>)["role"])
    }

    @Test
    fun `probe follows the real round trip and key presence`() = runBlocking {
        assertTrue(GeminiEngine({ "k" }, FakeTransport(HttpResult(200, replyJson))).probe())
        assertFalse(
            GeminiEngine(
                { "k" },
                FakeTransport(HttpResult(400, """{"error":{"message":"bad model"}}""")),
            ).probe(),
        )
        val keylessTransport = FakeTransport(HttpResult(200, replyJson))
        assertFalse(GeminiEngine({ null }, keylessTransport).probe())
        assertTrue(keylessTransport.requests.isEmpty())
    }

    @Test
    fun `an empty candidate is an error, never a fabricated reply`() = runBlocking {
        val engine = GeminiEngine({ "k" }, FakeTransport(HttpResult(200, """{"candidates":[]}""")))
        try {
            engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))
            fail("chat must throw on an empty reply")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("empty"))
        }
        Unit
    }
}
