package com.alba.assistant.diag

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Her black box: a small, persistent, on-device log of what
 * the app did and what went wrong — engine failures, voice
 * failures, tool outcomes, crashes — kept ONLY on his phone,
 * in a capped ring (the newest [MAX_ENTRIES] entries), and
 * leaving the phone only when HE copies or shares it from the
 * diagnostics screen (Hassan's order, 2026-12-09: "a log
 * section that gathers information and errors, I send them to
 * you so we finish developing the app").
 *
 * Discipline: no API keys, no tokens, no message bodies beyond
 * short operational facts. Errors carry the provider's own
 * words, which never include his key.
 */
object AlbaLog {

    const val MAX_ENTRIES = 400

    private const val FILE_NAME = "alba-log.txt"

    private val lock = Any()
    private val entries = ArrayDeque<String>()

    @Volatile
    private var file: File? = null

    /** Points the log at the app's files dir and loads what a previous run left. */
    fun init(context: Context) {
        synchronized(lock) {
            if (file != null) return
            val target = File(context.filesDir, FILE_NAME)
            file = target
            if (target.exists()) {
                runCatching {
                    target.readLines(Charsets.UTF_8)
                        .filter { it.isNotBlank() }
                        .takeLast(MAX_ENTRIES)
                        .forEach { entries.addLast(it) }
                }
            }
        }
    }

    fun info(tag: String, message: String) = add("INFO", tag, message)

    fun warn(tag: String, message: String) = add("WARN", tag, message)

    fun error(tag: String, message: String, throwable: Throwable? = null) {
        val detail = if (throwable == null) {
            message
        } else {
            "$message — ${throwable.javaClass.simpleName}: ${throwable.message ?: "?"}"
        }
        add("ERROR", tag, detail)
    }

    /** One entry per line: [time] LEVEL tag: message (newlines flattened). */
    fun add(level: String, tag: String, message: String) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val line = "[$stamp] $level $tag: ${message.replace('\n', ' ')}"
        synchronized(lock) {
            entries.addLast(line)
            while (entries.size > MAX_ENTRIES) entries.removeFirst()
            persistLocked()
        }
    }

    fun entries(): List<String> = synchronized(lock) { entries.toList() }

    /** Everything as one text block — what the copy/share buttons hand over. */
    fun snapshot(): String = synchronized(lock) { entries.joinToString("\n") }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            persistLocked()
        }
    }

    /**
     * Catches a dying process: the crash is written to the log
     * synchronously BEFORE the previous handler takes the app
     * down, so the next launch's diagnostics screen shows what
     * killed her. Pure formatting lives in [formatCrash] so it
     * is unit-testable without a dying thread.
     */
    fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { add("CRASH", thread.name, formatCrash(throwable)) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Exception class + message + the top frames, one line. */
    fun formatCrash(throwable: Throwable): String {
        val frames = throwable.stackTrace
            .take(4)
            .joinToString(" ← ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
        return "${throwable.javaClass.name}: ${throwable.message ?: "?"} @ $frames"
    }

    private fun persistLocked() {
        val target = file ?: return
        runCatching {
            target.writeText(entries.joinToString("\n"), Charsets.UTF_8)
        }
    }
}
