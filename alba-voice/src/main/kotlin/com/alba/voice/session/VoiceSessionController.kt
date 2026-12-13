package com.alba.voice.session

import com.alba.voice.speech.ReplyProvider
import com.alba.voice.speech.SpeechToText
import com.alba.voice.speech.SttEvent
import com.alba.voice.speech.SentenceChunker
import com.alba.voice.speech.StreamingReplyProvider
import com.alba.voice.speech.TextToSpeech
import com.alba.voice.speech.TtsEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where a voice conversation currently stands. */
enum class VoicePhase {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
}

/** Everything the voice screen renders, from one state holder. */
data class VoiceUiState(
    val phase: VoicePhase = VoicePhase.IDLE,
    val amplitude: Float = 0f,
    val caption: String = "",
    val lastReply: String = "",
    val error: String? = null,
)

/**
 * Drives one voice conversation: push-to-talk turns and live
 * turns with barge-in.
 *
 * A turn is: listen (STT) → think (the reply provider, i.e. the
 * AI engine) → speak (TTS). Barge-in is structural, not a
 * promise: while SPEAKING, a dedicated listen session watches
 * for the user's voice, and the first partial hypothesis stops
 * the speech immediately and becomes the next turn's input.
 * Errors land in [VoiceUiState.error] as they happened — the
 * controller never invents a reply or a success.
 */
class VoiceSessionController(
    private val speechToText: SpeechToText,
    private val textToSpeech: TextToSpeech,
    private val replyProvider: ReplyProvider,
    private val scope: CoroutineScope,
    private val streamingReplyProvider: StreamingReplyProvider? = null,
) {
    private val _state = MutableStateFlow(VoiceUiState())
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var turnJob: Job? = null
    private var liveMode = false

    /** One push-to-talk turn: listen once, answer once, speak once. */
    fun pushToTalk() {
        if (_state.value.phase != VoicePhase.IDLE) return
        liveMode = false
        turnJob = scope.launch { runTurn() }
    }

    /** Starts live conversation: turns repeat until [stop]. */
    fun startLive() {
        if (_state.value.phase != VoicePhase.IDLE) return
        liveMode = true
        turnJob = scope.launch {
            while (liveMode) {
                val heard = runTurn()
                if (!heard) break
            }
            liveMode = false
        }
    }

    /** Stops everything: listening, speaking, and any live loop. */
    fun stop() {
        liveMode = false
        turnJob?.cancel()
        turnJob = null
        speechToText.stopListening()
        textToSpeech.stopSpeaking()
        _state.value = VoiceUiState()
    }

    /**
     * Runs one full turn. Returns true when an utterance was
     * heard and answered (live mode may continue), false when
     * the turn ended without one (error, silence, barge-in stop).
     */
    private suspend fun runTurn(): Boolean {
        setPhase(VoicePhase.LISTENING, caption = "")
        val heard = listenOnce() ?: run {
            setPhase(VoicePhase.IDLE)
            return false
        }
        return answerAndSpeak(heard)
    }

    /** Listens for one utterance; returns its final text or null. */
    private suspend fun listenOnce(): String? {
        var result: String? = null
        speechToText.listen().collect { event ->
            when (event) {
                is SttEvent.Level ->
                    _state.value = _state.value.copy(amplitude = event.amplitude)
                is SttEvent.Partial ->
                    _state.value = _state.value.copy(caption = event.text)
                is SttEvent.Final -> result = event.text
                is SttEvent.Error -> {
                    _state.value = _state.value.copy(error = event.reason)
                    result = null
                }
            }
        }
        return result?.takeIf { it.isNotBlank() }
    }

    private suspend fun answerAndSpeak(firstText: String): Boolean {
        var userText = firstText
        while (true) {
            if (streamingReplyProvider != null) {
                val outcome = answerStreamingAndSpeak(userText)
                if (outcome == null) return false
                if (outcome.isEmpty()) {
                    setPhase(VoicePhase.IDLE)
                    return true
                }
                userText = outcome
                continue
            }
            setPhase(VoicePhase.THINKING, caption = userText)
            val reply = try {
                replyProvider.replyTo(userText)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // stop() cancels the turn job; the cancelled
                // coroutine must not then write its cancellation
                // into state as an "error" AFTER stop() already
                // reset it — that is exactly how
                // "StandaloneCoroutine was cancelled" landed in
                // Hassan's log as a phantom voice failure.
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    phase = VoicePhase.IDLE,
                    error = e.message ?: "the engine could not answer",
                )
                return false
            }
            _state.value = _state.value.copy(lastReply = reply, caption = reply)
            val bargedIn = speakWithBargeIn(reply)
            if (bargedIn == null) {
                setPhase(VoicePhase.IDLE)
                return true
            }
            // Barge-in: the interrupting utterance becomes the
            // next input immediately, in the same turn chain.
            userText = bargedIn
        }
    }

    /**
     * Streaming turn (speed package 2026-12-13): generation
     * and speech overlap — the first complete sentence is
     * spoken while the engine writes the rest, instead of
     * her thinking in silence until the whole reply exists.
     * Returns "" when the turn finished normally, the
     * interrupting utterance on barge-in, or null on failure
     * (error already in state).
     */
    private suspend fun answerStreamingAndSpeak(userText: String): String? {
        setPhase(VoicePhase.THINKING, caption = userText)
        val provider = streamingReplyProvider ?: return null
        val sentences = kotlinx.coroutines.channels.Channel<String>(
            kotlinx.coroutines.channels.Channel.UNLIMITED,
        )
        val chunker = SentenceChunker()
        var failure: Exception? = null
        val generation = scope.launch {
            try {
                val full = provider.replyStreaming(userText) { partial ->
                    _state.value = _state.value.copy(
                        lastReply = partial,
                        caption = partial,
                    )
                    chunker.feed(partial).forEach { sentences.trySend(it) }
                }
                chunker.feed(full).forEach { sentences.trySend(it) }
                chunker.flush()?.let { sentences.trySend(it) }
                _state.value = _state.value.copy(lastReply = full, caption = full)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // Barge-in or stop(): not a failure to report.
            } catch (e: Exception) {
                failure = e
            } finally {
                sentences.close()
            }
        }
        var spokeAny = false
        for (sentence in sentences) {
            spokeAny = true
            val bargedIn = speakWithBargeIn(sentence)
            if (bargedIn != null) {
                generation.cancel()
                return bargedIn
            }
        }
        generation.join()
        val error = failure
        if (error != null) {
            _state.value = _state.value.copy(
                phase = VoicePhase.IDLE,
                error = error.message ?: "the engine could not answer",
            )
            return if (spokeAny) "" else null
        }
        return ""
    }

    /**
     * Speaks [reply] while watching for the user's voice. A
     * partial or final hypothesis during speech is a barge-in:
     * speech stops at once and the interrupting text is returned
     * so the caller can answer it next. Null when speech simply
     * finished (or errored, with the error already in state).
     */
    private suspend fun speakWithBargeIn(reply: String): String? {
        setPhase(VoicePhase.SPEAKING, caption = reply)
        var bargedInText: String? = null
        val watchJob = scope.launch {
            speechToText.listen().collect { event ->
                val text = when (event) {
                    is SttEvent.Partial -> event.text
                    is SttEvent.Final -> event.text
                    else -> null
                }
                // The cloud recognizer has no echo cancellation:
                // a "final" that merely repeats the reply being
                // spoken is her own voice coming back through
                // the speaker, not an interruption.
                val isEcho = event is SttEvent.Final &&
                    !text.isNullOrBlank() && isEchoOf(text, reply)
                if (!text.isNullOrBlank() && !isEcho && bargedInText == null) {
                    bargedInText = text
                    textToSpeech.stopSpeaking()
                }
            }
        }
        // A speech watchdog: synthesis or playback that hangs
        // (a wedged audio track, an engine that never calls
        // back) must not wedge the conversation in SPEAKING
        // forever — after the budget the speech is stopped and
        // the turn ends, so the next attempt can always listen
        // again. The budget is generous: real-time playback of
        // the whole reply plus synthesis slack.
        val budgetMs = (90_000L + reply.length * 120L).coerceAtMost(300_000L)
        val finished = kotlinx.coroutines.withTimeoutOrNull(budgetMs) {
            textToSpeech.speak(reply).collect { event ->
                if (event is TtsEvent.Error) {
                    _state.value = _state.value.copy(error = event.reason)
                }
            }
            true
        }
        if (finished == null) {
            textToSpeech.stopSpeaking()
            _state.value = _state.value.copy(
                error = "the voice took too long and was stopped",
            )
        }
        watchJob.cancel()
        speechToText.stopListening()
        return bargedInText
    }

    /**
     * True when [heard] is just [spoken] coming back through
     * the speaker. Exact containment is not enough on a real
     * phone (proven 2026-12-08): the transcriber garbles a
     * word here and there, so her own sentence returns with
     * substitutions and slips past an exact match — then she
     * answers herself, in a loop. The second layer is word
     * overlap: when at least 60% of the heard words appear in
     * the spoken reply (and at least 3 words were heard), it
     * is her voice, however imperfectly transcribed. A real
     * interruption brings its own words and passes.
     */
    private fun isEchoOf(heard: String, spoken: String): Boolean {
        fun normalize(s: String): String = s.lowercase()
            // Arabic orthography folds: the transcriber writes
            // the same word with different hamza/ة/ى forms than
            // the reply carried — they are the same words.
            .replace(Regex("[\u064B-\u0652]"), "")
            .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
            .replace('ة', 'ه').replace('ى', 'ي')
            .replace(Regex("[\\p{Punct}،؛؟]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val h = normalize(heard)
        val s = normalize(spoken)
        if (h.length < 4 || s.length < 4) return false
        if (h == s || s.contains(h) || h.contains(s)) return true
        val heardWords = h.split(" ").filter { it.isNotBlank() }
        if (heardWords.size < 3) return false
        val spokenWords = s.split(" ").filter { it.isNotBlank() }.toSet()
        val shared = heardWords.count { it in spokenWords }
        return shared.toFloat() / heardWords.size >= 0.6f
    }

    private fun setPhase(phase: VoicePhase, caption: String? = null) {
        _state.value = _state.value.copy(
            phase = phase,
            caption = caption ?: _state.value.caption,
            // A fresh listen clears the last error; every other
            // transition preserves it — an error that just landed
            // must survive the fall back to IDLE.
            error = if (phase == VoicePhase.LISTENING) null else _state.value.error,
            amplitude = if (phase == VoicePhase.IDLE) 0f else _state.value.amplitude,
        )
    }
}
