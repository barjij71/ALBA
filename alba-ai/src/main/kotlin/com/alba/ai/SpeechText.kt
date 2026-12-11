package com.alba.ai

/**
 * What Alba says aloud is not what she writes (Hassan
 * 2026-12-11): markdown, markers, URLs, code and symbols
 * must never be read out. This turns a written reply into
 * speakable text, keeping the words and sentence rhythm.
 */
object SpeechText {

    fun clean(text: String): String {
        var out = text
        // Internal markers never speak.
        out = out.replace(Regex("""\[\[ALBA_[A-Z_]+:[^\]]*\]\]"""), " ")
        // Code blocks: say nothing of the code itself.
        out = out.replace(Regex("```[\\s\\S]*?```"), " ")
        out = out.replace(Regex("`([^`]*)`"), "$1")
        // Markdown emphasis/headings/bullets.
        out = out.replace(Regex("""\*\*([^*]+)\*\*"""), "$1")
        out = out.replace(Regex("""\*([^*]+)\*"""), "$1")
        out = out.replace(Regex("""(?m)^\s{0,3}#{1,6}\s+"""), "")
        out = out.replace(Regex("""(?m)^\s*[-•·]\s+"""), "")
        out = out.replace(Regex("""\[([^\]]+)\]\([^)]+\)"""), "$1")
        // URLs are not read letter by letter.
        out = out.replace(Regex("""https?://\S+"""), " ")
        out = out.replace(Regex("""www\.\S+"""), " ")
        // Symbols/emoji/pictographs out; keep letters, digits,
        // basic sentence punctuation.
        out = out.filter { ch ->
            ch.isLetterOrDigit() || ch.isWhitespace() ||
                ch in ".,;:!?؟،؛…'\"()-"
        }
        out = out.replace(Regex("""\s-\s"""), " ")
        return out.replace(Regex("""\s+"""), " ").trim()
    }
}
