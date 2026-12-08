package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpTransport
import java.util.Base64

/**
 * Gemini text-to-speech: ALBA's real voice, synthesized by the
 * provider — not the phone's built-in speech engine (Hassan's
 * order, 2026-12-08). Proven live with his own key before this
 * class was written: a Darija greeting came back as clean
 * 24 kHz PCM. Same key discipline as every engine: the key is
 * fetched per call, never stored or logged.
 *
 * Returns raw PCM (16-bit, mono, [SAMPLE_RATE] Hz) for the
 * voice layer's player.
 */
class GeminiSpeechSynthesizer(
    private val apiKeyProvider: () -> String?,
    private val transport: HttpTransport,
    private val model: String = DEFAULT_TTS_MODEL,
    private val voiceName: String = DEFAULT_VOICE,
) {

    suspend fun synthesize(text: String): ByteArray {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini API key is not configured")
        val payload = mapOf(
            "contents" to listOf(
                mapOf("parts" to listOf(mapOf("text" to text))),
            ),
            "generationConfig" to mapOf(
                "responseModalities" to listOf("AUDIO"),
                "speechConfig" to mapOf(
                    "voiceConfig" to mapOf(
                        "prebuiltVoiceConfig" to mapOf("voiceName" to voiceName),
                    ),
                ),
            ),
        )
        val result = transport.postJson(
            url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            headers = mapOf("x-goog-api-key" to key),
            body = MiniJson.stringify(payload),
        )
        if (result.status !in 200..299) {
            throw EngineException("Gemini voice failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *>
            ?: throw EngineException("Gemini voice returned an unreadable response")
        val candidates = root["candidates"] as? List<*>
        val content = (candidates?.firstOrNull() as? Map<*, *>)?.get("content") as? Map<*, *>
        val parts = content?.get("parts") as? List<*>
        val inlineData = parts
            ?.mapNotNull { (it as? Map<*, *>)?.get("inlineData") as? Map<*, *> }
            ?.firstOrNull()
        val encoded = inlineData?.get("data") as? String
            ?: throw EngineException("Gemini voice returned no audio")
        return try {
            Base64.getDecoder().decode(encoded)
        } catch (e: IllegalArgumentException) {
            throw EngineException("Gemini voice returned unreadable audio")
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
        const val SAMPLE_RATE = 24_000
        const val DEFAULT_TTS_MODEL = "gemini-2.5-flash-preview-tts"
        const val DEFAULT_VOICE = "Aoede"
    }
}
