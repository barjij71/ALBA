package com.alba.assistant.ui.chat

/**
 * Lightweight markdown for her replies (Master Prompt P2):
 * bold, inline code, code blocks, headings and bullets —
 * the shapes engines actually emit. Pure tokenizer so the
 * parsing is unit-tested; rendering maps segments to spans.
 * Anything unrecognized stays literal text: never lose words.
 */
object MarkdownText {

    enum class Kind { PLAIN, BOLD, CODE, CODE_BLOCK, HEADING, BULLET }

    data class Segment(val kind: Kind, val text: String)

    fun parse(raw: String): List<Segment> {
        val segments = mutableListOf<Segment>()
        val lines = raw.split("\n")
        var inCodeBlock = false
        val codeBuffer = StringBuilder()
        fun flushCode() {
            if (codeBuffer.isNotEmpty()) {
                segments += Segment(Kind.CODE_BLOCK, codeBuffer.toString().trimEnd('\n'))
                codeBuffer.clear()
            }
        }
        for ((index, line) in lines.withIndex()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("```")) {
                if (inCodeBlock) {
                    flushCode()
                    inCodeBlock = false
                } else {
                    inCodeBlock = true
                }
                continue
            }
            if (inCodeBlock) {
                codeBuffer.append(line).append('\n')
                continue
            }
            if (index > 0 && segments.isNotEmpty()) {
                segments += Segment(Kind.PLAIN, "\n")
            }
            when {
                trimmed.startsWith("#") -> {
                    val text = trimmed.trimStart('#').trim()
                    segments += Segment(Kind.HEADING, text)
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    segments += Segment(Kind.BULLET, "• ")
                    segments += inline(trimmed.drop(2))
                }
                else -> segments += inline(line)
            }
        }
        if (inCodeBlock) flushCode()
        return segments
    }

    private fun inline(text: String): List<Segment> {
        val segments = mutableListOf<Segment>()
        var rest = text
        while (rest.isNotEmpty()) {
            val boldAt = rest.indexOf("**")
            val codeAt = rest.indexOf('`')
            val next = listOf(boldAt, codeAt).filter { it >= 0 }.minOrNull()
            if (next == null) {
                segments += Segment(Kind.PLAIN, rest)
                break
            }
            if (next > 0) segments += Segment(Kind.PLAIN, rest.take(next))
            rest = rest.drop(next)
            if (rest.startsWith("**")) {
                val end = rest.indexOf("**", startIndex = 2)
                if (end < 0) {
                    segments += Segment(Kind.PLAIN, rest)
                    break
                }
                segments += Segment(Kind.BOLD, rest.substring(2, end))
                rest = rest.drop(end + 2)
            } else {
                val end = rest.indexOf('`', startIndex = 1)
                if (end < 0) {
                    segments += Segment(Kind.PLAIN, rest)
                    break
                }
                segments += Segment(Kind.CODE, rest.substring(1, end))
                rest = rest.drop(end + 1)
            }
        }
        return segments
    }
}
