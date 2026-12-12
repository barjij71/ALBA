package com.alba.voice.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import java.io.File
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/**
 * Her installed voice (Hassan 2026-12-12): Piper Dii, a
 * female Arabic neural voice, downloaded once (~22 MB) into
 * the app and then fully offline — no key, no quota, no net.
 */
class LocalTextToSpeech(
    private val context: Context,
    private val rateProvider: () -> Float = { 1f },
    private val sidProvider: () -> Int = { 2 },
) : TextToSpeech {

    @Volatile private var track: AudioTrack? = null
    @Volatile private var stopped = false
    private var tts: OfflineTts? = null

    override fun speak(text: String): Flow<TtsEvent> = flow {
        stopped = false
        try {
            val engine = engine()
            // Jessica (sid 2), chosen by Hassan 2026-12-12:
            // one female voice for Arabic, English, French.
            val lang = when {
                text.any { it in '\u0600'..'\u06FF' } -> "ar"
                text.any { it in "éèêàâîôûç" } -> "fr"
                else -> "en"
            }
            val config = com.k2fsa.sherpa.onnx.GenerationConfig(
                speed = rateProvider() * 1.08f,
                numSteps = 8,
                extra = mapOf("lang" to lang),
            ).apply { sid = sidProvider().coerceIn(0, 4) }
            val audio = engine.generateWithConfig(text, config)
            check(audio.samples.isNotEmpty()) { "local voice silent" }
            if (stopped) return@flow
            emit(TtsEvent.Started)
            play(audio.samples, audio.sampleRate)
            emit(TtsEvent.Done)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching {
                File(context.filesDir, "local-voice-status.txt")
                    .writeText("error: " + (e.message ?: e.javaClass.simpleName))
            }
            emit(TtsEvent.Error(e.message ?: "local voice failed"))
        }
    }.flowOn(Dispatchers.IO)

    override fun stopSpeaking() {
        stopped = true
        runCatching { track?.pause(); track?.flush(); track?.release() }
        track = null
    }

    /** Downloads the model ahead of first use. */
    fun prepare() {
        val status = File(context.filesDir, "local-voice-status.txt")
        runCatching { engine() }
            .onSuccess { status.writeText("ready") }
            .onFailure { status.writeText("error: " + (it.message ?: it.javaClass.simpleName)) }
    }

    fun status(): String {
        val dir = File(context.filesDir, "local-voice/$MODEL_DIR")
        if (File(dir, MODEL_FILE).exists()) return "ready"
        val archive = File(context.filesDir, "local-voice/model.tar.bz2")
        if (archive.exists()) {
            return "downloading " + (archive.length() / 1048576) + " MB"
        }
        return File(context.filesDir, "local-voice-status.txt")
            .takeIf { it.exists() }?.readText() ?: "not started"
    }

    private fun engine(): OfflineTts {
        tts?.let { return it }
        val dir = ensureModel()
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                supertonic = OfflineTtsSupertonicModelConfig(
                    durationPredictor = File(dir, "duration_predictor.int8.onnx").absolutePath,
                    textEncoder = File(dir, "text_encoder.int8.onnx").absolutePath,
                    vectorEstimator = File(dir, "vector_estimator.int8.onnx").absolutePath,
                    vocoder = File(dir, "vocoder.int8.onnx").absolutePath,
                    ttsJson = File(dir, "tts.json").absolutePath,
                    unicodeIndexer = File(dir, "unicode_indexer.bin").absolutePath,
                    voiceStyle = File(dir, "voice.bin").absolutePath,
                ),
                numThreads = 2,
            ),
        )
        return OfflineTts(config = config).also { tts = it }
    }

    private fun ensureModel(): File {
        val root = File(context.filesDir, "local-voice")
        val dir = File(root, MODEL_DIR)
        if (File(dir, MODEL_FILE).exists()) return dir
        root.mkdirs()
        val archive = File(root, "model.tar.bz2")
        if (!archive.exists() || archive.length() < 120_000_000L) {
            URL(MODEL_URL).openStream().use { input ->
                archive.outputStream().use { input.copyTo(it) }
            }
        }
        File(context.filesDir, "local-voice-status.txt").writeText("extracting")
        TarArchiveInputStream(
            BZip2CompressorInputStream(archive.inputStream()),
        ).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                val out = File(root, entry.name)
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { tar.copyTo(it) }
                }
                entry = tar.nextEntry
            }
        }
        archive.delete()
        check(File(dir, MODEL_FILE).exists()) { "local voice model missing" }
        return dir
    }

    private fun play(samples: FloatArray, sampleRate: Int) {
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
        val audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .build(),
            )
            .setBufferSizeInBytes(minBuffer)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = audioTrack
        audioTrack.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
        audioTrack.play()
        val durationMs = samples.size * 1000L / sampleRate
        var waited = 0L
        while (!stopped && waited < durationMs + 200) {
            Thread.sleep(50)
            waited += 50
        }
        runCatching { audioTrack.release() }
        track = null
    }

    companion object {
        private const val MODEL_DIR = "sherpa-onnx-supertonic-3-tts-int8-2026-05-11"
        private const val MODEL_FILE = "vocoder.int8.onnx"
        private const val MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2"
    }
}
