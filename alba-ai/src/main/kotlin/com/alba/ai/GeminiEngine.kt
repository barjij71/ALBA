package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpTransport

/**
 * Google Gemini generateContent, spoken directly.
 *
 * Same key discipline as every engine: the key is fetched from
 * [apiKeyProvider] per call, sent only as the API's key header,
 * never stored in logs or fields. System turns become Gemini's
 * systemInstruction; assistant turns use its "model" role.
 */
class GeminiEngine(
    private val apiKeyProvider: () -> String?,
    private val transport: HttpTransport,
    override val model: String = DEFAULT_MODEL,
) : ConversationalEngine {

    override val id: String = "gemini"
    override val displayName: String = "Gemini"

    override suspend fun probe(): Boolean = try {
        chat(listOf(ChatTurn(ChatRole.USER, "ping"))).isNotBlank()
    } catch (e: Exception) {
        false
    }

    override suspend fun chat(turns: List<ChatTurn>): String {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini API key is not configured")
        val systemText = turns.firstOrNull { it.role == ChatRole.SYSTEM }?.text
        val payload = mutableMapOf<String, Any?>(
            "contents" to turns.filter { it.role != ChatRole.SYSTEM }.map { turn ->
                mapOf(
                    "role" to if (turn.role == ChatRole.ASSISTANT) "model" else "user",
                    "parts" to listOf(mapOf("text" to turn.text)),
                )
            },
        )
        if (!systemText.isNullOrBlank()) {
            payload["systemInstruction"] = mapOf(
                "parts" to listOf(mapOf("text" to systemText)),
            )
        }
        val result = transport.postJson(
            url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            headers = mapOf("x-goog-api-key" to key),
            body = MiniJson.stringify(payload),
        )
        if (result.status !in 200..299) {
            throw EngineException("Gemini request failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *>
            ?: throw EngineException("Gemini returned an unreadable response")
        val candidates = root["candidates"] as? List<*>
        val content = (candidates?.firstOrNull() as? Map<*, *>)?.get("content") as? Map<*, *>
        val parts = content?.get("parts") as? List<*>
        val text = (parts?.firstOrNull() as? Map<*, *>)?.get("text") as? String
        return text?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini returned an empty reply")
    }

    private fun errorHint(body: String): String {
        val message = try {
            val root = MiniJson.parse(body) as? Map<*, *>
            (root?.get("error") as? Map<*, *>)?.get("message") as? String
        } catch (e: Exception) {
            null
        }
        return message?.let { ": $it" } ?: ""
    }

    companion object {
        // 2.5 Flash is the current default: Google no longer
        // offers the 2.0 generation to newly created API
        // projects, and a 404 model looks exactly like a dead
        // key from the outside.
        const val DEFAULT_MODEL = "gemini-2.5-flash"
    }
}
