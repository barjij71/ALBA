package com.alba.ai

import com.alba.ai.transport.HttpResult
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The Gemini voice: synthesis parsing, refusal, and honesty. */
class GeminiSpeechSynthesizerTest {

    private val pcm = byteArrayOf(1, 2, 3, 4, 5, 6)
    private val replyJson = """
        {"candidates":[{"content":{"parts":[{"inlineData":{"mimeType":"audio/L16;codec=pcm;rate=24000","data":"${Base64.getEncoder().encodeToString(pcm)}"}}]}}]}
    """.trimIndent()

    @Test
    fun `synthesizes pcm from the provider reply`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val synth = GeminiSpeechSynthesizer({ "k" }, transport)
        assertArrayEquals(pcm, synth.synthesize("أهلا حسن"))
        assertTrue(transport.requests.single().first.contains("gemini-2.5-flash-preview-tts"))
    }

    @Test
    fun `without a key nothing is sent`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val synth = GeminiSpeechSynthesizer({ null }, transport)
        try {
            synth.synthesize("hi")
            fail("must refuse without a key")
        } catch (e: EngineException) {
            assertEquals("Gemini API key is not configured", e.message)
        }
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `provider errors surface with their own words`() = runBlocking {
        val synth = GeminiSpeechSynthesizer(
            { "k" },
            FakeTransport(HttpResult(404, """{"error":{"message":"model gone"}}""")),
        )
        try {
            synth.synthesize("hi")
            fail("must fail on a provider error")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("404"))
            assertTrue(e.message!!.contains("model gone"))
        }
    }
}
