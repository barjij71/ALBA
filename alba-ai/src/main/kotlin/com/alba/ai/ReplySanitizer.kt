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
        "<\\|open\\|>[\\s\\S]*?(<\\|sep\\|>|$)",
    )
    private val strayMarker = Regex("<\\|[^|]*\\|>")

    // Model-invented markers come in variants: [[ALBA_TOOL:id|...]]
    // and [[ALBA_TOOL:id|...] with a single closing bracket
    // (seen on Hassan's phone 2026-12-13) — strip both.
    private val toolMarker = Regex("""\[\[ALBA_TOOL:[^\]]*\]+""")

    fun clean(text: String): String {
        if (!text.contains("<|") && !text.contains("[[ALBA_TOOL:")) return text
        return text
            .replace(toolMarker, "")
            .replace(markupBlock, "")
            .replace(strayMarker, "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
            .ifBlank { text.trim() }
    }
}
