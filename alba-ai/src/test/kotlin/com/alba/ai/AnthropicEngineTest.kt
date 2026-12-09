package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AnthropicEngineTest {

    private val replyJson =
        """{"content":[{"type":"text","text":"Hello from Claude"}],"usage":{"input_tokens":9,"output_tokens":4}}"""

    @Test
    fun `chat posts the Anthropic shape and returns the reply`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = AnthropicEngine(apiKeyProvider = { "sk-ant-test" }, transport = transport)

        val reply = engine.chat(
            listOf(
                ChatTurn(ChatRole.SYSTEM, "You are ALBA"),
                ChatTurn(ChatRole.USER, "hi"),
            ),
        )

        assertEquals("Hello from Claude", reply)
        val (url, headers, body) = transport.requests.single()
        assertEquals("https://api.anthropic.com/v1/messages", url)
        assertEquals("sk-ant-test", headers["x-api-key"])
        assertEquals("2023-06-01", headers["anthropic-version"])
        val parsed = MiniJson.parse(body) as Map<*, *>
        assertEquals(AnthropicEngine.DEFAULT_MODEL, parsed["model"])
        assertEquals("You are ALBA", parsed["system"])
        val messages = parsed["messages"] as List<*>
        assertEquals(1, messages.size)
        assertEquals("user", (messages[0] as Map<*, *>)["role"])
    }

    @Test
    fun `messages drop leading assistant turns and merge same roles`() {
        val shaped = AnthropicEngine.anthropicMessages(
            listOf(
                ChatTurn(ChatRole.ASSISTANT, "stale greeting"),
                ChatTurn(ChatRole.USER, "one"),
                ChatTurn(ChatRole.USER, "two"),
                ChatTurn(ChatRole.ASSISTANT, "answer"),
                ChatTurn(ChatRole.USER, "three"),
            ),
        )
        assertEquals(3, shaped.size)
        assertEquals("user", shaped[0]["role"])
        assertEquals("one\n\ntwo", shaped[0]["content"])
        assertEquals("assistant", shaped[1]["role"])
        assertEquals("user", shaped[2]["role"])
    }

    @Test
    fun `probe is true only on a real successful round trip`() = runBlocking {
        val ok = AnthropicEngine({ "k" }, FakeTransport(HttpResult(200, replyJson)))
        assertTrue(ok.probe())
        val rejected = AnthropicEngine(
            { "k" },
            FakeTransport(HttpResult(401, """{"error":{"message":"bad key"}}""")),
        )
        assertFalse(rejected.probe())
        val unconfigured = AnthropicEngine({ null }, FakeTransport(HttpResult(200, replyJson)))
        assertFalse(unconfigured.probe())
    }

    @Test
    fun `chat without a key refuses before any HTTP call`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = AnthropicEngine(apiKeyProvider = { null }, transport = transport)
        try {
            engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))
            fail("expected EngineException")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("not configured"))
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `listModels returns the account catalog sorted`() = runBlocking {
        val catalog =
            """{"data":[{"id":"claude-sonnet-4-5"},{"id":"claude-haiku-4-5"}]}"""
        val engine = AnthropicEngine({ "k" }, FakeTransport(HttpResult(200, catalog)))
        assertEquals(listOf("claude-haiku-4-5", "claude-sonnet-4-5"), engine.listModels())
        val keyless = AnthropicEngine({ null }, FakeTransport(HttpResult(200, catalog)))
        assertTrue(keyless.listModels().isEmpty())
    }
}
