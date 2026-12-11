package com.alba.ai.transport

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible

/** One completed HTTP exchange. */
data class HttpResult(
    val status: Int,
    val body: String,
)

/**
 * The single seam every provider call goes through, so engines
 * are unit-testable with a fake and the wire implementation can
 * change without touching them.
 */
interface HttpTransport {
    suspend fun postJson(url: String, headers: Map<String, String>, body: String): HttpResult

    suspend fun getJson(url: String, headers: Map<String, String>): HttpResult
}

/** A streaming open failed with this HTTP status. */
class StreamHttpException(val status: Int) : Exception("HTTP $status")

/**
 * Opens a POST and hands back the live response stream — the
 * seam for server-sent events (a reply arriving token by
 * token). Throws [StreamHttpException] on a non-2xx status.
 */
fun interface StreamingTransport {
    fun openStream(url: String, headers: Map<String, String>, body: String): java.io.InputStream
}

/** Production streaming transport over [HttpURLConnection]. Sends no logs. */
class UrlConnectionStreamingTransport(
    private val timeoutMs: Int = 60_000,
) : StreamingTransport {
    override fun openStream(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): java.io.InputStream {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = timeoutMs
        connection.readTimeout = timeoutMs
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        if (status !in 200..299) {
            connection.disconnect()
            throw StreamHttpException(status)
        }
        return connection.inputStream
    }
}

/** Production transport over [HttpURLConnection]. Sends no logs. */
class UrlConnectionTransport(
    private val timeoutMs: Int = 60_000,
) : HttpTransport {
    override suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        body: String,
    ): HttpResult = runInterruptible(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
            HttpResult(status = status, text)
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun getJson(
        url: String,
        headers: Map<String, String>,
    ): HttpResult = runInterruptible(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.readBytes()?.toString(Charsets.UTF_8) ?: ""
            HttpResult(status = status, text)
        } finally {
            connection.disconnect()
        }
    }
}
