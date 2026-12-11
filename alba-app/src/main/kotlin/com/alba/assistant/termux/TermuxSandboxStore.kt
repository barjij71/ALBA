package com.alba.assistant.termux

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * Keeps terminal output outside the conversation transcript.
 * The chat stores only a compact reference token; the full output
 * remains in the app-private sandbox directory.
 */
object TermuxSandboxStore {
    private const val MARKER_PREFIX = "[[ALBA_TERMUX_SANDBOX:"
    private const val MARKER_SUFFIX = "]]"
    private const val MAX_ARTIFACT_CHARS = 26_000
    private const val MAX_ARTIFACTS = 100

    @Synchronized
    fun save(context: Context, output: String): String {
        val id = UUID.randomUUID().toString()
        val directory = File(context.filesDir, "sandbox/termux")
        check(directory.mkdirs() || directory.isDirectory) {
            "Could not create the Termux sandbox directory"
        }
        File(directory, "$id.txt").writeText(output.take(MAX_ARTIFACT_CHARS), Charsets.UTF_8)
        directory.listFiles()
            ?.filter { it.isFile && it.extension == "txt" }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_ARTIFACTS)
            ?.forEach { it.delete() }
        return marker(id)
    }

    fun marker(id: String): String = "$MARKER_PREFIX$id$MARKER_SUFFIX"

    fun read(context: Context, id: String): String? {
        if (!id.matches(Regex("[0-9a-fA-F-]{36}"))) return null
        val file = File(File(context.filesDir, "sandbox/termux"), "$id.txt")
        return runCatching { file.takeIf { it.isFile }?.readText(Charsets.UTF_8) }.getOrNull()
    }

    fun markersIn(text: String): List<String> =
        Regex("""\[\[ALBA_TERMUX_SANDBOX:([0-9a-fA-F-]{36})\]\]""")
            .findAll(text)
            .map { it.groupValues[1] }
            .toList()

    fun visibleText(text: String): String =
        Regex("""\s*\[\[ALBA_TERMUX_SANDBOX:[0-9a-fA-F-]{36}\]\]\s*""")
            .replace(text, " ")
            .trim()
}
