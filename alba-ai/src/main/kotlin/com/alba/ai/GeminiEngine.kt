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
    private val streamingTransport: com.alba.ai.transport.StreamingTransport? = null,
    private val usageSink: UsageSink = UsageSink.NONE,
) : AttachmentEngine {

    override val id: String = "gemini"
    override val displayName: String = "Gemini"

    override val capabilities: Set<EngineCapability> =
        setOf(EngineCapability.VISION, EngineCapability.DOCUMENT)

    /** The user's chosen model wins; the built-in default is the fallback. */
    override val model: String
        get() = modelOverride()?.takeIf { it.isNotBlank() } ?: defaultModel

    /**
     * The probe pings on the pinned lite model, never on the
     * chat model: the chat model may sit behind a tiny free
     * quota (his gemini-3.6-flash: 5 requests/minute), and a
     * probe that burns that quota — then reports the engine
     * dead when the quota bites — hands his whole conversation
     * to a slower engine (proven on his phone 2026-12-09:
     * "Answering with NVIDIA" while Gemini was merely limited).
     * A rate-limit answer still proves the engine: the provider
     * answered, the key is valid, the model exists — quota is a
     * state, not a death, and a real chat surfaces RATE_LIMITED
     * honestly when it actually hits the wall.
     */
    override suspend fun probe(): Boolean = probeDiagnostic().startsWith("answers ✓")

    override suspend fun probeDiagnostic(): String = try {
        val reply = replyText(
            callGemini(
                buildPayload(listOf(ChatTurn(ChatRole.USER, "ping"))),
                modelId = PROBE_MODEL,
            ),
        )
        if (reply.isNotBlank()) "answers ✓" else "does not answer ✗"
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
        // An empty reply from Gemini is usually transient (a
        // candidate with no parts and no block reason — seen
        // live on Hassan's phone in a voice turn, 2026-12-10).
        // One honest retry before the failure reaches him.
        val payload = buildPayload(turns)
        return try {
            replyText(callGemini(payload))
        } catch (e: EngineException) {
            if (e.message?.startsWith("Gemini returned an empty reply") == true) {
                replyText(callGemini(payload))
            } else {
                throw e
            }
        }
    }

    /**
     * The same conversation, streamed: [onText] receives the
     * reply-so-far as each part lands, and the full text is
     * returned at the end. Without a streaming transport this
     * degrades honestly to one whole delivery. A 429 at the
     * door is the shared RATE_LIMITED marker, as everywhere.
     */
    suspend fun chatStreamed(
        turns: List<ChatTurn>,
        onText: suspend (String) -> Unit,
    ): String {
        val streamer = streamingTransport
        if (streamer == null) {
            val whole = chat(turns)
            onText(whole)
            return whole
        }
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini API key is not configured")
        val body = MiniJson.stringify(buildPayload(turns))
        val url = "https://generativelanguage.googleapis.com/v1beta/models/" +
            "$model:streamGenerateContent?alt=sse"
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val stream = try {
                streamer.openStream(url, mapOf("x-goog-api-key" to key), body)
            } catch (e: com.alba.ai.transport.StreamHttpException) {
                if (e.status == 429) {
                    throw EngineException(RateLimits.RATE_LIMITED)
                }
                throw EngineException("Gemini request failed (HTTP ${e.status})")
            }
            val accumulated = StringBuilder()
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val root = try {
                        MiniJson.parse(data) as? Map<*, *>
                    } catch (e: Exception) {
                        null
                    } ?: continue
                    val piece = try {
                        replyText(root)
                    } catch (e: EngineException) {
                        null
                    }
                    if (!piece.isNullOrEmpty()) {
                        accumulated.append(piece)
                        onText(accumulated.toString())
                    }
                }
            }
            accumulated.toString().takeIf { it.isNotBlank() }
                ?: throw EngineException("Gemini returned an empty reply")
        }
    }

    /** One web source behind a grounded answer. */
    data class Source(val title: String, val url: String)

    /** A grounded answer: her words plus where they came from. */
    data class GroundedReply(val text: String, val sources: List<Source>)

    /**
     * Conversation with Google Search grounding — «ابحث لي عن
     * معلومة», the founding idea's first acceptance case. The
     * reply text is hers; the sources are Google's own
     * grounding chunks, so what she claims can be checked.
     */
    suspend fun chatGrounded(turns: List<ChatTurn>): GroundedReply {
        val payload = buildPayload(turns)
        payload["tools"] = listOf(mapOf("google_search" to emptyMap<String, Any>()))
        val root = callGemini(payload)
        val text = replyText(root)
        val candidate = (root["candidates"] as? List<*>)?.firstOrNull() as? Map<*, *>
        val metadata = candidate?.get("groundingMetadata") as? Map<*, *>
        val chunks = metadata?.get("groundingChunks") as? List<*> ?: emptyList<Any>()
        val sources = chunks.mapNotNull { chunk ->
            val web = (chunk as? Map<*, *>)?.get("web") as? Map<*, *> ?: return@mapNotNull null
            val uri = web["uri"] as? String ?: return@mapNotNull null
            Source(title = (web["title"] as? String) ?: uri, url = uri)
        }.distinctBy { it.url }
        return GroundedReply(text, sources)
    }

    /**
     * Conversation where his last message carries an attached
     * file (image or PDF) as inline data — «حللي هذا الملف».
     * Gemini is the vision engine of this house.
     */
    override suspend fun chatWithAttachment(
        turns: List<ChatTurn>,
        mimeType: String,
        base64Data: String,
    ): String {
        val payload = buildPayload(turns)
        @Suppress("UNCHECKED_CAST")
        val contents = payload["contents"] as MutableList<MutableMap<String, Any?>>
        val lastUser = contents.lastOrNull { it["role"] == "user" }
            ?: throw EngineException("Gemini conversation has no user message to answer")
        @Suppress("UNCHECKED_CAST")
        val parts = lastUser["parts"] as MutableList<Any?>
        parts.add(
            mapOf(
                "inline_data" to mapOf(
                    "mime_type" to mimeType,
                    "data" to base64Data,
                ),
            ),
        )
        return replyText(callGemini(payload))
    }

    /** Builds the request body: system instruction + trimmed contents. */
    private fun buildPayload(turns: List<ChatTurn>): MutableMap<String, Any?> {
        val systemText = turns.firstOrNull { it.role == ChatRole.SYSTEM }?.text
        val contents = turns.filter { it.role != ChatRole.SYSTEM }.map { turn ->
            mutableMapOf<String, Any?>(
                "role" to if (turn.role == ChatRole.ASSISTANT) "model" else "user",
                "parts" to mutableListOf<Any?>(mapOf("text" to turn.text)),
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
        return payload
    }

    /** Sends one generateContent call; returns the parsed root. */
    private suspend fun callGemini(
        payload: Map<String, Any?>,
        modelId: String = model,
    ): Map<*, *> {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini API key is not configured")
        val result = RateLimits.postWithRetry(
            transport = transport,
            url = "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent",
            headers = mapOf("x-goog-api-key" to key),
            body = MiniJson.stringify(payload),
        )
        if (result.status !in 200..299) {
            throw EngineException("Gemini request failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *>
            ?: throw EngineException("Gemini returned an unreadable response")
        // Every generateContent path funnels through here —
        // chat, search grounding, attachments — so the usage
        // block is reported exactly once per real call.
        val usage = root["usageMetadata"] as? Map<*, *>
        if (usage != null) {
            usageSink.record(
                id,
                modelId,
                jsonInt(usage, "promptTokenCount"),
                jsonInt(usage, "candidatesTokenCount"),
            )
        }
        return root
    }

    /** The reply text of a generateContent response root. */
    private fun replyText(root: Map<*, *>): String {
        val candidates = root["candidates"] as? List<*>
        val content = (candidates?.firstOrNull() as? Map<*, *>)?.get("content") as? Map<*, *>
        val parts = content?.get("parts") as? List<*>
        // ALL text parts are the reply — taking only the first
        // once cut a real answer down to a single letter on
        // Hassan's phone (2026-12-08).
        val text = parts
            ?.mapNotNull { (it as? Map<*, *>)?.get("text") as? String }
            ?.joinToString("")
        if (!text.isNullOrBlank()) return text
        // An empty reply must explain itself in the log he
        // sends me: WHY Gemini answered nothing (a safety
        // block, a token ceiling, or no reason at all).
        val candidate = (root["candidates"] as? List<*>)?.firstOrNull() as? Map<*, *>
        val finishReason = candidate?.get("finishReason") as? String
        val feedback = root["promptFeedback"] as? Map<*, *>
        val blockReason = feedback?.get("blockReason") as? String
        val why = listOfNotNull(
            finishReason?.let { "finishReason=$it" },
            blockReason?.let { "blockReason=$it" },
        ).joinToString(", ")
        throw EngineException(
            if (why.isEmpty()) {
                "Gemini returned an empty reply"
            } else {
                "Gemini returned an empty reply ($why)"
            },
        )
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

        /**
         * The probe's own model: the fast lite tier, whose
         * quota is far larger than a flagship chat model's —
         * the same decoupling the transcription path uses.
         */
        const val PROBE_MODEL = "gemini-3.5-flash-lite"
    }
}
