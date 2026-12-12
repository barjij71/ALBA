package com.alba.voice.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * [SpeechToText] over Android's [SpeechRecognizer].
 *
 * The device may have no recognition service at all — that is
 * reported as an honest [SttEvent.Error], never faked. Partial
 * results stream as captions, RMS changes drive the voice ring,
 * and the final result closes the session.
 */
class AndroidSpeechToText(
    private val context: Context,
    private val languageTag: String = Locale.getDefault().toLanguageTag(),
) : SpeechToText {

    private var recognizer: SpeechRecognizer? = null

    override fun listen(): Flow<SttEvent> = callbackFlow {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            trySend(SttEvent.Error("no speech recognizer is available on this device"))
            close()
            return@callbackFlow
        }
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onRmsChanged(rmsdB: Float) {
                // Recognizer RMS runs roughly -2..10 dB; normalize.
                trySend(SttEvent.Level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)))
            }

            override fun onPartialResults(partialResults: Bundle?) {
                firstText(partialResults)?.let { trySend(SttEvent.Partial(it)) }
            }

            override fun onResults(results: Bundle?) {
                val text = firstText(results)
                if (text.isNullOrBlank()) {
                    trySend(SttEvent.Error("nothing was recognized"))
                } else {
                    trySend(SttEvent.Final(text))
                }
                close()
            }

            override fun onError(error: Int) {
                trySend(SttEvent.Error(describeError(error)))
                close()
            }

            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                4000L,
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                3000L,
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS,
                8000L,
            )
        }
        sr.startListening(intent)
        awaitClose {
            sr.stopListening()
            sr.destroy()
            if (recognizer === sr) recognizer = null
        }
    }

    override fun stopListening() {
        recognizer?.stopListening()
    }

    private fun firstText(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    /** Recognizer error codes in words a person can act on; the code stays for honesty. */
    private fun describeError(error: Int): String {
        val what = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH -> "nothing was understood"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no speech was heard"
            SpeechRecognizer.ERROR_AUDIO -> "the microphone failed"
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "the recognition service could not be reached"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "the recognizer is busy"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                "microphone permission is missing"
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ->
                "this recognition language is not supported on the device"
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                "this recognition language is not downloaded on the device"
            // ERROR_SERVER_DISCONNECTED (11) — the code Hassan's
            // phone returned for ar-MA: the device service has
            // no Moroccan Darija and drops the session.
            11 -> "the device recognizer disconnected — it does not offer this language"
            else -> "recognition failed"
        }
        return "speech recognition error $error ($what)"
    }
}
