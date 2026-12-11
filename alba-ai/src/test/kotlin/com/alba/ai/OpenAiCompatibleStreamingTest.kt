package com.alba.ai

import com.alba.ai.transport.HttpResult
import com.alba.ai.transport.HttpTransport
import com.alba.ai.transport.StreamingTransport
import java.io.ByteArrayInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenAiCompatibleStreamingTest {

    private val deadTransport = object : HttpTransport {
        override suspend fun postJson(url: String, headers: Map<String, String>, body: String) =
            HttpResult(500, "")
        override suspend fun getJson(url: String, headers: Map<String, String>) =
            HttpResult(500, "")
    }

    @Test
    fun `sse deltas accumulate, reasoning never shown`() = runBlocking {
        val sse = listOf(
            "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"thinking…\"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"Salam \"}}]}",
            "data: {\"choices\":[{\"delta\":{\"content\":\"Hassan\"}}]}",
            "data: [DONE]",
        ).joinToString("\n")
        val engine = OpenAiCompatibleEngine(
            id = "nvidia",
            displayName = "NVIDIA",
            baseUrl = "https://example.invalid/v1",
            defaultModel = "m",
            apiKeyProvider = { "key" },
            transport = deadTransport,
            streamingTransport = StreamingTransport { _, _, _ ->
                ByteArrayInputStream(sse.toByteArray(Charsets.UTF_8))
            },
        )
        val seen = mutableListOf<String>()
        val whole = engine.chatStreamed(listOf(ChatTurn(ChatRole.USER, "hi"))) { seen += it }
        assertEquals("Salam Hassan", whole)
        assertEquals(listOf("Salam ", "Salam Hassan"), seen)
    }
}
