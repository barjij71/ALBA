package com.alba.voice.speech

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackTextToSpeechTest {

    /** A voice that plays a scripted event list. */
    private class ScriptedTts(private val events: List<TtsEvent>) : TextToSpeech {
        val spoken = mutableListOf<String>()

        override fun speak(text: String): Flow<TtsEvent> {
            spoken += text
            return flow { events.forEach { emit(it) } }
        }

        override fun stopSpeaking() = Unit
    }

    @Test
    fun `a cloud failure before any audio falls back to the device voice`() = runTest {
        val primary = ScriptedTts(
            listOf(TtsEvent.Started, TtsEvent.Error("quota reached", afterAudio = false)),
        )
        val fallback = ScriptedTts(listOf(TtsEvent.Started, TtsEvent.Done))
        val tts = FallbackTextToSpeech(primary, fallback)

        val events = tts.speak("مرحبا، كيف نعاونك؟").toList()

        assertEquals(listOf("مرحبا، كيف نعاونك؟"), fallback.spoken)
        assertTrue(events.none { it is TtsEvent.Error })
        assertEquals(TtsEvent.Done, events.last())
    }

    @Test
    fun `a failure after audio already played is not re-spoken by the fallback`() = runTest {
        val primary = ScriptedTts(
            listOf(TtsEvent.Started, TtsEvent.Error("network cut", afterAudio = true)),
        )
        val fallback = ScriptedTts(listOf(TtsEvent.Started, TtsEvent.Done))
        val tts = FallbackTextToSpeech(primary, fallback)

        val events = tts.speak("a long reply").toList()

        assertTrue(fallback.spoken.isEmpty())
        assertEquals(
            TtsEvent.Error("network cut", afterAudio = true),
            events.last(),
        )
    }

    @Test
    fun `a healthy primary never touches the fallback`() = runTest {
        val primary = ScriptedTts(listOf(TtsEvent.Started, TtsEvent.Done))
        val fallback = ScriptedTts(listOf(TtsEvent.Started, TtsEvent.Done))
        val tts = FallbackTextToSpeech(primary, fallback)

        val events = tts.speak("hello").toList()

        assertTrue(fallback.spoken.isEmpty())
        assertEquals(TtsEvent.Done, events.last())
    }
}
