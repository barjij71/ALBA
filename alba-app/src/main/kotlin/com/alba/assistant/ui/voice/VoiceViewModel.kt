package com.alba.assistant.ui.voice

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alba.assistant.AppGraph
import com.alba.memory.ChatMessage
import com.alba.memory.MessageAuthor
import com.alba.voice.session.VoicePhase
import com.alba.voice.session.VoiceSessionController
import com.alba.voice.session.VoiceUiState
import com.alba.voice.speech.AndroidSpeechToText
import com.alba.voice.speech.AndroidTextToSpeech
import com.alba.voice.speech.ReplyProvider
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Owns the voice session for the voice screen: the device's
 * real recognizer and speech engine, driven by
 * [VoiceSessionController], with replies served by the app's
 * engine graph. Every heard utterance and every spoken reply
 * also lands in the shared conversation store, so the chat
 * screen shows the same conversation.
 */
class VoiceViewModel(
    context: Context,
    private val graph: AppGraph,
) : ViewModel() {

    // Recognition follows his VOICE, not his menus: Darija by
    // default, changeable in Settings (VoiceStore).
    // His voice rules recognition (Hassan 2026-12-12): he
    // speaks Darija whatever the menus say — English menus
    // heard "مرحبا ألبا" as "what happened album". Reply
    // language follows the script he actually spoke.
    private val appLanguage =
        com.alba.assistant.settings.LanguageStore.current(context)
    private val recognitionTag =
        com.alba.assistant.settings.VoiceStore(context).recognitionTag()

    // Her ears: with a Gemini key, recognition is Gemini
    // transcription — it understands Moroccan Darija, which
    // the device recognizer provably does not (error 11 on
    // Hassan's phone). Without the key, the device recognizer
    // remains as the honest fallback.
    // Her local Whisper ear first when its model is on the
    // phone: Arabic hearing offline, no key, no quota
    // (2026-12-13). Until it downloads, Gemini transcription
    // (key permitting) and then the device recognizer stand
    // behind it, exactly as before.
    private val localEar = com.alba.voice.speech.LocalWhisperEar(
        context.applicationContext,
        languageTag = { recognitionTag },
    )

    private val speechToText: com.alba.voice.speech.SpeechToText =
        if (localEar.isReady()) {
            com.alba.voice.speech.CloudSpeechToText(
                captureFactory = { com.alba.voice.audio.MicLevelRecorder() },
                transcriber = { pcm, rate ->
                    kotlinx.coroutines.withContext(
                        kotlinx.coroutines.Dispatchers.IO,
                    ) { localEar.transcribe(pcm, rate) }
                },
            )
        } else if (graph.vault.has(com.alba.assistant.data.KeystoreVault.KEY_GEMINI)) {
            com.alba.voice.speech.CloudSpeechToText(
                captureFactory = { com.alba.voice.audio.MicLevelRecorder() },
                transcriber = { pcm, rate -> graph.geminiTranscriber.transcribe(pcm, rate) },
            )
        } else {
            AndroidSpeechToText(
                context.applicationContext,
                languageTag = recognitionTag,
            )
        }

    // Her real voice when a Gemini key exists — the provider's
    // synthesized speech, not the phone's built-in engine. But
    // a cloud failure must never leave her mute (2026-12-09:
    // the reply sat in chat, spoken by no one): the device
    // engine stands behind the cloud voice and speaks the same
    // reply whenever the cloud fails before any audio played.
    // Every spoken sentence passes SpeechText.clean first:
    // markdown, markers, URLs and symbols are never read
    // aloud, whether the reply arrives whole or sentence by
    // sentence from the stream.
    private val textToSpeech: com.alba.voice.speech.TextToSpeech =
        object : com.alba.voice.speech.TextToSpeech {
            private val chain = graph.voiceChain(recognitionTag)
            override fun speak(text: String) =
                chain.speak(com.alba.ai.SpeechText.clean(text))
            override fun stopSpeaking() = chain.stopSpeaking()
        }

    private val replyProvider = ReplyProvider { userText ->
        val sessionId = graph.sessionManager.requireCurrentSession().id
        appendToConversation(sessionId, MessageAuthor.USER, userText)
        val reply = try {
            // The reply language is pinned to the recognition
            // language: a Darija call is answered in Arabic
            // alone, never in a mix.
            graph.answerLastUserMessage(
                sessionId,
                // Her answer follows the voice language he
                // chose (Hassan 2026-12-12).
                replyLanguageTag = recognitionTag,
            )
        } catch (e: com.alba.ai.EngineException) {
            if (e.message == AppGraph.TOOL_APPROVAL_REQUIRED) {
                // Said aloud, in his language: the gate is real
                // and she names it instead of bypassing it.
                context.getString(com.alba.assistant.R.string.chat_tool_needs_approval)
            } else if (e.message == com.alba.ai.RateLimits.RATE_LIMITED) {
                // Said aloud, in his language: the engine is at
                // its momentary limit — a short human sentence,
                // never the provider's raw log.
                context.getString(com.alba.assistant.R.string.chat_rate_limited)
            } else {
                throw e
            }
        }
        appendToConversation(sessionId, MessageAuthor.ALBA, reply)
        // Written reply stays whole in chat; spoken form drops
        // markdown, symbols and URLs (Hassan 2026-12-11).
        com.alba.ai.SpeechText.clean(reply)
    }

    // Speed package (2026-12-13): her reply streams and the
    // first complete sentence is spoken while the engine is
    // still writing — no more silent thinking until the
    // whole answer exists. Time to first words is logged so
    // Doctor/log evidence shows the real latency per turn.
    private val streamingReplyProvider =
        object : com.alba.voice.speech.StreamingReplyProvider {
            override suspend fun replyStreaming(
                userText: String,
                onPartial: suspend (String) -> Unit,
            ): String {
                val sessionId = graph.sessionManager.requireCurrentSession().id
                appendToConversation(sessionId, MessageAuthor.USER, userText)
                val startedAt = System.currentTimeMillis()
                var firstWordsLogged = false
                var latest = ""
                suspend fun emit(partial: String) {
                    val clean = com.alba.ai.ReplySanitizer.clean(partial)
                    latest = clean
                    if (!firstWordsLogged && clean.isNotBlank()) {
                        firstWordsLogged = true
                        com.alba.assistant.diag.AlbaLog.info(
                            "Voice",
                            "first words after " +
                                (System.currentTimeMillis() - startedAt) + " ms",
                        )
                    }
                    onPartial(clean)
                }
                val reply = try {
                    val streamed = graph.streamAnswerLastUserMessage(
                        sessionId,
                        onText = { emit(it) },
                        replyLanguageTag = recognitionTag,
                    )
                    if (streamed) {
                        latest
                    } else {
                        // Engine cannot stream: whole reply,
                        // delivered as one partial — she still
                        // answers, just without the head start.
                        val whole = graph.answerLastUserMessage(
                            sessionId,
                            replyLanguageTag = recognitionTag,
                        )
                        emit(whole)
                        com.alba.ai.ReplySanitizer.clean(whole)
                    }
                } catch (e: com.alba.ai.EngineException) {
                    val spoken = when (e.message) {
                        AppGraph.TOOL_APPROVAL_REQUIRED -> context.getString(
                            com.alba.assistant.R.string.chat_tool_needs_approval,
                        )
                        com.alba.ai.RateLimits.RATE_LIMITED -> context.getString(
                            com.alba.assistant.R.string.chat_rate_limited,
                        )
                        else -> throw e
                    }
                    emit(spoken)
                    spoken
                }
                appendToConversation(sessionId, MessageAuthor.ALBA, reply)
                return reply
            }
        }

    private val controller = VoiceSessionController(
        speechToText = speechToText,
        textToSpeech = textToSpeech,
        replyProvider = replyProvider,
        scope = viewModelScope,
        streamingReplyProvider = streamingReplyProvider,
    )

    val state: StateFlow<VoiceUiState> = controller.state

    // ---- Wake by name (Phase 4): while the voice screen is
    // ---- open and the toggle is on, a light device recognizer
    // ---- (English — her name is Latin) listens for "Alba" and
    // ---- opens the live conversation. It never runs during a
    // ---- session, and a missing recognizer stops it honestly.

    private val appContext = context.applicationContext
    private val voiceStore = com.alba.assistant.settings.VoiceStore(context)

    private val _wakeEnabled = kotlinx.coroutines.flow.MutableStateFlow(voiceStore.wakeWordEnabled())
    val wakeEnabled: StateFlow<Boolean> = _wakeEnabled

    private var wakeJob: kotlinx.coroutines.Job? = null

    init {
        if (_wakeEnabled.value) startWakeLoop()
        // Every voice failure lands in her black box, once per
        // distinct error, so the log he sends shows exactly
        // what her ears and voice reported on his phone.
        viewModelScope.launch {
            var lastError: String? = null
            controller.state.collect { voiceState ->
                val current = voiceState.error
                if (current != null && current != lastError) {
                    com.alba.assistant.diag.AlbaLog.error("Voice", current)
                }
                lastError = current
            }
        }
    }

    fun setWakeEnabled(enabled: Boolean) {
        voiceStore.setWakeWordEnabled(enabled)
        _wakeEnabled.value = enabled
        if (enabled) {
            startWakeLoop()
        } else {
            wakeJob?.cancel()
            wakeJob = null
        }
    }

    private fun startWakeLoop() {
        if (wakeJob?.isActive == true) return
        wakeJob = viewModelScope.launch {
            var hardFailures = 0
            while (_wakeEnabled.value) {
                if (controller.state.value.phase != VoicePhase.IDLE) {
                    kotlinx.coroutines.delay(600)
                    continue
                }
                val heard = try {
                    var finalText: String? = null
                    AndroidSpeechToText(appContext, languageTag = "en-US").listen()
                        .collect { event ->
                            if (event is com.alba.voice.speech.SttEvent.Final) {
                                finalText = event.text
                            }
                            if (event is com.alba.voice.speech.SttEvent.Error) {
                                finalText = null
                                throw WakeListenFailed(event.reason)
                            }
                        }
                    finalText
                } catch (e: WakeListenFailed) {
                    if (e.reason.contains("no speech recognizer")) {
                        hardFailures += 3
                    }
                    null
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (hardFailures >= 3) {
                    // No recognizer on this device — stop rather
                    // than spin forever behind his back.
                    _wakeEnabled.value = false
                    voiceStore.setWakeWordEnabled(false)
                    com.alba.assistant.diag.AlbaLog.warn(
                        "Voice",
                        "wake-by-name stopped: no usable speech recognizer",
                    )
                    break
                }
                if (heard != null && com.alba.voice.speech.WakeWord.matches(heard)) {
                    startLive()
                }
                kotlinx.coroutines.delay(350)
            }
        }
    }

    private class WakeListenFailed(val reason: String) : Exception(reason)

    fun pushToTalk() = controller.pushToTalk()

    /** Release of the PTT button: finalize what was heard so far. */
    fun finishListening() = speechToText.stopListening()

    fun startLive() = controller.startLive()

    fun stopAll() = controller.stop()

    private fun appendToConversation(sessionId: String, author: MessageAuthor, text: String) {
        graph.conversationStore.append(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                author = author,
                text = text,
                timestampEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    override fun onCleared() {
        controller.stop()
        super.onCleared()
    }
}
