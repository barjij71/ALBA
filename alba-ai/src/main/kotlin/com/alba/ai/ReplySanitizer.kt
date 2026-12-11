package com.alba.ai

/**
 * Strips raw model tool-call markup that some engines leak
 * into their text (seen on Hassan's phone 2026-12-11:
 * `<|open|>argument key="command" ...` printed in chat).
 * Her words must never wear machine syntax. Only known
 * markup shapes are removed; ordinary text is untouched.
 */
object ReplySanitizer {

    private val markupBlock = Regex(
        "<\\|[^|]*\\|>[\\s\\S]*?(<\\|[^|]*\\|>|$)",
    )
    private val strayMarker = Regex("<\\|[^|]*\\|>")

    fun clean(text: String): String {
        if (!text.contains("<|")) return text
        return text
            .replace(markupBlock, "")
            .replace(strayMarker, "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
            .ifBlank { text.trim() }
    }
}
