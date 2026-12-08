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
    private val defaultModel: String = DEFAULT_MODEL,
    private val modelOverride: () -> String? = { null },
) : ConversationalEngine {

    override val id: String = "gemini"
    override val displayName: String = "Gemini"

    /** The user's chosen model wins; the built-in default is the fallback. */
    override val model: String
        get() = modelOverride()?.takeIf { it.isNotBlank() } ?: defaultModel

    override suspend fun probe(): Boolean = try {
        chat(listOf(ChatTurn(ChatRole.USER, "ping"))).isNotBlank()
    } catch (e: Exception) {
        false
    }

    override suspend fun chat(turns: List<ChatTurn>): String {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini API key is not configured")
        val systemText = turns.firstOrNull { it.role == ChatRole.SYSTEM }?.text
        val contents = turns.filter { it.role != ChatRole.SYSTEM }.map { turn ->
            mapOf(
                "role" to if (turn.role == ChatRole.ASSISTANT) "model" else "user",
                "parts" to listOf(mapOf("text" to turn.text)),
            )
        }.toMutableList()
        // Gemini rejects a conversation ending on a model turn
        // (HTTP 400 "Requests ending with a model turn are not
        // supported" — hit live on Hassan's phone 2026-12-08
        // when a stored reply landed after his last message,
        // e.g. two sends in quick succession). The dialogue
        // must end with him: trailing model turns stay in the
        // stored conversation and rejoin the context once he
        // speaks again, but they cannot close this request.
        while (contents.isNotEmpty() && contents.last()["role"] == "model") {
            contents.removeAt(contents.lastIndex)
        }
        if (contents.isEmpty()) {
            throw EngineException("Gemini conversation has no user message to answer")
        }
        val payload = mutableMapOf<String, Any?>("contents" to contents)
        if (!systemText.isNullOrBlank()) {
            payload["systemInstruction"] = mapOf(
                "parts" to listOf(mapOf("text" to systemText)),
            )
        }
        val result = RateLimits.postWithRetry(
            transport = transport,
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
        // ALL text parts are the reply — taking only the first
        // once cut a real answer down to a single letter on
        // Hassan's phone (2026-12-08).
        val text = parts
            ?.mapNotNull { (it as? Map<*, *>)?.get("text") as? String }
            ?.joinToString("")
        return text?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini returned an empty reply")
    }

    /**
     * The account's live model catalog. Proven necessary
     * 2026-12-08 — Google gates whole model generations away
     * from new projects, so a hard-coded list would lie.
     */
    override suspend fun listModels(): List<String> {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val result = transport.getJson(
            url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
            headers = mapOf("x-goog-api-key" to key),
        )
        if (result.status !in 200..299) {
            throw EngineException("Gemini model list failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *> ?: return emptyList()
        val models = root["models"] as? List<*> ?: return emptyList()
        // Hassan's order (2026-12-08): ALL models the key can
        // see appear in the picker — no silent filtering. A
        // model that cannot chat fails honestly at test time,
        // with the provider's own words.
        return models.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            (map["name"] as? String)?.removePrefix("models/")
        }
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
        // Proven live with Hassan's own key 2026-12-08: for a
        // newly created project, gemini-2.0-flash AND
        // gemini-2.5-flash both answer 404 "no longer available
        // to new users"; Google's own error names this model,
        // and it answered a real ping. The Settings model
        // picker (fed by listModels) is the durable fix — this
        // constant is only the starting point.
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    }
}
