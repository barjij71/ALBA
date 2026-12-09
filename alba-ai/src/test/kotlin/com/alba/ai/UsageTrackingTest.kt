package com.alba.ai

import com.alba.ai.transport.HttpResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTrackingTest {

    private data class Recorded(
        val engineId: String,
        val model: String,
        val prompt: Int,
        val completion: Int,
    )

    private fun recordingSink(into: MutableList<Recorded>): UsageSink =
        UsageSink { engineId, model, prompt, completion ->
            into += Recorded(engineId, model, prompt, completion)
        }

    @Test
    fun `openai-compatible engines report the usage block`() = runBlocking {
        val recorded = mutableListOf<Recorded>()
        val body =
            """{"choices":[{"message":{"role":"assistant","content":"hi"}}],"usage":{"prompt_tokens":11,"completion_tokens":7,"total_tokens":18}}"""
        val engine = OpenAiCompatibleEngine(
            id = "groq",
            displayName = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "llama",
            apiKeyProvider = { "k" },
            transport = FakeTransport(HttpResult(200, body)),
            usageSink = recordingSink(recorded),
        )
        engine.chat(listOf(ChatTurn(ChatRole.USER, "hello")))
        assertEquals(listOf(Recorded("groq", "llama", 11, 7)), recorded)
    }

    @Test
    fun `anthropic reports input and output tokens`() = runBlocking {
        val recorded = mutableListOf<Recorded>()
        val body =
            """{"content":[{"type":"text","text":"hi"}],"usage":{"input_tokens":9,"output_tokens":4}}"""
        val engine = AnthropicEngine(
            apiKeyProvider = { "k" },
            transport = FakeTransport(HttpResult(200, body)),
            usageSink = recordingSink(recorded),
        )
        engine.chat(listOf(ChatTurn(ChatRole.USER, "hello")))
        assertEquals(
            listOf(Recorded("anthropic", AnthropicEngine.DEFAULT_MODEL, 9, 4)),
            recorded,
        )
    }

    @Test
    fun `gemini reports usageMetadata from the call funnel`() = runBlocking {
        val recorded = mutableListOf<Recorded>()
        val body =
            """{"candidates":[{"content":{"parts":[{"text":"hi"}]}}],"usageMetadata":{"promptTokenCount":5,"candidatesTokenCount":3,"totalTokenCount":8}}"""
        val engine = GeminiEngine(
            apiKeyProvider = { "k" },
            transport = FakeTransport(HttpResult(200, body)),
            usageSink = recordingSink(recorded),
        )
        engine.chat(listOf(ChatTurn(ChatRole.USER, "hello")))
        assertEquals(
            listOf(Recorded("gemini", GeminiEngine.DEFAULT_MODEL, 5, 3)),
            recorded,
        )
    }
}
