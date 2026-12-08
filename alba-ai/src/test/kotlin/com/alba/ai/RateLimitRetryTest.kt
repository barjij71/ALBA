package com.alba.ai

import com.alba.ai.transport.HttpResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The 429 behavior Hassan hit on his phone (2026-12-08): wait
 * the provider's own pause, retry once, and only then surface
 * the short RATE_LIMITED marker — never the raw provider log.
 * runTest's virtual clock makes the waits free.
 */
class RateLimitRetryTest {

    private val replyJson =
        """{"candidates":[{"content":{"role":"model","parts":[{"text":"Hello from Gemini"}]}}]}"""

    private val quotaBody = """
        {"error":{"message":"You exceeded your current quota. Please retry in 12.331643129s."}}
    """.trimIndent()

    @Test
    fun `a 429 is retried after the providers pause and then succeeds`() = runTest {
        val transport = FakeTransport(
            HttpResult(429, quotaBody),
            HttpResult(200, replyJson),
        )
        val engine = GeminiEngine(apiKeyProvider = { "k" }, transport = transport)

        val reply = engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))

        assertEquals("Hello from Gemini", reply)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `a second 429 surfaces as the short rate limited marker`() = runTest {
        val transport = FakeTransport(
            HttpResult(429, quotaBody),
            HttpResult(429, quotaBody),
        )
        val engine = GeminiEngine(apiKeyProvider = { "k" }, transport = transport)

        try {
            engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))
            fail("expected the rate-limit marker")
        } catch (e: EngineException) {
            assertEquals(RateLimits.RATE_LIMITED, e.message)
        }
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `a 503 high demand spike is retried once and then succeeds`() = runTest {
        val transport = FakeTransport(
            HttpResult(503, """{"error":{"message":"This model is currently experiencing high demand"}}"""),
            HttpResult(200, replyJson),
        )
        val engine = GeminiEngine(apiKeyProvider = { "k" }, transport = transport)

        val reply = engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))

        assertEquals("Hello from Gemini", reply)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun `a multi part reply is joined whole not cut to its first letter`() = runTest {
        val multiPart = """
            {"candidates":[{"content":{"role":"model","parts":[
              {"text":"أ"},
              {"text":"هلاً بك! كيف يمكنني مساعدتك؟"}
            ]}}]}
        """.trimIndent()
        val transport = FakeTransport(HttpResult(200, multiPart))
        val engine = GeminiEngine(apiKeyProvider = { "k" }, transport = transport)

        val reply = engine.chat(listOf(ChatTurn(ChatRole.USER, "مرحبا")))

        assertEquals("أهلاً بك! كيف يمكنني مساعدتك؟", reply)
    }

    @Test
    fun `a conversation ending on a model turn is trimmed to end with the user`() = runTest {
        // Gemini's HTTP 400 from Hassan's phone: a stored reply
        // landed after his last message, so the history handed
        // over ended on "model". The request must end with him.
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = GeminiEngine(apiKeyProvider = { "k" }, transport = transport)

        engine.chat(
            listOf(
                ChatTurn(ChatRole.USER, "اعطني رابط الأغنية"),
                ChatTurn(ChatRole.ASSISTANT, "ها هو الرابط"),
                ChatTurn(ChatRole.ASSISTANT, "بغيت شي حاجة أخرى؟"),
            ),
        )

        val body = transport.requests.single().third
        assertTrue(body.contains("اعطني رابط الأغنية"))
        assertTrue(
            "trailing model turns must be trimmed: $body",
            !body.contains("بغيت شي حاجة أخرى؟"),
        )
    }

    @Test
    fun `retry delay parses both provider shapes and stays bounded`() {
        assertEquals(
            12_331L,
            RateLimits.retryDelayMs("Please retry in 12.331643129s."),
        )
        assertEquals(
            7_000L,
            RateLimits.retryDelayMs("""{"error":{"details":[{"retryDelay":"7s"}]}}"""),
        )
        assertEquals(5_000L, RateLimits.retryDelayMs("no hint here"))
        assertEquals(5_000L, RateLimits.retryDelayMs(null))
        // An absurd provider hint is capped, never obeyed blindly.
        assertTrue(RateLimits.retryDelayMs("retry in 900s") <= 20_000L)
    }
}
