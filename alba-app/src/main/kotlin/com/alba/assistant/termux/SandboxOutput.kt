package com.alba.assistant.termux

/**
 * Structured view of one sandbox artifact (Hassan 2026-12-11:
 * rich tool output like a real agent console — status, exit
 * code, stdout/stderr separated, expandable in chat).
 */
data class SandboxOutput(
    val stdout: String,
    val stderr: String,
    val exitCode: Int?,
    val raw: String,
) {
    val succeeded: Boolean get() = exitCode == 0

    /** One-line preview for the collapsed card. */
    val preview: String
        get() = (stdout.ifBlank { stderr })
            .lineSequence().firstOrNull { it.isNotBlank() }
            ?.take(80).orEmpty()

    companion object {
        fun parse(raw: String): SandboxOutput {
            val exit = Regex("Exit code:\\s*(-?\\d+)")
                .find(raw)?.groupValues?.get(1)?.toIntOrNull()
            val body = raw.substringBeforeLast("\n\nExit code:")
                .substringBeforeLast("Exit code:")
            val stdout = section(body, "STDOUT:")
            val stderr = section(body, "STDERR:")
            return SandboxOutput(
                stdout = stdout,
                stderr = stderr,
                exitCode = exit,
                raw = raw,
            )
        }

        private fun section(body: String, header: String): String {
            val start = body.indexOf(header)
            if (start < 0) return ""
            val rest = body.drop(start + header.length)
            val end = listOf("\n\nSTDOUT:", "\n\nSTDERR:")
                .map { rest.indexOf(it) }
                .filter { it >= 0 }
                .minOrNull() ?: rest.length
            return rest.take(end).trim()
        }
    }
}
