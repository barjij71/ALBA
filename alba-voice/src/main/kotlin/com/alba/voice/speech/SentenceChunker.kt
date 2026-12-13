package com.alba.voice.speech

/**
 * Turns a cumulative streamed reply into speakable sentences
 * as soon as each one is complete, so her voice starts on
 * the first sentence while the engine is still writing the
 * rest (Hassan's speed package, 2026-12-13).
 *
 * Feed the reply-so-far on every stream update; each call
 * returns only the sentences completed since the last call.
 * [flush] returns whatever remains when the stream ends.
 * A boundary inside a number (3.5) never splits, and a
 * fragment shorter than [MIN_SENTENCE] waits for more text
 * unless it ends the reply — speaking two-word shards sounds
 * broken and wastes a synthesis round-trip each.
 */
class SentenceChunker {

    private var consumed = 0
    private var latest = ""

    fun feed(cumulative: String): List<String> {
        latest = cumulative
        val out = mutableListOf<String>()
        var start = consumed
        var i = consumed
        while (i < cumulative.length) {
            val c = cumulative[i]
            if (c in BOUNDARIES && isRealBoundary(cumulative, i)) {
                val sentence = cumulative.substring(start, i + 1).trim()
                if (sentence.length >= MIN_SENTENCE) {
                    out += sentence
                    start = i + 1
                    consumed = start
                }
            }
            i++
        }
        return out
    }

    /** The unsent remainder at end of stream, if any. */
    fun flush(): String? {
        val rest = latest.substring(consumed.coerceAtMost(latest.length)).trim()
        consumed = latest.length
        return rest.takeIf { it.isNotBlank() }
    }

    private fun isRealBoundary(text: String, index: Int): Boolean {
        val c = text[index]
        if (c == '\n') return true
        // A decimal point between digits is a number, not an end.
        if (c == '.' &&
            index > 0 && text[index - 1].isDigit() &&
            index + 1 < text.length && text[index + 1].isDigit()
        ) {
            return false
        }
        // The boundary must be followed by space/end, so
        // abbreviations and URLs do not shatter the sentence.
        val next = text.getOrNull(index + 1)
        return next == null || next.isWhitespace() || next in "\"')»"
    }

    private companion object {
        const val MIN_SENTENCE = 12
        val BOUNDARIES = setOf('.', '!', '?', '؟', '؛', ';', '\n')
    }
}
