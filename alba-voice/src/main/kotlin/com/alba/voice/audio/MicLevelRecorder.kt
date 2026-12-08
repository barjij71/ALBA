package com.alba.voice.audio

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.annotation.RequiresPermission
import kotlin.concurrent.thread

/**
 * Captures microphone input with [AudioRecord] and reports the real
 * measured level of each buffer through a callback.
 *
 * Phase 0 scope: level metering only — the raw audio is measured and
 * discarded, never stored or transcribed. Speech recognition arrives in
 * Phase 3 behind this same capture path.
 */
class MicLevelRecorder {

    @Volatile
    private var recording = false

    val isRecording: Boolean get() = recording

    /**
     * Starts capturing. [onLevel] is invoked on the capture thread with a
     * normalized level in [0f, 1f] for every buffer read.
     * Requires the RECORD_AUDIO permission to have been granted.
     */
    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start(onLevel: (Float) -> Unit) {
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
        recording = true
        record.startRecording()
        thread(name = "alba-mic-level") {
            val buffer = ShortArray(minBuffer)
            try {
                while (recording) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        onLevel(AmplitudeCalculator.rmsLevel(buffer, read))
                    }
                }
            } finally {
                runCatching { record.stop() }
                record.release()
            }
        }
    }

    /** Stops capturing; the capture thread releases the recorder. */
    fun stop() {
        recording = false
    }
}
