package com.alba.ai

import com.alba.ai.transport.HttpResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Live-catalog listing and the user's model override. */
class ModelCatalogTest {

    private val geminiModelsJson = """
        {"models":[
          {"name":"models/gemini-3.5-flash-lite","supportedGenerationMethods":["generateContent","countTokens"]},
          {"name":"models/gemini-2.5-flash","supportedGenerationMethods":["generateContent"]},
          {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]}
        ]}
    """.trimIndent()

    @Test
    fun `gemini lists every model the key can see, names unprefixed`() = runBlocking {
        val engine = GeminiEngine({ "k" }, FakeTransport(HttpResult(200, geminiModelsJson)))
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-2.5-flash", "text-embedding-004"),
            engine.listModels(),
        )
    }

    @Test
    fun `gemini without a key lists nothing and sends nothing`() = runBlocking {
        val transport = FakeTransport(HttpResult(200, geminiModelsJson))
        val engine = GeminiEngine({ null }, transport)
        assertTrue(engine.listModels().isEmpty())
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `openai lists every model sorted`() = runBlocking {
        val json = """{"data":[{"id":"gpt-4o"},{"id":"dall-e-3"},{"id":"gpt-4o-mini"}]}"""
        val engine = OpenAiEngine({ "k" }, FakeTransport(HttpResult(200, json)))
        assertEquals(listOf("dall-e-3", "gpt-4o", "gpt-4o-mini"), engine.listModels())
    }

    @Test
    fun `openai-compatible engine chats and lists through its own base url`() = runBlocking {
        val replyJson = """{"choices":[{"message":{"content":"hi from groq"}}]}"""
        val transport = FakeTransport(HttpResult(200, replyJson))
        val engine = OpenAiCompatibleEngine(
            id = "groq",
            displayName = "Groq",
            baseUrl = "https://api.groq.com/openai/v1",
            defaultModel = "llama-3.3-70b-versatile",
            apiKeyProvider = { "gsk-test" },
            transport = transport,
        )
        assertEquals("hi from groq", engine.chat(listOf(ChatTurn(ChatRole.USER, "hi"))))
        assertEquals(
            "https://api.groq.com/openai/v1/chat/completions",
            transport.requests.single().first,
        )
    }

    @Test
    fun `openai-compatible catalog honors the chat filter`() = runBlocking {
        val json = """{"data":[{"id":"llama-3.3-70b-versatile"},{"id":"whisper-large-v3"}]}"""
        val engine = OpenAiCompatibleEngine(
            id = "groq",
            displayName = "Groq",
            baseUrl = "https://example.invalid/v1",
            defaultModel = "llama-3.3-70b-versatile",
            apiKeyProvider = { "k" },
            transport = FakeTransport(HttpResult(200, json)),
            modelFilter = { !it.contains("whisper") },
        )
        assertEquals(listOf("llama-3.3-70b-versatile"), engine.listModels())
    }

    @Test
    fun `the user override wins over the built-in default`() = runBlocking {
        val engine = GeminiEngine(
            { "k" },
            FakeTransport(HttpResult(200, "{}")),
            modelOverride = { "gemini-flash-latest" },
        )
        assertEquals("gemini-flash-latest", engine.model)
        val plain = GeminiEngine({ "k" }, FakeTransport(HttpResult(200, "{}")))
        assertEquals(GeminiEngine.DEFAULT_MODEL, plain.model)
    }
}
