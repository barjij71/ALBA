package com.alba.memory

import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Persistent [ConversationStore]: every session is an append-only
 * log file under [directory], one line per message
 * (timestamp, author, id, escaped text).
 *
 * Appends write through to disk before the in-memory flow moves,
 * so a conversation survives process death exactly as far as it
 * was actually written. Loading is lazy per session; a corrupt
 * line is skipped, never fatal. Session ids are sanitized into
 * file names, so an id can never escape the directory.
 */
class FileConversationStore(
    private val directory: File,
) : ConversationStore {

    private val flows = ConcurrentHashMap<String, MutableStateFlow<List<ChatMessage>>>()

    private fun flowFor(sessionId: String): MutableStateFlow<List<ChatMessage>> =
        flows.computeIfAbsent(sessionId) { MutableStateFlow(load(sessionId)) }

    override fun append(message: ChatMessage) {
        val flow = flowFor(message.sessionId)
        synchronized(flow) {
            writeLine(message)
            flow.value = flow.value + message
        }
    }

    override fun messages(sessionId: String): List<ChatMessage> = flowFor(sessionId).value

    override fun observe(sessionId: String): StateFlow<List<ChatMessage>> = flowFor(sessionId)

    override fun clear(sessionId: String) {
        val flow = flowFor(sessionId)
        synchronized(flow) {
            fileFor(sessionId).delete()
            flow.value = emptyList()
        }
    }

    override fun removeMessage(sessionId: String, messageId: String) {
        val flow = flowFor(sessionId)
        synchronized(flow) {
            val remaining = flow.value.filterNot { it.id == messageId }
            if (remaining.size == flow.value.size) return
            // The log is append-only; a removal rewrites it from
            // the surviving in-memory truth.
            val file = fileFor(sessionId)
            if (remaining.isEmpty()) {
                file.delete()
            } else {
                directory.mkdirs()
                file.writeText(
                    remaining.joinToString("\n", postfix = "\n") { lineOf(it) },
                    Charsets.UTF_8,
                )
            }
            flow.value = remaining
        }
    }

    override fun updateMessageText(sessionId: String, messageId: String, newText: String) {
        val flow = flowFor(sessionId)
        synchronized(flow) {
            if (flow.value.none { it.id == messageId }) return
            val updated = flow.value.map {
                if (it.id == messageId) it.copy(text = newText) else it
            }
            // Same discipline as removal: the append-only log
            // is rewritten from the surviving in-memory truth.
            directory.mkdirs()
            fileFor(sessionId).writeText(
                updated.joinToString("\n", postfix = "\n") { lineOf(it) },
                Charsets.UTF_8,
            )
            flow.value = updated
        }
    }

    /** Ids of all sessions with a stored log, for a history list. */
    fun listSessions(): List<String> {
        val files = directory.listFiles { f -> f.name.endsWith(EXTENSION) } ?: return emptyList()
        return files.map { it.name.removeSuffix(EXTENSION) }.sorted()
    }

    private fun fileFor(sessionId: String): File {
        val safe = sessionId.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_' }
            .joinToString("")
        return File(directory, safe + EXTENSION)
    }

    private fun writeLine(message: ChatMessage) {
        directory.mkdirs()
        fileFor(message.sessionId).appendText(lineOf(message) + "\n", Charsets.UTF_8)
    }

    private fun lineOf(message: ChatMessage): String = buildString {
        append(message.timestampEpochMs)
        append('\t')
        append(message.author.name)
        append('\t')
        append(message.id)
        append('\t')
        append(escape(message.text))
    }

    private fun load(sessionId: String): List<ChatMessage> {
        val file = fileFor(sessionId)
        if (!file.exists()) return emptyList()
        return file.readLines(Charsets.UTF_8).mapNotNull { parse(sessionId, it) }
    }

    private fun parse(sessionId: String, line: String): ChatMessage? {
        val parts = line.split('\t')
        if (parts.size != 4) return null
        val timestamp = parts[0].toLongOrNull() ?: return null
        val author = try {
            MessageAuthor.valueOf(parts[1])
        } catch (e: IllegalArgumentException) {
            return null
        }
        return ChatMessage(
            id = parts[2],
            sessionId = sessionId,
            author = author,
            text = unescape(parts[3]),
            timestampEpochMs = timestamp,
        )
    }

    private fun escape(text: String): String = buildString {
        for (c in text) {
            when (c) {
                '\\' -> append("\\\\")
                '\t' -> append("\\t")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(c)
            }
        }
    }

    private fun unescape(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    '\\' -> out.append('\\')
                    else -> {
                        out.append(c)
                        out.append(text[i + 1])
                    }
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    companion object {
        private const val EXTENSION = ".chatlog"
    }
}
