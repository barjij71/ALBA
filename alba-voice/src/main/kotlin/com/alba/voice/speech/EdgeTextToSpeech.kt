package com.alba.voice.speech

import android.content.Context
import android.media.MediaPlayer
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Her natural voice without any key (Hassan 2026-12-12):
 * Microsoft Edge Read Aloud neural voices — ar-MA Mouna for
 * Darija/Arabic, en-US Aria, fr-FR Denise. Free, no quota
 * key to run out; device TTS stays the offline fallback.
 * Protocol mirrors rany2/edge-tts (MIT).
 */
class EdgeTextToSpeech(
    private val context: Context,
    private val languageTag: () -> String,
    private val rateProvider: () -> Float = { 1f },
) : TextToSpeech {

    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stopped = false

    override fun speak(text: String): Flow<TtsEvent> = flow {
        stopped = false
        try {
            val voice = voiceFor(detectTag(text, languageTag()))
            val mp3 = synthesize(text, voice)
            if (stopped) return@flow
            emit(TtsEvent.Started)
            play(mp3)
            emit(TtsEvent.Done)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A refused connection must hand over to the next
            // voice, never crash the app (403 on Hassan's
            // phone 2026-12-12).
            emit(TtsEvent.Error(e.message ?: "edge voice failed"))
        }
    }.flowOn(Dispatchers.IO)

    override fun stopSpeaking() {
        stopped = true
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    private suspend fun play(mp3: ByteArray) {
        val file = File(context.cacheDir, "alba-edge-tts.mp3")
        file.writeBytes(mp3)
        suspendCancellableCoroutine { cont ->
            val mp = MediaPlayer()
            player = mp
            mp.setDataSource(file.absolutePath)
            mp.setOnCompletionListener {
                it.release()
                if (cont.isActive) cont.resume(Unit)
            }
            mp.setOnErrorListener { p, _, _ ->
                p.release()
                if (cont.isActive) {
                    cont.resumeWithException(
                        IllegalStateException("edge voice playback failed"),
                    )
                }
                true
            }
            cont.invokeOnCancellation { runCatching { mp.release() } }
            mp.prepare()
            mp.start()
        }
    }

    private suspend fun synthesize(text: String, voice: String): ByteArray =
        suspendCancellableCoroutine { cont ->
            val connectionId = UUID.randomUUID().toString().replace("-", "")
            val url = "wss://speech.platform.bing.com/consumer/speech/" +
                "synthesize/readaloud/edge/v1?TrustedClientToken=$TOKEN" +
                "&Sec-MS-GEC=${secMsGec()}&Sec-MS-GEC-Version=2-143.0.3650.75" +
                "&ConnectionId=$connectionId"
            val request = Request.Builder()
                .url(url)
                .header("Origin", "chrome-extension://jdiccldimpdaibmpdkjnbmckianbfold")
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36 Edg/143.0.0.0",
                )
                .header("Cookie", "muid=${UUID.randomUUID().toString().replace("-", "").uppercase()};")
                .header("Pragma", "no-cache")
                .header("Cache-Control", "no-cache")
                .header("Accept-Encoding", "gzip, deflate, br")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Sec-CH-UA", "\" Not;A Brand\";v=\"99\", \"Microsoft Edge\";v=\"143\", \"Chromium\";v=\"143\"")
                .header("Sec-CH-UA-Mobile", "?0")
                .header("Sec-CH-UA-Platform", "\"Windows\"")
                .build()
            val audio = java.io.ByteArrayOutputStream()
            val client = OkHttpClient()
            val ws = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    val ts = java.util.Date().toString()
                    webSocket.send(
                        "X-Timestamp:$ts\r\nContent-Type:application/json; charset=utf-8\r\n" +
                            "Path:speech.config\r\n\r\n" +
                            """{"context":{"synthesis":{"audio":{"metadataoptions":{"sentenceBoundaryEnabled":"false","wordBoundaryEnabled":"false"},"outputFormat":"audio-24khz-48kbitrate-mono-mp3"}}}}""",
                    )
                    val rate = ((rateProvider() - 1f) * 100).toInt()
                    val rateStr = if (rate >= 0) "+$rate%" else "$rate%"
                    val ssml = "<speak version='1.0' " +
                        "xmlns='http://www.w3.org/2001/10/synthesis' xml:lang='en-US'>" +
                        "<voice name='$voice'><prosody pitch='+0Hz' rate='$rateStr' " +
                        "volume='+0%'>${escapeXml(text)}</prosody></voice></speak>"
                    webSocket.send(
                        "X-RequestId:$connectionId\r\nContent-Type:application/ssml+xml\r\n" +
                            "X-Timestamp:$ts\r\nPath:ssml\r\n\r\n$ssml",
                    )
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.contains("Path:turn.end")) {
                        webSocket.close(1000, null)
                        if (cont.isActive) {
                            val bytes = audio.toByteArray()
                            if (bytes.isEmpty()) {
                                cont.resumeWithException(
                                    IllegalStateException("edge voice returned no audio"),
                                )
                            } else {
                                cont.resume(bytes)
                            }
                        }
                    }
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    val data = bytes.toByteArray()
                    if (data.size < 2) return
                    val headerLen = ((data[0].toInt() and 0xff) shl 8) or
                        (data[1].toInt() and 0xff)
                    val start = 2 + headerLen
                    if (start < data.size) {
                        audio.write(data, start, data.size - start)
                    }
                }

                override fun onFailure(
                    webSocket: WebSocket,
                    t: Throwable,
                    response: Response?,
                ) {
                    if (cont.isActive) cont.resumeWithException(t)
                }
            })
            cont.invokeOnCancellation { ws.cancel() }
        }

    companion object {
        private const val TOKEN = "6A5AA1D4EAFF4E9FB37E23D68491D6F4"

        fun detectTag(text: String, fallback: String): String =
            if (text.any { it in '\u0600'..'\u06FF' }) "ar-SA" else fallback

        fun voiceFor(tag: String): String = when {
            tag.startsWith("ar") -> "ar-SA-ZariyahNeural"
            tag.startsWith("fr") -> "fr-FR-DeniseNeural"
            else -> "en-US-AriaNeural"
        }

        fun secMsGec(nowMs: Long = System.currentTimeMillis()): String {
            var seconds = nowMs / 1000 + 11644473600L
            seconds -= seconds % 300
            val ticks = seconds * 10_000_000L
            val hash = MessageDigest.getInstance("SHA-256")
                .digest("$ticks$TOKEN".toByteArray(Charsets.US_ASCII))
            return hash.joinToString("") { "%02X".format(it) }
        }

        fun escapeXml(text: String): String = text
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")
    }
}
