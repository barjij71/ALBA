package com.alba.voice.speech

import com.alba.voice.audio.PcmCapture
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cloud recognition: the mic capture feeds PCM chunks, the
 * transcriber turns the finished utterance into text. The
 * fake capture emits scripted buffers on demand, so PTT
 * release, silence detection and the no-speech case are all
 * exercised without a microphone.
 */
class CloudSpeechToTextTest {

    /** A capture the test feeds by hand. */
    private class FakeCapture : PcmCapture {
        private var level: ((Float) -> Unit)? = null
        private var chunk: ((ShortArray, Int) -> Unit)? = null
        var stopped = false

        override fun start(
            onLevel: (Float) -> Unit,
            onChunk: ((ShortArray, Int) -> Unit)?,
        ) {
            level = onLevel
            chunk = onChunk
        }

        override fun stop() {
            stopped = true
        }

        /** One 100 ms buffer at [amplitude] (1600 samples at 16 kHz). */
        fun emit(amplitude: Float) {
            level?.invoke(amplitude)
            val samples = ShortArray(1600) { (amplitude * 1000).toInt().toShort() }
            chunk?.invoke(samples, samples.size)
        }
    }

    @Test
    fun `ptt release transcribes what was captured`() = runTest {
        val capture = FakeCapture()
        var transcribedBytes = -1
        val stt = CloudSpeechToText(
            captureFactory = { capture },
            transcriber = { pcm, rate ->
                transcribedBytes = pcm.size
                assertEquals(16_000, rate)
                "شنو خبارك"
            },
        )

        val events = mutableListOf<SttEvent>()
        val job = launch { stt.listen().toList(events) }
        delay(50)
        capture.emit(0.5f)
        capture.emit(0.6f)
        stt.stopListening()
        job.join()

        // Two 100 ms buffers of PCM16 = 6400 bytes.
        assertEquals(6400, transcribedBytes)
        assertTrue(events.any { it is SttEvent.Level })
        assertEquals(SttEvent.Final("شنو خبارك"), events.last())
        assertTrue(capture.stopped)
    }

    @Test
    fun `silence after speech ends a live utterance by itself`() = runTest {
        val capture = FakeCapture()
        val stt = CloudSpeechToText(
            captureFactory = { capture },
            transcriber = { _, _ -> "live words" },
        )

        val events = mutableListOf<SttEvent>()
        val job = launch { stt.listen().toList(events) }
        delay(50)
        capture.emit(0.5f)
        // 1.2 s of silence = 12 quiet buffers; the watcher polls
        // every 120 ms of virtual time, so let it run.
        repeat(12) { capture.emit(0.01f) }
        delay(2_000)
        job.join()

        assertEquals(SttEvent.Final("live words"), events.last())
    }

    @Test
    fun `no speech at all is an honest error not an empty final`() = runTest {
        val capture = FakeCapture()
        var transcriberCalled = false
        val stt = CloudSpeechToText(
            captureFactory = { capture },
            transcriber = { _, _ -> transcriberCalled = true; "unused" },
        )

        val events = mutableListOf<SttEvent>()
        val job = launch { stt.listen().toList(events) }
        delay(50)
        capture.emit(0.01f)
        stt.stopListening()
        job.join()

        assertTrue(events.last() is SttEvent.Error)
        assertEquals(false, transcriberCalled)
    }

    @Test
    fun `a transcriber failure surfaces its own message`() = runTest {
        val capture = FakeCapture()
        val stt = CloudSpeechToText(
            captureFactory = { capture },
            transcriber = { _, _ -> throw IllegalStateException("provider is down") },
        )

        val events = mutableListOf<SttEvent>()
        val job = launch { stt.listen().toList(events) }
        delay(50)
        capture.emit(0.5f)
        stt.stopListening()
        job.join()

        val error = events.last() as SttEvent.Error
        assertEquals("provider is down", error.reason)
    }
}
