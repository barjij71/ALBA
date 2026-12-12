package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpTransport

/**
 * Anthropic (Claude) via the Messages API, spoken directly.
 *
 * Anthropic is NOT OpenAI-shaped: the key travels in an
 * `x-api-key` header with an `anthropic-version`, the system
 * prompt is a top-level field rather than a message, and
 * `max_tokens` is required. The conversation must start with
 * a user turn and alternate roles, so leading assistant turns
 * are dropped and consecutive same-role turns are merged —
 * the same honesty discipline as every other engine here:
 * the key arrives through [apiKeyProvider] at call time, is
 * never stored or logged, and a missing key means probe fails
 * and chat refuses with no HTTP call made.
 */
class AnthropicEngine(
    private val apiKeyProvider: () -> String?,
    private val transport: HttpTransport,
    private val defaultModel: String = DEFAULT_MODEL,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val modelOverride: () -> String? = { null },
    private val usageSink: UsageSink = UsageSink.NONE,
    private val streamingTransport: com.alba.ai.transport.StreamingTransport? = null,
) : AttachmentEngine {

    override val id: String = "anthropic"
    override val displayName: String = "Anthropic"

    override val capabilities: Set<EngineCapability> =
        setOf(EngineCapability.VISION, EngineCapability.DOCUMENT)

    /** The user's chosen model wins; the built-in default is the fallback. */
    override val model: String
        get() = modelOverride()?.takeIf { it.isNotBlank() } ?: defaultModel

    /** A rate-limit answer still proves the engine (see OpenAiEngine). */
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
        send(turns, attachmentBlock = null)

    suspend fun chatStreamed(
        turns: List<ChatTurn>,
        onText: suspend (String) -> Unit,
    ): String {
        val streamer = streamingTransport ?: run {
            val whole = chat(turns); onText(whole); return whole
        }
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Anthropic API key is not configured")
        val system = turns.filter { it.role == ChatRole.SYSTEM }
            .joinToString("\n\n") { it.text }.takeIf { it.isNotBlank() }
        val payload = mutableMapOf<String, Any>(
            "model" to model, "max_tokens" to MAX_TOKENS,
            "messages" to anthropicMessages(turns), "stream" to true,
        )
        if (system != null) payload["system"] = system
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val stream = try {
                streamer.openStream(
                    "$baseUrl/messages",
                    mapOf("x-api-key" to key, "anthropic-version" to API_VERSION),
                    MiniJson.stringify(payload),
                )
            } catch (e: com.alba.ai.transport.StreamHttpException) {
                if (e.status == 429) throw EngineException(RateLimits.RATE_LIMITED)
                throw EngineException("Anthropic request failed (HTTP ${e.status})")
            }
            val acc = StringBuilder()
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    val root = runCatching { MiniJson.parse(data) as? Map<*, *> }.getOrNull() ?: continue
                    if (root["type"] == "content_block_delta") {
                        val delta = root["delta"] as? Map<*, *>
                        val text = delta?.get("text") as? String
                        if (!text.isNullOrEmpty()) { acc.append(text); onText(acc.toString()) }
                    }
                }
            }
            acc.toString().takeIf { it.isNotBlank() }
                ?: throw EngineException("Anthropic returned an empty reply")
        }
    }

    /**
     * Her eyes through Claude (Phase 15): images ride as image
     * blocks, PDFs as document blocks, in the last user turn.
     */
    override suspend fun chatWithAttachment(
        turns: List<ChatTurn>,
        mimeType: String,
        base64Data: String,
    ): String {
        val blockType = when {
            mimeType.startsWith("image/") -> "image"
            mimeType == "application/pdf" -> "document"
            else -> throw EngineException("Anthropic cannot read $mimeType attachments")
        }
        return send(
            turns,
            attachmentBlock = mapOf(
                "type" to blockType,
                "source" to mapOf(
                    "type" to "base64",
                    "media_type" to mimeType,
                    "data" to base64Data,
                ),
            ),
        )
    }

    private suspend fun send(
        turns: List<ChatTurn>,
        attachmentBlock: Map<String, Any?>?,
    ): String {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Anthropic API key is not configured")
        val system = turns.filter { it.role == ChatRole.SYSTEM }
            .joinToString("\n\n") { it.text }
            .takeIf { it.isNotBlank() }
        val plain = anthropicMessages(turns)
        if (plain.isEmpty()) {
            throw EngineException("Anthropic needs a user turn to answer")
        }
        val messages: List<Map<String, Any?>> = if (attachmentBlock == null) {
            plain
        } else {
            val lastUserIndex = plain.indexOfLast { it["role"] == "user" }
            if (lastUserIndex < 0) {
                throw EngineException("Anthropic needs a user turn to answer")
            }
            plain.mapIndexed { index, message ->
                if (index == lastUserIndex) {
                    mapOf(
                        "role" to "user",
                        "content" to listOf(
                            attachmentBlock,
                            mapOf("type" to "text", "text" to (message["content"] ?: "")),
                        ),
                    )
                } else {
                    message
                }
            }
        }
        val payload = mutableMapOf<String, Any>(
            "model" to model,
            "max_tokens" to MAX_TOKENS,
            "messages" to messages,
        )
        if (system != null) payload["system"] = system
        val result = RateLimits.postWithRetry(
            transport = transport,
            url = "$baseUrl/messages",
            headers = mapOf(
                "x-api-key" to key,
                "anthropic-version" to API_VERSION,
            ),
            body = MiniJson.stringify(payload),
        )
        if (result.status !in 200..299) {
            throw EngineException("Anthropic request failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *>
            ?: throw EngineException("Anthropic returned an unreadable response")
        val content = root["content"] as? List<*>
        val text = content.orEmpty()
            .mapNotNull { block -> (block as? Map<*, *>)?.takeIf { it["type"] == "text" }?.get("text") as? String }
            .joinToString("")
        val reply = text.takeIf { it.isNotBlank() }
            ?: throw EngineException("Anthropic returned an empty reply")
        val usage = root["usage"] as? Map<*, *>
        if (usage != null) {
            usageSink.record(
                id,
                model,
                jsonInt(usage, "input_tokens"),
                jsonInt(usage, "output_tokens"),
            )
        }
        return reply
    }

    /** The account's live model catalog — every model, unfiltered. */
    override suspend fun listModels(): List<String> {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() } ?: return emptyList()
        val result = transport.getJson(
            url = "$baseUrl/models",
            headers = mapOf(
                "x-api-key" to key,
                "anthropic-version" to API_VERSION,
            ),
        )
        if (result.status !in 200..299) {
            throw EngineException("Anthropic model list failed (HTTP ${result.status})${errorHint(result.body)}")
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
        const val DEFAULT_MODEL = "claude-haiku-4-5"
        const val DEFAULT_BASE_URL = "https://api.anthropic.com/v1"
        const val API_VERSION = "2023-06-01"
        const val MAX_TOKENS = 1024

        /**
         * Anthropic's shape rules: no system turns inside the
         * list, the first turn must be the user's, and roles
         * must alternate — consecutive same-role turns merge.
         */
        fun anthropicMessages(turns: List<ChatTurn>): List<Map<String, String>> {
            val conversational = turns.filter { it.role != ChatRole.SYSTEM }
                .dropWhile { it.role == ChatRole.ASSISTANT }
            val merged = mutableListOf<Pair<String, String>>()
            for (turn in conversational) {
                val role = if (turn.role == ChatRole.USER) "user" else "assistant"
                if (merged.isNotEmpty() && merged.last().first == role) {
                    merged[merged.lastIndex] = role to (merged.last().second + "\n\n" + turn.text)
                } else {
                    merged += role to turn.text
                }
            }
            return merged.map { (role, text) -> mapOf("role" to role, "content" to text) }
        }
    }
}
