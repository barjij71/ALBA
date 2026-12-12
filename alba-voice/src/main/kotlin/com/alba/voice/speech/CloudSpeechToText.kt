package com.alba.voice.speech

import android.Manifest
import androidx.annotation.RequiresPermission
import com.alba.voice.audio.PcmCapture
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch

/**
 * Cloud speech-to-text: records the utterance with the plain
 * microphone capture and hands the PCM to a transcriber (in
 * the app: Gemini, which understands Moroccan Darija — the
 * device recognizer does not, and dies with error 11 when
 * asked, proven on Hassan's phone 2026-12-08).
 *
 * A session ends when [stopListening] is called (PTT release),
 * when speech is followed by a beat of silence (live mode),
 * or at the capture cap. Only then is the audio sent — one
 * request per utterance, nothing streamed, nothing stored.
 */
class CloudSpeechToText(
    private val captureFactory: () -> PcmCapture,
    private val transcriber: suspend (ByteArray, Int) -> String,
    private val sampleRate: Int = SAMPLE_RATE,
) : SpeechToText {

    @Volatile
    private var stopSignal: CompletableDeferred<Unit>? = null

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun listen(): Flow<SttEvent> = callbackFlow {
        // A FRESH capture per session: sessions overlap in real
        // life (the barge-in watch runs while a turn ends, the
        // next listen starts as the old flow closes), and one
        // shared recorder's stop() used to kill the NEXT
        // session's microphone — she went deaf after the first
        // answer and no turn ever completed again (2026-12-09).
        val capture = captureFactory()
        val pcm = ByteArrayOutputStream()
        val lock = Any()

        // Shared between the capture thread and the watcher
        // coroutine — atomics, since locals cannot be @Volatile.
        val lastLevel = java.util.concurrent.atomic.AtomicReference(0f)
        val heardSpeech = java.util.concurrent.atomic.AtomicBoolean(false)
        val capturedMs = java.util.concurrent.atomic.AtomicLong(0L)
        val lastSpeechAtMs = java.util.concurrent.atomic.AtomicLong(0L)

        val signal = CompletableDeferred<Unit>()
        stopSignal = signal

        capture.start(
            onLevel = { level ->
                lastLevel.set(level)
                trySend(SttEvent.Level(level))
            },
            onChunk = { samples, count ->
                synchronized(lock) {
                    for (i in 0 until count) {
                        val s = samples[i].toInt()
                        pcm.write(s and 0xFF)
                        pcm.write((s shr 8) and 0xFF)
                    }
                }
                val now = capturedMs.addAndGet(count * 1000L / sampleRate)
                if (lastLevel.get() >= SPEECH_LEVEL) {
                    heardSpeech.set(true)
                    lastSpeechAtMs.set(now)
                }
            },
        )

        // Silence/cap watcher: live mode has no button release,
        // so a finished utterance must end itself. The last
        // condition is a WALL-CLOCK deadline: if the capture
        // died silently (no chunks ever arrive), capturedMs
        // never grows and the capture cap alone would leave
        // this session — and the whole conversation — hanging
        // forever. A turn must always end.
        val startedAtMs = System.currentTimeMillis()
        val watcher = launch {
            while (!signal.isCompleted) {
                delay(WATCH_INTERVAL_MS)
                if (heardSpeech.get() &&
                    capturedMs.get() - lastSpeechAtMs.get() >= SILENCE_MS
                ) {
                    signal.complete(Unit)
                }
                if (capturedMs.get() >= MAX_CAPTURE_MS) {
                    signal.complete(Unit)
                }
                if (System.currentTimeMillis() - startedAtMs >= MAX_CAPTURE_MS + 5_000L) {
                    signal.complete(Unit)
                }
            }
        }

        signal.await()
        watcher.cancel()
        capture.stop()
        if (stopSignal === signal) stopSignal = null

        val bytes = synchronized(lock) { pcm.toByteArray() }
        when {
            bytes.isEmpty() || !heardSpeech.get() ->
                trySend(SttEvent.Error("no speech heard"))
            else -> try {
                val text = transcriber(bytes, sampleRate)
                if (text.isBlank()) {
                    trySend(SttEvent.Error("no speech heard"))
                } else {
                    trySend(SttEvent.Final(text))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                // The session ending on purpose is not an
                // error — never report it as one.
                throw e
            } catch (e: InterruptedException) {
                // Stop interrupts the blocking capture thread;
                // that is the session ending on purpose, not
                // an error (Hassan's log 2026-12-12).
            } catch (e: Exception) {
                trySend(SttEvent.Error(e.message ?: "transcription failed"))
            }
        }
        close()
        awaitClose { capture.stop() }
    }

    override fun stopListening() {
        stopSignal?.complete(Unit)
    }

    companion object {
        const val SAMPLE_RATE = 16_000

        /** RMS level above which a buffer counts as speech. */
        const val SPEECH_LEVEL = 0.12f

        /** Silence after speech that ends a live-mode utterance. */
        const val SILENCE_MS = 1_000L

        /** Hard cap on one utterance. */
        const val MAX_CAPTURE_MS = 30_000L

        const val WATCH_INTERVAL_MS = 120L
    }
}
