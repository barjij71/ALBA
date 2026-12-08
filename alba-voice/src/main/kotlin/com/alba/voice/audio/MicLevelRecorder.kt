package com.alba.voice.audio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlin.concurrent.thread

/**
 * Captures microphone input with [AudioRecord] and reports the real
 * measured level of each buffer through a callback. With no chunk
 * sink the audio is measured and discarded; with one, copies flow
 * to the cloud recognizer, which transcribes and forgets them —
 * nothing is ever written to storage here.
 */
class MicLevelRecorder : PcmCapture {

    @Volatile
    private var recording = false

    val isRecording: Boolean get() = recording

    /**
     * Starts capturing. [onLevel] is invoked on the capture thread with a
     * normalized level in [0f, 1f] for every buffer read. When
     * [onChunk] is given it receives a COPY of each buffer's
     * samples (the capture buffer itself is reused) — this is
     * the cloud-recognition path: the audio is transcribed,
     * never stored.
     * Requires the RECORD_AUDIO permission to have been granted.
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    override fun start(
        onLevel: (Float) -> Unit,
        onChunk: ((ShortArray, Int) -> Unit)?,
    ) {
        if (recording) return
        val sampleRate = 16_000
        val minBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return
        val record = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBuffer,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return
        }
        // Best-effort acoustic echo cancellation + noise
        // suppression on the capture session: when ALBA speaks
        // through the speaker while the watch microphone is
        // open, her own voice must not come back as a fake
        // interruption (the self-answering loop Hassan hit on
        // his phone, 2026-12-08). Availability is the device's
        // call — absent effects change nothing.
        val echoCanceler = if (
            android.media.audiofx.AcousticEchoCanceler.isAvailable()
        ) {
            android.media.audiofx.AcousticEchoCanceler.create(record.audioSessionId)
                ?.apply { enabled = true }
        } else {
            null
        }
        val noiseSuppressor = if (
            android.media.audiofx.NoiseSuppressor.isAvailable()
        ) {
            android.media.audiofx.NoiseSuppressor.create(record.audioSessionId)
                ?.apply { enabled = true }
        } else {
            null
        }
        recording = true
        record.startRecording()
        thread(name = "alba-mic-level") {
            val buffer = ShortArray(minBuffer)
            try {
                while (recording) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        onLevel(AmplitudeCalculator.rmsLevel(buffer, read))
                        if (onChunk != null) {
                            onChunk(buffer.copyOf(read), read)
                        }
                    }
                }
            } finally {
                runCatching { record.stop() }
                echoCanceler?.release()
                noiseSuppressor?.release()
                record.release()
            }
        }
    }

    /** Stops capturing; the capture thread releases the recorder. */
    override fun stop() {
        recording = false
    }
}
