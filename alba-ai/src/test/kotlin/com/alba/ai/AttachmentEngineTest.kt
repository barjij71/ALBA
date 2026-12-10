package com.alba.ai

import com.alba.ai.transport.HttpResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Phase 15: her eyes through OpenAI and Anthropic, not only Gemini. */
class AttachmentEngineTest {

    private val turns = listOf(
        ChatTurn(ChatRole.SYSTEM, "You are ALBA"),
        ChatTurn(ChatRole.USER, "what is in this picture?"),
    )

    @Test
    fun `openai sends the image as a data-uri part in the last user turn`() = runBlocking {
        val transport = FakeTransport(
            HttpResult(200, """{"choices":[{"message":{"role":"assistant","content":"a cat"}}]}"""),
        )
        val engine = OpenAiEngine(apiKeyProvider = { "sk-test" }, transport = transport)
        assertEquals(setOf(EngineCapability.VISION), engine.capabilities)

        val reply = engine.chatWithAttachment(turns, "image/jpeg", "QUJD")

        assertEquals("a cat", reply)
        val body = transport.requests.single().third
        assertTrue(body.contains("image_url"))
        assertTrue(body.contains("data:image/jpeg;base64,QUJD"))
        assertTrue(body.contains("what is in this picture?"))
    }

    @Test
    fun `openai refuses a pdf instead of pretending`() = runBlocking {
        val engine = OpenAiEngine(apiKeyProvider = { "sk-test" }, transport = FakeTransport())
        try {
            engine.chatWithAttachment(turns, "application/pdf", "QUJD")
            fail("expected EngineException")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("cannot read"))
        }
    }

    @Test
    fun `anthropic sends an image block with base64 source`() = runBlocking {
        val transport = FakeTransport(
            HttpResult(200, """{"content":[{"type":"text","text":"a cat"}]}"""),
        )
        val engine = AnthropicEngine(apiKeyProvider = { "sk-ant-test" }, transport = transport)
        assertEquals(
            setOf(EngineCapability.VISION, EngineCapability.DOCUMENT),
            engine.capabilities,
        )

        val reply = engine.chatWithAttachment(turns, "image/png", "QUJD")

        assertEquals("a cat", reply)
        val body = transport.requests.single().third
        assertTrue(body.contains("\"type\":\"image\""))
        assertTrue(body.contains("\"media_type\":\"image/png\""))
        assertTrue(body.contains("\"data\":\"QUJD\""))
    }

    @Test
    fun `anthropic sends a pdf as a document block`() = runBlocking {
        val transport = FakeTransport(
            HttpResult(200, """{"content":[{"type":"text","text":"an invoice"}]}"""),
        )
        val engine = AnthropicEngine(apiKeyProvider = { "sk-ant-test" }, transport = transport)

        val reply = engine.chatWithAttachment(turns, "application/pdf", "QUJD")

        assertEquals("an invoice", reply)
        val body = transport.requests.single().third
        assertTrue(body.contains("\"type\":\"document\""))
        assertTrue(body.contains("\"media_type\":\"application/pdf\""))
    }
}
