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
    fun `gemini lists only content-generating models, names unprefixed`() = runBlocking {
        val engine = GeminiEngine({ "k" }, FakeTransport(HttpResult(200, geminiModelsJson)))
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-2.5-flash"),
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
    fun `openai lists gpt models sorted`() = runBlocking {
        val json = """{"data":[{"id":"gpt-4o"},{"id":"dall-e-3"},{"id":"gpt-4o-mini"}]}"""
        val engine = OpenAiEngine({ "k" }, FakeTransport(HttpResult(200, json)))
        assertEquals(listOf("gpt-4o", "gpt-4o-mini"), engine.listModels())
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
