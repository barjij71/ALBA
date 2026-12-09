package com.alba.voice.speech

import android.content.Context
import android.speech.tts.TextToSpeech as AndroidTts
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * [TextToSpeech] over Android's TTS engine.
 *
 * Engine startup is asynchronous on Android; the first [speak]
 * waits for it through the init callback and reports an honest
 * [TtsEvent.Error] when the device has no working engine. The
 * utterance id scopes progress events to this one utterance, so
 * a barge-in stop is observable: [stopSpeaking] ends the flow
 * with Done suppressed — the controller treats flow completion
 * after a stop as the end of speech.
 */
class AndroidTextToSpeech(
    private val context: Context,
    private val language: Locale = Locale.getDefault(),
    private val rateProvider: () -> Float = { 1.0f },
) : TextToSpeech {

    @Volatile
    private var engine: AndroidTts? = null

    @Volatile
    private var ready = false

    @Volatile
    private var initFailed = false

    private val pendingInit = mutableListOf<() -> Unit>()

    override fun speak(text: String): Flow<TtsEvent> = callbackFlow {
        val utteranceId = "alba-${UUID.randomUUID()}"
        fun startSpeaking(tts: AndroidTts) {
            // His chosen speaking speed (Phase 4).
            runCatching { tts.setSpeechRate(rateProvider().coerceIn(0.5f, 2.0f)) }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    trySend(TtsEvent.Started)
                }

                override fun onDone(id: String?) {
                    if (id == utteranceId) {
                        trySend(TtsEvent.Done)
                        close()
                    }
                }

                @Deprecated("deprecated in API 21")
                override fun onError(utteranceId: String?) {
                    trySend(TtsEvent.Error("speech synthesis failed"))
                    close()
                }

                override fun onError(id: String?, errorCode: Int) {
                    trySend(TtsEvent.Error("speech synthesis error $errorCode"))
                    close()
                }

                override fun onStop(id: String?, interrupted: Boolean) {
                    if (id == utteranceId) close()
                }
            })
            val result = tts.speak(text, AndroidTts.QUEUE_FLUSH, null, utteranceId)
            if (result == AndroidTts.ERROR) {
                trySend(TtsEvent.Error("the speech engine refused the utterance"))
                close()
            }
        }

        val existing = engine
        when {
            initFailed -> {
                trySend(TtsEvent.Error("no speech engine is available on this device"))
                close()
            }
            existing != null && ready -> startSpeaking(existing)
            else -> {
                ensureEngine()
                synchronized(pendingInit) {
                    pendingInit += {
                        val tts = engine
                        if (initFailed || tts == null) {
                            trySend(TtsEvent.Error("no speech engine is available on this device"))
                            close()
                        } else {
                            startSpeaking(tts)
                        }
                    }
                }
            }
        }
        // If the collector goes away (a stop, a watchdog
        // timeout), the utterance must not keep playing on
        // its own behind the next turn.
        awaitClose { engine?.stop() }
    }

    override fun stopSpeaking() {
        engine?.stop()
    }

    private fun ensureEngine() {
        if (engine != null) return
        engine = AndroidTts(context.applicationContext) { status ->
            if (status == AndroidTts.SUCCESS) {
                engine?.let { tts ->
                    val result = tts.setLanguage(language)
                    if (result == AndroidTts.LANG_MISSING_DATA ||
                        result == AndroidTts.LANG_NOT_SUPPORTED
                    ) {
                        // Moroccan Arabic voice data is rare on
                        // stock engines; plain Arabic is the
                        // honest next step before the default.
                        if (language.language == "ar") {
                            tts.setLanguage(Locale("ar"))
                        }
                    }
                }
                ready = true
            } else {
                initFailed = true
            }
            val callbacks = synchronized(pendingInit) {
                pendingInit.toList().also { pendingInit.clear() }
            }
            callbacks.forEach { it() }
        }
    }
}
