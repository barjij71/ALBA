package com.alba.voice.session

import com.alba.voice.speech.ReplyProvider
import com.alba.voice.speech.StreamingReplyProvider
import com.alba.voice.speech.SpeechToText
import com.alba.voice.speech.SttEvent
import com.alba.voice.speech.TextToSpeech
import com.alba.voice.speech.TtsEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionControllerTest {

    /** STT whose successive listen() calls play scripted sessions. */
    private class FakeStt(vararg sessions: List<SttEvent>) : SpeechToText {
        private val remaining = ArrayDeque(sessions.toList())
        var listenCalls = 0

        override fun listen(): Flow<SttEvent> {
            listenCalls++
            val events = if (remaining.isEmpty()) emptyList() else remaining.removeFirst()
            return flowOf(*events.toTypedArray())
        }

        override fun stopListening() = Unit
    }

    /** TTS that finishes at once, or hangs its first utterance until stopped. */
    private class FakeTts(private val hangFirstUntilStopped: Boolean = false) : TextToSpeech {
        val spoken = mutableListOf<String>()
        private var stopSignal: CompletableDeferred<Unit>? = null
        var stopCalls = 0

        override fun speak(text: String): Flow<TtsEvent> {
            spoken += text
            val hang = hangFirstUntilStopped && spoken.size == 1
            return flow {
                emit(TtsEvent.Started)
                if (hang) {
                    val signal = CompletableDeferred<Unit>()
                    stopSignal = signal
                    signal.await()
                } else {
                    emit(TtsEvent.Done)
                }
            }
        }

        override fun stopSpeaking() {
            stopCalls++
            stopSignal?.complete(Unit)
        }
    }

    private class RecordingReplies(private val failWith: String? = null) : ReplyProvider {
        val inputs = mutableListOf<String>()

        override suspend fun replyTo(userText: String): String {
            inputs += userText
            if (failWith != null) throw IllegalStateException(failWith)
            return "reply to: $userText"
        }
    }

    /**
     * Polls with delay so the test scheduler advances and the
     * controller's background jobs actually run. (Awaiting IDLE
     * alone is meaningless: IDLE is also the starting phase.)
     */
    private suspend fun awaitCondition(what: String, condition: () -> Boolean) {
        repeat(500) {
            if (condition()) return
            delay(10)
        }
        throw AssertionError("condition never held: $what")
    }

    @Test
    fun `push to talk runs listen think speak and lands back at idle`() = runTest {
        val stt = FakeStt(
            listOf(SttEvent.Level(0.4f), SttEvent.Partial("hel"), SttEvent.Final("hello alba")),
            emptyList(), // the barge-in watch session hears nothing
        )
        val tts = FakeTts()
        val replies = RecordingReplies()
        val controller = VoiceSessionController(stt, tts, replies, backgroundScope)

        controller.pushToTalk()
        awaitCondition("the turn completes") {
            tts.spoken.isNotEmpty() && controller.state.value.phase == VoicePhase.IDLE
        }

        assertEquals(listOf("hello alba"), replies.inputs)
        assertEquals(listOf("reply to: hello alba"), tts.spoken)
        assertEquals("reply to: hello alba", controller.state.value.lastReply)
        assertNull(controller.state.value.error)
    }

    @Test
    fun `stopping mid-reply leaves no phantom cancellation error`() = runTest {
        // His phone, 2026-12-09: leaving the voice screen while
        // she was answering put "StandaloneCoroutine was
        // cancelled" in the log as a voice ERROR — stop()
        // cancels the turn job, and the cancelled coroutine then
        // wrote its own cancellation into state as a failure.
        val stt = FakeStt(listOf(SttEvent.Final("أهلا")))
        val tts = FakeTts()
        val hanging = object : ReplyProvider {
            override suspend fun replyTo(userText: String): String {
                kotlinx.coroutines.delay(Long.MAX_VALUE)
                return ""
            }
        }
        val controller = VoiceSessionController(stt, tts, hanging, backgroundScope)

        controller.pushToTalk()
        awaitCondition("the turn is thinking") {
            controller.state.value.phase == VoicePhase.THINKING
        }
        controller.stop()
        advanceUntilIdle()

        assertNull(controller.state.value.error)
        assertEquals(VoicePhase.IDLE, controller.state.value.phase)
    }

    @Test
    fun `a recognition error is reported and nothing is answered or spoken`() = runTest {
        val stt = FakeStt(listOf(SttEvent.Error("no recognizer on this device")))
        val tts = FakeTts()
        val replies = RecordingReplies()
        val controller = VoiceSessionController(stt, tts, replies, backgroundScope)

        controller.pushToTalk()
        awaitCondition("the error lands in state") { controller.state.value.error != null }

        assertEquals("no recognizer on this device", controller.state.value.error)
        assertTrue(replies.inputs.isEmpty())
        assertTrue(tts.spoken.isEmpty())
    }

    @Test
    fun `an engine failure surfaces as the error and speech never starts`() = runTest {
        val stt = FakeStt(listOf(SttEvent.Final("question")))
        val tts = FakeTts()
        val controller = VoiceSessionController(
            stt, tts, RecordingReplies(failWith = "engine is down"), backgroundScope,
        )

        controller.pushToTalk()
        awaitCondition("the error lands in state") { controller.state.value.error != null }

        assertEquals("engine is down", controller.state.value.error)
        assertTrue(tts.spoken.isEmpty())
    }

    @Test
    fun `barge-in stops the speech and answers the interrupting utterance`() = runTest {
        val stt = FakeStt(
            listOf(SttEvent.Final("first question")),
            listOf(SttEvent.Partial("wait")), // heard by the watch session
            emptyList(), // watch session of the second answer
        )
        val tts = FakeTts(hangFirstUntilStopped = true)
        val replies = RecordingReplies()
        val controller = VoiceSessionController(stt, tts, replies, backgroundScope)

        controller.pushToTalk()
        awaitCondition("both utterances are answered and spoken") {
            tts.spoken.size == 2 && controller.state.value.phase == VoicePhase.IDLE
        }

        assertTrue(tts.stopCalls >= 1)
        assertEquals(listOf("first question", "wait"), replies.inputs)
        assertEquals(
            listOf("reply to: first question", "reply to: wait"),
            tts.spoken,
        )
    }

    @Test
    fun `her own voice echoing back is not a barge-in`() = runTest {
        // The cloud recognizer hears her reply through the
        // speaker and transcribes it back verbatim — that must
        // never interrupt her. Only a DIFFERENT utterance may.
        val stt = FakeStt(
            listOf(SttEvent.Final("first question")),
            listOf(SttEvent.Final("reply to: first question")),
        )
        val tts = FakeTts(hangFirstUntilStopped = true)
        val replies = RecordingReplies()
        val controller = VoiceSessionController(stt, tts, replies, backgroundScope)

        controller.pushToTalk()
        // Give the watch session every chance to misfire.
        repeat(50) { delay(10) }

        assertEquals(listOf("reply to: first question"), tts.spoken)
        assertEquals(0, tts.stopCalls)
        assertEquals(listOf("first question"), replies.inputs)
        controller.stop()
    }

    @Test
    fun `a garbled transcription of her own reply is still echo not a barge-in`() = runTest {
        // The real-phone failure (2026-12-08): the cloud
        // transcriber returns her spoken Darija with word
        // substitutions and different hamza forms — exact
        // matching misses it and she answers herself in a
        // loop. Word overlap must catch it.
        val darijaReply = "أنا لاباس الحمد لله، شكراً لسؤالك! شنو نقدر نعاونك بيه اليوم؟"
        val garbledEcho = "انا لاباس الحمد لله شكرا لسوالك شنو نقدر نعاونك"
        val stt = FakeStt(
            listOf(SttEvent.Final("مرحبا ألبا")),
            listOf(SttEvent.Final(garbledEcho)),
        )
        val tts = FakeTts(hangFirstUntilStopped = true)
        val replies = object : ReplyProvider {
            val inputs = mutableListOf<String>()
            override suspend fun replyTo(userText: String): String {
                inputs += userText
                return darijaReply
            }
        }
        val controller = VoiceSessionController(stt, tts, replies, backgroundScope)

        controller.pushToTalk()
        repeat(50) { delay(10) }

        assertEquals(0, tts.stopCalls)
        assertEquals(listOf("مرحبا ألبا"), replies.inputs)
        controller.stop()
    }

    /** A voice engine wedged hard: its flow never ends, and stop changes nothing. */
    private class WedgedTts : TextToSpeech {
        var stopCalls = 0

        override fun speak(text: String): Flow<TtsEvent> = flow {
            emit(TtsEvent.Started)
            delay(Long.MAX_VALUE)
        }

        override fun stopSpeaking() {
            stopCalls++
        }
    }

    @Test
    fun `a wedged voice engine cannot wedge the conversation`() = runTest {
        // Hassan's phone, 2026-12-09: the first answer was
        // written in chat but never spoken, and every later
        // attempt was dead — the controller sat in SPEAKING
        // forever. The watchdog must end the turn on its own.
        val stt = FakeStt(listOf(SttEvent.Final("hello alba")), emptyList())
        val tts = WedgedTts()
        val replies = RecordingReplies()
        val controller = VoiceSessionController(stt, tts, replies, backgroundScope)

        controller.pushToTalk()
        // The budget for this short reply is ~92 virtual seconds.
        repeat(20_000) {
            if (controller.state.value.phase == VoicePhase.IDLE &&
                controller.state.value.error != null
            ) {
                return@repeat
            }
            delay(10)
        }

        assertEquals(VoicePhase.IDLE, controller.state.value.phase)
        assertTrue(controller.state.value.error!!.contains("took too long"))
        assertTrue(tts.stopCalls >= 1)
    }

    @Test
    fun `push to talk while a turn is running is ignored`() = runTest {
        val stt = FakeStt(listOf(SttEvent.Final("one")), emptyList())
        val tts = FakeTts()
        val replies = RecordingReplies()
        val controller = VoiceSessionController(stt, tts, replies, backgroundScope)

        controller.pushToTalk()
        controller.pushToTalk()
        awaitCondition("the single turn completes") {
            replies.inputs.isNotEmpty() && controller.state.value.phase == VoicePhase.IDLE
        }

        assertEquals(listOf("one"), replies.inputs)
    }

    @Test
    fun `streaming reply is spoken sentence by sentence as it arrives`() = runTest {
        // Speed package: first sentence must reach TTS while
        // generation is still running, not after the whole
        // reply exists.
        val stt = FakeStt(
            listOf(SttEvent.Final("مرحبا ألبا")),
            emptyList(), emptyList(),
        )
        val tts = FakeTts()
        val releaseSecond = CompletableDeferred<Unit>()
        val streaming = object : StreamingReplyProvider {
            override suspend fun replyStreaming(
                userText: String,
                onPartial: suspend (String) -> Unit,
            ): String {
                onPartial("أهلا يا حسن، أنا أسمعك جيدا.")
                releaseSecond.await()
                val full = "أهلا يا حسن، أنا أسمعك جيدا. كيف أساعدك اليوم؟"
                onPartial(full)
                return full
            }
        }
        val controller = VoiceSessionController(
            stt, tts, RecordingReplies(), backgroundScope,
            streamingReplyProvider = streaming,
        )

        controller.pushToTalk()
        awaitCondition("first sentence spoken before generation ends") {
            tts.spoken.size == 1
        }
        assertEquals(listOf("أهلا يا حسن، أنا أسمعك جيدا."), tts.spoken)

        releaseSecond.complete(Unit)
        awaitCondition("turn completes at idle") {
            tts.spoken.size == 2 && controller.state.value.phase == VoicePhase.IDLE
        }
        assertEquals("كيف أساعدك اليوم؟", tts.spoken[1])
        assertNull(controller.state.value.error)
    }
}
