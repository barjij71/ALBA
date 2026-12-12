package com.alba.voice.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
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
) : TextToSpeech {

    @Volatile private var track: AudioTrack? = null
    @Volatile private var stopped = false
    private var tts: OfflineTts? = null

    override fun speak(text: String): Flow<TtsEvent> = flow {
        stopped = false
        try {
            val engine = engine()
            // The installed voice speaks phonemes, not letters.
            val ipa = ArabicPhonemizer.phonemize(text)
            val config = com.k2fsa.sherpa.onnx.GenerationConfig(
                speed = rateProvider() * 0.9f,
                phonemeCodepoints = arrayOf(
                    ipa.codePoints().toArray(),
                ),
            )
            val audio = engine.generateWithConfig("", config)
            check(audio.samples.isNotEmpty()) { "local voice silent" }
            if (stopped) return@flow
            emit(TtsEvent.Started)
            play(audio.samples, audio.sampleRate)
            emit(TtsEvent.Done)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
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
        runCatching { engine() }
    }

    private fun engine(): OfflineTts {
        tts?.let { return it }
        val dir = ensureModel()
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = OfflineTtsVitsModelConfig(
                    model = File(dir, MODEL_FILE).absolutePath,
                    tokens = File(dir, "tokens.txt").absolutePath,
                    dataDir = File(dir, "espeak-ng-data").absolutePath,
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
        URL(MODEL_URL).openStream().use { input ->
            archive.outputStream().use { input.copyTo(it) }
        }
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
            .setBufferSizeInBytes(maxOf(minBuffer, samples.size * 4))
            .setTransferMode(AudioTrack.MODE_STATIC)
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
        private const val MODEL_DIR = "vits-piper-ar_JO-SA_dii-high-int8"
        private const val MODEL_FILE = "ar_JO-SA_dii-high.onnx"
        private const val MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "tts-models/vits-piper-ar_JO-SA_dii-high-int8.tar.bz2"
    }
}
