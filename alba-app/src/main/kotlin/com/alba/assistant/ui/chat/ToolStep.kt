package com.alba.assistant.ui.chat

/**
 * Tool-step marker (Hassan 2026-12-11, AntiGem-style cards):
 * a tool outcome message carries [[ALBA_TOOL:id|ok]] or
 * [[ALBA_TOOL:id|failed]] so chat renders a step card —
 * tool name, status — above the outcome text. The marker
 * itself never shows.
 */
object ToolStep {

    private val regex = Regex("""\[\[ALBA_TOOL:([a-z0-9_.-]+)\|(ok|failed)\]\]""")

    data class Step(val toolId: String, val succeeded: Boolean)

    fun marker(toolId: String, succeeded: Boolean): String =
        "[[ALBA_TOOL:$toolId|${if (succeeded) "ok" else "failed"}]]"

    fun stepsIn(text: String): List<Step> =
        regex.findAll(text).map {
            Step(it.groupValues[1], it.groupValues[2] == "ok")
        }.toList()

    fun visibleText(text: String): String =
        regex.replace(text, "").trim()

    /** Human label: "termux.run" -> "Termux · run". */
    fun label(toolId: String): String =
        toolId.split('.').joinToString(" · ") { part ->
            part.replace('_', ' ').replaceFirstChar { it.uppercase() }
        }
}
