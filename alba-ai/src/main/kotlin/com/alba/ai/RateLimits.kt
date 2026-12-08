package com.alba.ai

import com.alba.ai.transport.HttpResult
import com.alba.ai.transport.HttpTransport
import kotlinx.coroutines.delay

/**
 * Free-tier reality (proven on Hassan's phone 2026-12-08):
 * Gemini's flash models allow only a handful of requests per
 * minute, so a quick burst of messages earns an HTTP 429 with
 * a "retry in N s" hint. A professional client does not dump
 * that raw error on the user: it waits the provider's own
 * suggested pause and tries ONCE more. Only if the limit
 * persists does the chat layer hear about it — as the short
 * [RATE_LIMITED] marker, which it renders in the user's
 * language instead of a provider log.
 */
object RateLimits {

    /** Marker message of the EngineException thrown when a 429 survives the retry. */
    const val RATE_LIMITED = "RATE_LIMITED"

    private const val MAX_WAIT_MS = 20_000L
    private const val DEFAULT_WAIT_MS = 5_000L

    /** Extracts the provider's suggested retry delay from a 429 body. */
    fun retryDelayMs(body: String?): Long {
        if (body == null) return DEFAULT_WAIT_MS
        // Gemini: "Please retry in 12.331643129s."
        val retryIn = Regex("""retry in ([\d.]+)\s*s""").find(body)
        if (retryIn != null) {
            return ((retryIn.groupValues[1].toDoubleOrNull() ?: 5.0) * 1000).toLong()
                .coerceIn(500L, MAX_WAIT_MS)
        }
        // Google API RetryInfo JSON: "retryDelay": "12s"
        val retryDelay = Regex(""""retryDelay"\s*:\s*"([\d.]+)s"""").find(body)
        if (retryDelay != null) {
            return ((retryDelay.groupValues[1].toDoubleOrNull() ?: 5.0) * 1000).toLong()
                .coerceIn(500L, MAX_WAIT_MS)
        }
        return DEFAULT_WAIT_MS
    }

    /**
     * POSTs, and on a 429 waits the provider's suggested pause
     * and retries exactly once. A second 429 throws
     * EngineException([RATE_LIMITED]).
     */
    suspend fun postWithRetry(
        transport: HttpTransport,
        url: String,
        headers: Map<String, String>,
        body: String,
    ): HttpResult {
        var result = transport.postJson(url, headers, body)
        if (result.status == 429) {
            delay(retryDelayMs(result.body) + 300L)
            result = transport.postJson(url, headers, body)
            if (result.status == 429) throw EngineException(RATE_LIMITED)
        }
        return result
    }
}
