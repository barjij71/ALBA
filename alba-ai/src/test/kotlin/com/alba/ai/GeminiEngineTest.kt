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
    fun `probe pings on the lite model, never the chosen chat model`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = GeminiEngine(
            { "k" },
            transport,
            modelOverride = { "gemini-3.6-flash" },
        )
        assertTrue(engine.probe())
        val url = transport.requests.single().first
        assertTrue(url, url.contains("gemini-3.5-flash-lite"))
    }

    @Test
    fun `probe counts a rate limit as alive — the provider answered`() =
        kotlinx.coroutines.test.runTest {
            // postWithRetry retries a 429 once; the second 429
            // becomes the RATE_LIMITED marker — limited, not dead.
            val transport = FakeTransport(HttpResult(429, "{}"), HttpResult(429, "{}"))
            assertTrue(GeminiEngine({ "k" }, transport).probe())
        }

    @Test
    fun `grounded chat sends the search tool and parses its sources`() = runBlocking {
        val groundedJson = """{"candidates":[{"content":{"role":"model","parts":[{"text":"Found it"}]},""" +
            """"groundingMetadata":{"groundingChunks":[""" +
            """{"web":{"uri":"https://example.com/a","title":"Example A"}},""" +
            """{"web":{"uri":"https://example.com/a","title":"Duplicate"}},""" +
            """{"web":{"uri":"https://example.com/b","title":"Example B"}}]}}]}"""
        val transport = FakeTransport(HttpResult(200, groundedJson))
        val engine = GeminiEngine(apiKeyProvider = { "gm-test" }, transport = transport)

        val reply = engine.chatGrounded(listOf(ChatTurn(ChatRole.USER, "search this")))

        assertEquals("Found it", reply.text)
        assertEquals(2, reply.sources.size)
        assertEquals("Example A", reply.sources[0].title)
        assertEquals("https://example.com/b", reply.sources[1].url)
        val body = transport.requests.single().third
        val parsed = MiniJson.parse(body) as Map<*, *>
        val tools = parsed["tools"] as List<*>
        assertTrue((tools[0] as Map<*, *>).containsKey("google_search"))
        Unit
    }

    @Test
    fun `attachment chat adds inline data to the last user turn`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = GeminiEngine(apiKeyProvider = { "gm-test" }, transport = transport)

        val reply = engine.chatWithAttachment(
            listOf(
                ChatTurn(ChatRole.USER, "what is this?"),
                ChatTurn(ChatRole.ASSISTANT, "tell me more"),
                ChatTurn(ChatRole.USER, "look now"),
            ),
            mimeType = "image/png",
            base64Data = "QUJD",
        )

        assertEquals("Hello from Gemini", reply)
        val body = transport.requests.single().third
        val parsed = MiniJson.parse(body) as Map<*, *>
        val contents = parsed["contents"] as List<*>
        val lastParts = (contents.last() as Map<*, *>)["parts"] as List<*>
        assertEquals(2, lastParts.size)
        val inline = (lastParts[1] as Map<*, *>)["inline_data"] as Map<*, *>
        assertEquals("image/png", inline["mime_type"])
        assertEquals("QUJD", inline["data"])
        Unit
    }

    @Test
    fun `streamed chat accumulates the sse deltas in order`() = runBlocking {
        val sse = "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Hel\"}]}}]}\n\n" +
            "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"lo\"}]}}]}\n\n" +
            "data: [DONE]\n\n"
        val streamer = com.alba.ai.transport.StreamingTransport { _, _, _ ->
            java.io.ByteArrayInputStream(sse.toByteArray(Charsets.UTF_8))
        }
        val engine = GeminiEngine(
            apiKeyProvider = { "gm-test" },
            transport = FakeTransport(),
            streamingTransport = streamer,
        )
        val seen = mutableListOf<String>()
        val full = engine.chatStreamed(listOf(ChatTurn(ChatRole.USER, "hi"))) { seen += it }
        assertEquals("Hello", full)
        assertEquals(listOf("Hel", "Hello"), seen)
        Unit
    }

    @Test
    fun `a streamed 429 is the shared rate limit marker`() = runBlocking {
        val streamer = com.alba.ai.transport.StreamingTransport { _, _, _ ->
            throw com.alba.ai.transport.StreamHttpException(429)
        }
        val engine = GeminiEngine(
            apiKeyProvider = { "gm-test" },
            transport = FakeTransport(),
            streamingTransport = streamer,
        )
        try {
            engine.chatStreamed(listOf(ChatTurn(ChatRole.USER, "hi"))) { }
            fail("a 429 at the stream door must throw")
        } catch (e: EngineException) {
            assertEquals(RateLimits.RATE_LIMITED, e.message)
        }
        Unit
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

    @Test
    fun `an empty reply is retried once and can still answer`() = runBlocking {
        val transport = FakeTransport(
            HttpResult(200, """{"candidates":[]}"""),
            HttpResult(200, replyJson),
        )
        val engine = GeminiEngine({ "k" }, transport)
        assertEquals(
            "Hello from Gemini",
            engine.chat(listOf(ChatTurn(ChatRole.USER, "hi"))),
        )
        assertEquals(2, transport.requests.size)
        Unit
    }

    @Test
    fun `an empty reply names its finish reason`() = runBlocking {
        val body = """{"candidates":[{"finishReason":"SAFETY","content":{"role":"model","parts":[]}}]}"""
        // Scripted twice: chat() retries an empty reply once,
        // and the reason must survive the retry too.
        val engine = GeminiEngine(
            { "k" },
            FakeTransport(HttpResult(200, body), HttpResult(200, body)),
        )
        try {
            engine.chat(listOf(ChatTurn(ChatRole.USER, "hi")))
            fail("chat must throw on an empty reply")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("finishReason=SAFETY"))
        }
        Unit
    }
}
