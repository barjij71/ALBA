package com.alba.voice.speech

import android.content.Context
import android.media.MediaPlayer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Her voice through Termux (Hassan 2026-12-13): a localhost
 * service in Termux on his phone synthesizes speech, Alba
 * plays it. Heavy work lives in Termux, updatable in small
 * pieces; if Termux is asleep this emits Error and the
 * chain falls back — never silence, never a crash.
 */
class TermuxTextToSpeech(
    private val context: Context,
    private val languageTag: () -> String,
    private val rateProvider: () -> Float = { 1f },
    private val voiceProvider: () -> String = { "" },
) : TextToSpeech {

    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stopped = false

    override fun speak(text: String): Flow<TtsEvent> = flow {
        stopped = false
        try {
            val mp3 = synthesize(text)
            android.util.Log.i("AlbaTermuxVoice", "synthesized ${mp3.size} bytes")
            if (stopped) return@flow
            emit(TtsEvent.Started)
            play(mp3)
            emit(TtsEvent.Done)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("AlbaTermuxVoice", "failed", e)
            emit(TtsEvent.Error(e.message ?: "termux voice failed"))
        }
    }.flowOn(Dispatchers.IO)

    override fun stopSpeaking() {
        stopped = true
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    private fun synthesize(text: String): ByteArray {
        val lang = when {
            languageTag().startsWith("fr") -> "fr"
            languageTag().startsWith("en") -> "en"
            else -> "ar"
        }
        val pct = ((rateProvider() - 1f) * 100).toInt()
        val rate = if (pct >= 0) "+$pct%" else "$pct%"
        val body = "{\"text\":${jsonString(text)},\"lang\":\"$lang\",\"rate\":\"$rate\",\"voice\":${jsonString(voiceProvider())}}"
        val connection = URL("http://127.0.0.1:8765/speak")
            .openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 3_000
        connection.readTimeout = 30_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        if (connection.responseCode != 200) {
            throw IllegalStateException(
                "termux voice service answered ${connection.responseCode}",
            )
        }
        val audio = connection.inputStream.use { it.readBytes() }
        if (audio.isEmpty()) throw IllegalStateException("termux voice returned no audio")
        return audio
    }

    private suspend fun play(mp3: ByteArray) {
        val file = File(context.cacheDir, "termux-voice.mp3")
        file.writeBytes(mp3)
        suspendCancellableCoroutine<Unit> { continuation ->
            val mediaPlayer = MediaPlayer()
            player = mediaPlayer
            mediaPlayer.setDataSource(file.absolutePath)
            mediaPlayer.setOnCompletionListener {
                it.release()
                if (continuation.isActive) continuation.resume(Unit)
            }
            mediaPlayer.setOnErrorListener { mp, _, _ ->
                mp.release()
                if (continuation.isActive) continuation.resume(Unit)
                true
            }
            continuation.invokeOnCancellation {
                runCatching { mediaPlayer.stop() }
                runCatching { mediaPlayer.release() }
            }
            mediaPlayer.prepare()
            mediaPlayer.start()
        }
    }

    private fun jsonString(value: String): String {
        val out = StringBuilder("\"")
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c.code < 0x20) {
                    out.append("\\u%04x".format(c.code))
                } else {
                    out.append(c)
                }
            }
        }
        return out.append('"').toString()
    }
}
