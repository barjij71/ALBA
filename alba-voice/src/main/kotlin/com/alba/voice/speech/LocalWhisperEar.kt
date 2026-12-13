package com.alba.voice.speech

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.File
import java.net.URL
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream

/**
 * Her local ear (Hassan 2026-12-13, speed & hearing
 * package): Whisper base (multilingual, int8) running
 * inside the app via sherpa-onnx — Arabic recognition with
 * no key, no quota and no network, replacing the device
 * recognizer that kept failing with error 7/11 on his
 * phone. Verified on the build machine before wiring:
 * Arabic sample transcribed correctly in ~0.3 s.
 *
 * The model (~208 MB archive, ~160 MB kept) downloads once
 * into the app, like her installed voice; only the int8
 * encoder/decoder and tokens are extracted.
 */
class LocalWhisperEar(
    private val context: Context,
    private val languageTag: () -> String = { "ar-SA" },
) {

    @Volatile private var recognizer: OfflineRecognizer? = null
    @Volatile private var recognizerLanguage: String? = null

    /** True when the model is on the phone and usable now. */
    fun isReady(): Boolean = status() == "ready"

    fun status(): String {
        val dir = File(context.filesDir, "local-ear/$MODEL_DIR")
        if (File(dir, DECODER).exists() && File(dir, ENCODER).exists()) {
            return "ready"
        }
        val archive = File(context.filesDir, "local-ear/model.tar.bz2")
        if (archive.exists()) {
            return "downloading " + (archive.length() / 1048576) + " MB"
        }
        return File(context.filesDir, "local-ear-status.txt")
            .takeIf { it.exists() }?.readText() ?: "not started"
    }

    /** Downloads/extracts the model ahead of first use. */
    fun prepare() = synchronized(PREPARE_LOCK) { prepareLocked() }

    private fun prepareLocked() {
        val statusFile = File(context.filesDir, "local-ear-status.txt")
        runCatching { engine() }
            .onSuccess { statusFile.writeText("ready") }
            .onFailure {
                statusFile.writeText(
                    "error: " + (it.message ?: it.javaClass.simpleName),
                )
            }
    }

    /**
     * Transcribes 16-bit PCM. Blocking — call on IO.
     * Throws on failure so the caller can fall back honestly.
     */
    fun transcribe(pcm: ByteArray, sampleRate: Int): String {
        val samples = FloatArray(pcm.size / 2)
        for (i in samples.indices) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            samples[i] = ((hi shl 8) or lo) / 32768f
        }
        val rec = engine()
        val stream = rec.createStream()
        stream.acceptWaveform(samples, sampleRate)
        rec.decode(stream)
        return rec.getResult(stream).text.trim()
    }

    @Synchronized
    private fun engine(): OfflineRecognizer {
        val language = languageTag().substringBefore('-').lowercase()
            .takeIf { it in setOf("ar", "en", "fr") } ?: "ar"
        recognizer?.let {
            if (recognizerLanguage == language) return it
        }
        val dir = ensureModel()
        val config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = File(dir, ENCODER).absolutePath,
                    decoder = File(dir, DECODER).absolutePath,
                    language = language,
                    task = "transcribe",
                ),
                tokens = File(dir, TOKENS).absolutePath,
                numThreads = 4,
            ),
        )
        return OfflineRecognizer(config = config).also {
            recognizer = it
            recognizerLanguage = language
        }
    }

    private fun ensureModel(): File {
        val root = File(context.filesDir, "local-ear")
        val dir = File(root, MODEL_DIR)
        if (File(dir, DECODER).exists() && File(dir, ENCODER).exists()) {
            return dir
        }
        root.mkdirs()
        val archive = File(root, "model.tar.bz2")
        if (!archive.exists() || archive.length() < 200_000_000L) {
            downloadResumable(MODEL_URL, archive)
        }
        File(context.filesDir, "local-ear-status.txt").writeText("extracting")
        val wanted = setOf(ENCODER, DECODER, TOKENS)
        TarArchiveInputStream(
            BZip2CompressorInputStream(archive.inputStream()),
        ).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                val name = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && name in wanted) {
                    dir.mkdirs()
                    File(dir, name).outputStream().use { tar.copyTo(it) }
                }
                entry = tar.nextEntry
            }
        }
        archive.delete()
        check(File(dir, DECODER).exists()) { "local ear model missing" }
        return dir
    }

    /**
     * Resumable download: Hassan's phone sat at 197 MB for
     * an hour (2026-12-13) because a dropped connection
     * restarted from zero and concurrent prepare() calls
     * wrote the same file. Range-resume + single-flight
     * (PREPARE_LOCK) fix both.
     */
    private fun downloadResumable(url: String, file: File) {
        var attempts = 0
        while (file.length() < 200_000_000L && attempts < 5) {
            attempts++
            try {
                val existing = if (file.exists()) file.length() else 0L
                val connection = URL(url).openConnection()
                    as java.net.HttpURLConnection
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                if (existing > 0) {
                    connection.setRequestProperty("Range", "bytes=$existing-")
                }
                val append = existing > 0 && connection.responseCode == 206
                connection.inputStream.use { input ->
                    java.io.FileOutputStream(file, append).use { output ->
                        input.copyTo(output)
                    }
                }
            } catch (e: Exception) {
                if (attempts >= 5) throw e
                Thread.sleep(2_000L * attempts)
            }
        }
    }

    companion object {
        private val PREPARE_LOCK = Any()
        private const val MODEL_DIR = "sherpa-onnx-whisper-base"
        private const val ENCODER = "base-encoder.int8.onnx"
        private const val DECODER = "base-decoder.int8.onnx"
        private const val TOKENS = "base-tokens.txt"
        private const val MODEL_URL =
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/" +
                "asr-models/sherpa-onnx-whisper-base.tar.bz2"
    }
}
