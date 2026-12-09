package com.alba.voice.speech

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The cloud voice seam: events, playback delegation, stop. */
class CloudTextToSpeechTest {

    private class FakePlayer : PcmPlayer {
        var playedBytes = 0
        var playedRate = 0
        var stopCalls = 0

        override suspend fun play(pcm: ByteArray, sampleRate: Int) {
            playedBytes = pcm.size
            playedRate = sampleRate
        }

        override fun stop() {
            stopCalls++
        }
    }

    @Test
    fun `a cancellation propagates — it is not a voice failure`() = runBlocking {
        // His log, 2026-12-09: "ERROR Voice: StandaloneCoroutine
        // was cancelled" — a session ending on purpose was
        // being reported as her voice breaking.
        val tts = CloudTextToSpeech(
            synthesizer = {
                throw kotlinx.coroutines.CancellationException(
                    "StandaloneCoroutine was cancelled",
                )
            },
            player = FakePlayer(),
        )
        try {
            tts.speak("أهلا").toList()
            fail("the cancellation must propagate, not become an Error event")
        } catch (e: kotlinx.coroutines.CancellationException) {
            // expected: the session ended on purpose
        }
        Unit
    }

    @Test
    fun `speak synthesizes, plays, and reports started then done`() = runBlocking {
        val player = FakePlayer()
        val tts = CloudTextToSpeech(
            synthesizer = { byteArrayOf(9, 9, 9, 9) },
            player = player,
        )
        val events = tts.speak("أهلا").toList()
        assertEquals(listOf(TtsEvent.Started, TtsEvent.Done), events)
        assertEquals(4, player.playedBytes)
        assertEquals(24_000, player.playedRate)
    }

    @Test
    fun `synthesis failure becomes an honest error event`() = runBlocking {
        val tts = CloudTextToSpeech(
            synthesizer = { throw IllegalStateException("provider down") },
            player = FakePlayer(),
        )
        val events = tts.speak("hi").toList()
        assertEquals(TtsEvent.Started, events.first())
        assertTrue((events.last() as TtsEvent.Error).reason.contains("provider down"))
    }

    @Test
    fun `empty audio is an error, never a silent success`() = runBlocking {
        val tts = CloudTextToSpeech(
            synthesizer = { ByteArray(0) },
            player = FakePlayer(),
        )
        val events = tts.speak("hi").toList()
        assertTrue(events.last() is TtsEvent.Error)
    }

    @Test
    fun `stop delegates to the player`() {
        val player = FakePlayer()
        CloudTextToSpeech({ byteArrayOf(1) }, player).stopSpeaking()
        assertEquals(1, player.stopCalls)
    }

    @Test
    fun `a long reply is spoken sentence by sentence, in order`() = runBlocking {
        val spoken = mutableListOf<String>()
        val tts = CloudTextToSpeech(
            synthesizer = { text -> spoken.add(text); byteArrayOf(1) },
            player = FakePlayer(),
        )
        val events = tts.speak("أهلا حسن. كيف داير اليوم؟ أنا مزيانة!").toList()
        assertEquals(listOf(TtsEvent.Started, TtsEvent.Done), events)
        assertEquals(3, spoken.size)
        assertTrue(spoken[0].contains("أهلا حسن"))
        assertTrue(spoken[1].contains("كيف داير"))
        assertTrue(spoken[2].contains("مزيانة"))
    }

    @Test
    fun `sentence splitting keeps short fragments with their sentence`() {
        val chunks = CloudTextToSpeech.splitIntoSentences("واخا. غادي نبدا دابا ونتكلمو على المشروع كامل.")
        assertEquals(1, chunks.size)
        assertTrue(CloudTextToSpeech.splitIntoSentences("   ").isEmpty())
    }
}
