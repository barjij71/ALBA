package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpTransport

/**
 * Any provider that speaks the OpenAI chat-completions dialect
 * — Groq, NVIDIA NIM, and their kin. One honest implementation
 * for all of them: same key discipline (fetched per call from
 * [apiKeyProvider], never stored or logged), same probe truth,
 * same live model catalog behind the Settings picker.
 */
class OpenAiCompatibleEngine(
    override val id: String,
    override val displayName: String,
    private val baseUrl: String,
    private val defaultModel: String,
    private val apiKeyProvider: () -> String?,
    private val transport: HttpTransport,
    private val modelOverride: () -> String? = { null },
    private val modelFilter: (String) -> Boolean = { true },
    private val usageSink: UsageSink = UsageSink.NONE,
) : ConversationalEngine {

    override val model: String
        get() = modelOverride()?.takeIf { it.isNotBlank() } ?: defaultModel

    /**
     * A rate-limit answer still proves the engine: the
     * provider answered, the key is valid, the model exists —
     * quota is a state, not a death (his Gemini probe failed
     * exactly this way 2026-12-09 and slow NVIDIA inherited
     * his whole conversation). A real chat surfaces
     * RATE_LIMITED honestly when it actually hits the wall.
     */
    override suspend fun probe(): Boolean = probeDiagnostic().startsWith("answers ✓")

    override suspend fun probeDiagnostic(): String = try {
        if (chat(listOf(ChatTurn(ChatRole.USER, "ping"))).isNotBlank()) {
            "answers ✓"
        } else {
            "does not answer ✗"
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: EngineException) {
        if (e.message == RateLimits.RATE_LIMITED) {
            "answers ✓ (provider rate limited the probe)"
        } else {
            "probe error: ${e.message ?: "provider error"}"
        }
    } catch (e: Exception) {
        "probe error: ${e.message ?: e.javaClass.simpleName}"
    }

    override suspend fun chat(turns: List<ChatTurn>): String {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("$displayName API key is not configured")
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
            throw EngineException("$displayName request failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *>
            ?: throw EngineException("$displayName returned an unreadable response")
        val choices = root["choices"] as? List<*>
        val message = (choices?.firstOrNull() as? Map<*, *>)?.get("message") as? Map<*, *>
        val content = message?.get("content") as? String
        val text = content?.takeIf { it.isNotBlank() }
            ?: throw EngineException("$displayName returned an empty reply")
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

    /** The account's live model catalog, filtered to chat models. */
    override suspend fun listModels(): List<String> {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val result = transport.getJson(
            url = "$baseUrl/models",
            headers = mapOf("Authorization" to "Bearer $key"),
        )
        if (result.status !in 200..299) {
            throw EngineException("$displayName model list failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *> ?: return emptyList()
        val data = root["data"] as? List<*> ?: return emptyList()
        return data.mapNotNull { entry ->
            ((entry as? Map<*, *>)?.get("id") as? String)?.takeIf(modelFilter)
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
}
