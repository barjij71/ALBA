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
    private val streamingTransport: com.alba.ai.transport.StreamingTransport? = null,
) : AttachmentEngine {

    override val id: String = "openai"
    override val displayName: String = "OpenAI"

    /** Images yes; PDFs are not accepted by chat completions. */
    override val capabilities: Set<EngineCapability> =
        setOf(EngineCapability.VISION)

    /** The user's chosen model wins; the built-in default is the fallback. */
    override val model: String
        get() = modelOverride()?.takeIf { it.isNotBlank() } ?: defaultModel

    /**
     * A rate-limit answer still proves the engine: the
     * provider answered, the key is valid, the model exists —
     * quota is a state, not a death. A real chat surfaces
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

    override suspend fun chat(turns: List<ChatTurn>): String =
        send(turns, imageDataUri = null)

    suspend fun chatStreamed(
        turns: List<ChatTurn>,
        onText: suspend (String) -> Unit,
    ): String {
        val streamer = streamingTransport ?: run {
            val whole = chat(turns); onText(whole); return whole
        }
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("OpenAI API key is not configured")
        val payload = mapOf(
            "model" to model, "stream" to true,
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
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val stream = try {
                streamer.openStream(
                    "$baseUrl/chat/completions",
                    mapOf("Authorization" to "Bearer $key"),
                    MiniJson.stringify(payload),
                )
            } catch (e: com.alba.ai.transport.StreamHttpException) {
                if (e.status == 429) throw EngineException(RateLimits.RATE_LIMITED)
                throw EngineException("OpenAI request failed (HTTP ${e.status})")
            }
            val acc = StringBuilder()
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val root = runCatching { MiniJson.parse(data) as? Map<*, *> }.getOrNull() ?: continue
                    val choices = root["choices"] as? List<*>
                    val delta = (choices?.firstOrNull() as? Map<*, *>)?.get("delta") as? Map<*, *>
                    val text = delta?.get("content") as? String
                    if (!text.isNullOrEmpty()) { acc.append(text); onText(acc.toString()) }
                }
            }
            acc.toString().takeIf { it.isNotBlank() }
                ?: throw EngineException("OpenAI returned an empty reply")
        }
    }

    /**
     * Her eyes through OpenAI (Phase 15): the image rides as a
     * data-URI image_url part in the last user turn. PDFs are
     * not accepted by chat completions — DOCUMENT is not
     * declared, so routing never sends one here.
     */
    override suspend fun chatWithAttachment(
        turns: List<ChatTurn>,
        mimeType: String,
        base64Data: String,
    ): String {
        if (!mimeType.startsWith("image/")) {
            throw EngineException("OpenAI cannot read $mimeType attachments")
        }
        return send(turns, imageDataUri = "data:$mimeType;base64,$base64Data")
    }

    private suspend fun send(turns: List<ChatTurn>, imageDataUri: String?): String {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("OpenAI API key is not configured")
        val lastUserIndex = turns.indexOfLast { it.role == ChatRole.USER }
        val payload = mapOf(
            "model" to model,
            "messages" to turns.mapIndexed { index, turn ->
                val role = when (turn.role) {
                    ChatRole.SYSTEM -> "system"
                    ChatRole.USER -> "user"
                    ChatRole.ASSISTANT -> "assistant"
                }
                if (imageDataUri != null && index == lastUserIndex) {
                    mapOf(
                        "role" to role,
                        "content" to listOf(
                            mapOf("type" to "text", "text" to turn.text),
                            mapOf(
                                "type" to "image_url",
                                "image_url" to mapOf("url" to imageDataUri),
                            ),
                        ),
                    )
                } else {
                    mapOf("role" to role, "content" to turn.text)
                }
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
