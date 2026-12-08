package com.alba.ai

import com.alba.ai.json.MiniJson
import com.alba.ai.transport.HttpTransport
import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * Gemini speech-to-text: the other half of her real voice.
 *
 * Why this exists (proven on Hassan's phone, 2026-12-08): the
 * device recognizer has no Moroccan Darija — asked for ar-MA
 * it dies with error 11 before hearing a word. Gemini
 * understands Darija natively, so ALBA records the utterance,
 * wraps it as WAV, and asks Gemini to transcribe it word for
 * word. The audio goes to Google with his own key and is never
 * stored on the device. Same key discipline as every engine:
 * fetched per call, never logged.
 */
class GeminiTranscriber(
    private val apiKeyProvider: () -> String?,
    private val transport: HttpTransport,
    private val modelProvider: () -> String = { GeminiEngine.DEFAULT_MODEL },
    private val languageTagProvider: () -> String = { "ar-MA" },
) {

    /**
     * Transcribes raw PCM16 mono samples at [sampleRate].
     * Returns the trimmed transcription; an empty string means
     * the audio held no speech. Provider failures throw
     * [EngineException] with the provider's own words.
     */
    suspend fun transcribe(pcm: ByteArray, sampleRate: Int): String {
        val key = apiKeyProvider()?.takeIf { it.isNotBlank() }
            ?: throw EngineException("Gemini API key is not configured")
        val wav = wrapWav(pcm, sampleRate)
        val payload = mapOf(
            "contents" to listOf(
                mapOf(
                    "parts" to listOf(
                        mapOf(
                            "inlineData" to mapOf(
                                "mimeType" to "audio/wav",
                                "data" to Base64.getEncoder().encodeToString(wav),
                            ),
                        ),
                        mapOf("text" to promptFor(languageTagProvider())),
                    ),
                ),
            ),
            "generationConfig" to mapOf("temperature" to 0),
        )
        val result = RateLimits.postWithRetry(
            transport = transport,
            url = "https://generativelanguage.googleapis.com/v1beta/models/${modelProvider()}:generateContent",
            headers = mapOf("x-goog-api-key" to key),
            body = MiniJson.stringify(payload),
        )
        if (result.status !in 200..299) {
            throw EngineException("Gemini transcription failed (HTTP ${result.status})${errorHint(result.body)}")
        }
        val root = MiniJson.parse(result.body) as? Map<*, *>
            ?: throw EngineException("Gemini transcription returned an unreadable response")
        val candidates = root["candidates"] as? List<*>
        val content = (candidates?.firstOrNull() as? Map<*, *>)?.get("content") as? Map<*, *>
        val parts = content?.get("parts") as? List<*>
        val text = parts
            ?.mapNotNull { (it as? Map<*, *>)?.get("text") as? String }
            ?.joinToString(" ")
        return text?.trim().orEmpty()
    }

    private fun promptFor(languageTag: String): String {
        val language = when {
            languageTag.startsWith("ar-MA") ->
                "Moroccan Darija (Moroccan Arabic, which may mix Arabic script words with French)"
            languageTag.startsWith("ar") -> "Arabic"
            languageTag.startsWith("fr") -> "French"
            languageTag.startsWith("en") -> "English"
            else -> languageTag
        }
        return "Transcribe the speech in this audio exactly as spoken, word for word, " +
            "in its original language and script. The speaker is speaking $language. " +
            "The speaker may address the assistant by name: Alba (written ألبا in Arabic). " +
            "Return ONLY the transcription — no translation, no commentary, no quotation marks. " +
            "If the audio contains no speech, return an empty string."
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
        /** Canonical 44-byte-header PCM WAV wrapping — the form Gemini accepts. */
        fun wrapWav(pcm: ByteArray, sampleRate: Int): ByteArray {
            val out = ByteArrayOutputStream(44 + pcm.size)
            fun ascii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
            fun u32(v: Int) {
                out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
                out.write((v shr 16) and 0xFF); out.write((v shr 24) and 0xFF)
            }
            fun u16(v: Int) {
                out.write(v and 0xFF); out.write((v shr 8) and 0xFF)
            }
            val byteRate = sampleRate * 2 // mono, 16-bit
            ascii("RIFF"); u32(36 + pcm.size); ascii("WAVE")
            ascii("fmt "); u32(16); u16(1); u16(1)
            u32(sampleRate); u32(byteRate); u16(2); u16(16)
            ascii("data"); u32(pcm.size)
            out.write(pcm)
            return out.toByteArray()
        }
    }
}
