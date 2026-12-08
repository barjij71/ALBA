package com.alba.ai

import com.alba.ai.transport.HttpResult
import com.alba.ai.transport.HttpTransport

/** Records every request and plays back scripted responses. */
class FakeTransport(vararg scripted: HttpResult) : HttpTransport {
    private val remaining = ArrayDeque(scripted.toList())
    val requests = mutableListOf<Triple<String, Map<String, String>, String>>()

    override suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): HttpResult {
        requests += Triple(url, headers, body)
        return if (remaining.isEmpty()) {
            HttpResult(200, "{}")
        } else {
            remaining.removeFirst()
        }
    }

    override suspend fun getJson(
        url: String,
        headers: Map<String, String>,
    ): HttpResult {
        requests += Triple(url, headers, "")
        return if (remaining.isEmpty()) {
            HttpResult(200, "{}")
        } else {
            remaining.removeFirst()
        }
    }
}
