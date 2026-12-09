package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpTransport

/**
 * OpenAI chat completions, spoken directly.
 *
 * The API key arrives through [apiKeyProvider] at call time —
 * the engine never stores it in a field beyond the call and
 * never logs it. A missing key means "not configured": probe
 * fails and chat refuses, with no HTTP call made.
 */
class OpenAiEngine(
    private val apiKeyProvider: () -> String?,
    private val transport: HttpTransport,
    private val defaultModel: String = DEFAULT_MODEL,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val modelOverride: () -> String? = { null },
    private val usageSink: UsageSink = UsageSink.NONE,
) : ConversationalEngine {

    override val id: String = "openai"
    override val displayName: String = "OpenAI"

    /** The user's chosen model wins; the built-in default is the fallback. */
    override val model: String
        get() = modelOverride()?.takeIf { it.isNotBlank() } ?: defaultModel

    /**
     * A rate-limit answer still proves the engine: the
     * provider answered, the key is valid, the model exists —
     * quota is a state, not a death. A real chat surfaces
     * RATE_LIMITED honestly when it actually hits the wall.
     */
    override suspend fun probe(): Boolean {
        return try {
            chat(listOf(ChatTurn(ChatRole.USER, "ping"))).isNotBlank()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: EngineException) {
            e.message == RateLimits.RATE_LIMITED
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun chat(turns: List<ChatTurn>): String {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("OpenAI API key is not configured")
        val payload = mapOf(
            "model" to model,
            "messages" to turns.map { turn ->
                mapOf(
                    "role" to when (turn.role) {
                        ChatRole.SYSTEM -> "system"
                        ChatRole.USER -> "user"
                        ChatRole.ASSISTANT -> "assistant"
                    },
                    "content" to turn.text,
                )
            },
        )
        val result = RateLimits.postWithRetry(
            transport = transport,
            url = "$baseUrl/chat/completions",
            headers = mapOf("Authorization" to "Bearer $key"),
            body = MiniJson.stringify(payload),
        )
        if (result.status !in 200..299) {
            throw EngineException("OpenAI request failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *>
            ?: throw EngineException("OpenAI returned an unreadable response")
        val choices = root["choices"] as? List<*>
        val message = (choices?.firstOrNull() as? Map<*, *>)?.get("message") as? Map<*, *>
        val content = message?.get("content") as? String
        val text = content?.takeIf { it.isNotBlank() }
            ?: throw EngineException("OpenAI returned an empty reply")
        recordUsage(root)
        return text
    }

    /** Reports the response's own usage block, when it carries one. */
    private fun recordUsage(root: Map<*, *>) {
        val usage = root["usage"] as? Map<*, *> ?: return
        usageSink.record(
            id,
            model,
            jsonInt(usage, "prompt_tokens"),
            jsonInt(usage, "completion_tokens"),
        )
    }

    /** The account's live model catalog — every model, unfiltered. */
    override suspend fun listModels(): List<String> {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val result = transport.getJson(
            url = "$baseUrl/models",
            headers = mapOf("Authorization" to "Bearer $key"),
        )
        if (result.status !in 200..299) {
            throw EngineException("OpenAI model list failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *> ?: return emptyList()
        val data = root["data"] as? List<*> ?: return emptyList()
        return data.mapNotNull { entry ->
            (entry as? Map<*, *>)?.get("id") as? String
        }.sorted()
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
        const val DEFAULT_MODEL = "gpt-4o-mini"
        const val DEFAULT_BASE_URL = "https://api.openai.com/v1"
    }
}
