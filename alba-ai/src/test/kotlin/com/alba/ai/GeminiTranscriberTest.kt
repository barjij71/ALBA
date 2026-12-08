package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpResult
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Gemini transcription: WAV out, words back, key discipline kept. */
class GeminiTranscriberTest {

    private val replyJson =
        """{"candidates":[{"content":{"role":"model","parts":[{"text":" صباح الخير ألبا "}]}}]}"""

    @Test
    fun `transcribe wraps the pcm as wav and returns the words`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val transcriber = GeminiTranscriber(
            apiKeyProvider = { "k" },
            transport = transport,
            modelProvider = { "gemini-test" },
            languageTagProvider = { "ar-MA" },
        )

        val text = transcriber.transcribe(ByteArray(3200) { (it % 128).toByte() }, 16_000)

        assertEquals("صباح الخير ألبا", text)
        assertEquals(1, transport.requests.size)
        val (url, _, body) = transport.requests.single()
        assertTrue(url.contains("gemini-test"))
        val root = MiniJson.parse(body) as Map<*, *>
        val parts = ((root["contents"] as List<*>)[0] as Map<*, *>)["parts"] as List<*>
        val inline = (parts[0] as Map<*, *>)["inlineData"] as Map<*, *>
        assertEquals("audio/wav", inline["mimeType"])
        val wav = Base64.getDecoder().decode(inline["data"] as String)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals(44 + 3200, wav.size)
        val prompt = (parts[1] as Map<*, *>)["text"] as String
        assertTrue(prompt.contains("Moroccan Darija"))
        Unit
    }

    @Test
    fun `no key means no http call at all`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, replyJson))
        val transcriber = GeminiTranscriber(apiKeyProvider = { null }, transport = transport)

        try {
            transcriber.transcribe(ByteArray(100), 16_000)
            fail("expected the missing-key error")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("not configured"))
        }
        assertTrue(transport.requests.isEmpty())
        Unit
    }

    @Test
    fun `a provider failure carries the providers own words`() = runBlocking {
        val transport = FakeTransport(
            HttpResult(400, """{"error":{"message":"audio too long"}}"""),
        )
        val transcriber = GeminiTranscriber(apiKeyProvider = { "k" }, transport = transport)

        try {
            transcriber.transcribe(ByteArray(100), 16_000)
            fail("expected the provider error")
        } catch (e: EngineException) {
            assertTrue(e.message!!.contains("audio too long"))
        }
        Unit
    }

    @Test
    fun `the wav header carries the real sample rate and sizes`() {
        val wav = GeminiTranscriber.wrapWav(ByteArray(1000), 16_000)
        assertEquals(1044, wav.size)
        // Sample rate 16000 = 0x3E80 little-endian at offset 24.
        assertEquals(0x80.toByte(), wav[24])
        assertEquals(0x3E.toByte(), wav[25])
        // Data chunk size 1000 at offset 40.
        assertEquals(0xE8.toByte(), wav[40])
        assertEquals(0x03.toByte(), wav[41])
    }
}
