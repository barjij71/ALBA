package com.alba.gateway

/** A tool invocation recognized in plain user words. */
data class ToolCall(
    val toolId: String,
    val arguments: Map<String, String>,
)

/**
 * Deterministic recognition of tool intents in what the user
 * actually says — Darija first, then Arabic, English, French.
 * No model involved: a command either matches a known shape
 * exactly or falls through to conversation. This is what makes
 * «احسبي 6×7» EXECUTE instead of being chatted about.
 */
object ToolCommandParser {

    private val batteryWords = listOf(
        "بطارية", "البطارية", "battery", "batterie", "شحن الهاتف",
    )

    private val timeWords = listOf(
        "كم الساعة", "الساعة كم", "قداش الوقت", "الوقت دابا",
        "what time", "quelle heure",
    )

    private val calcPrefixes = listOf(
        "احسبي", "احسب", "حساب", "calculate", "calc", "calcule", "compute",
    )

    private val openPrefixes = listOf(
        "افتحي", "افتح", "open", "ouvre",
    )

    private val knownSites = mapOf(
        "فيسبوك" to "facebook.com", "facebook" to "facebook.com",
        "يوتيوب" to "youtube.com", "youtube" to "youtube.com",
        "غوغل" to "google.com", "جوجل" to "google.com", "google" to "google.com",
        "انستغرام" to "instagram.com", "instagram" to "instagram.com",
        "تيك توك" to "tiktok.com", "tiktok" to "tiktok.com",
        "تويتر" to "twitter.com", "twitter" to "twitter.com",
        "واتساب" to "web.whatsapp.com", "whatsapp" to "web.whatsapp.com",
        "جيميل" to "mail.google.com", "gmail" to "mail.google.com",
        "غيتهاب" to "github.com", "github" to "github.com",
        "ويكيبيديا" to "wikipedia.org", "wikipedia" to "wikipedia.org",
    )

    fun parse(rawText: String): ToolCall? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()

        if (batteryWords.any { lower.contains(it) }) {
            return ToolCall(TOOL_BATTERY, emptyMap())
        }
        if (timeWords.any { lower.contains(it) }) {
            return ToolCall(TOOL_TIME, emptyMap())
        }

        for (prefix in openPrefixes) {
            if (lower.startsWith(prefix)) {
                val target = text.substring(prefix.length).trim().trimEnd('.', '!', '؟', '?')
                val domain = knownSites[target.lowercase()] ?: domainOf(target)
                if (domain != null) {
                    val url = "https://$domain"
                    return ToolCall(TOOL_OPEN_URL, mapOf("url" to url, "detail" to "Open $url"))
                }
            }
        }

        for (prefix in calcPrefixes) {
            if (lower.startsWith(prefix)) {
                val rest = text.substring(prefix.length).trim().trimStart(':', '：')
                return normalizeExpression(rest)?.let {
                    ToolCall(TOOL_CALCULATOR, mapOf("expression" to it))
                }
            }
        }
        return normalizeExpression(text)?.let {
            ToolCall(TOOL_CALCULATOR, mapOf("expression" to it))
        }
    }

    /**
     * A string is an expression when — after translating Arabic
     * digits and ×/÷ signs — it holds only arithmetic characters
     * with at least one digit and one operator. Anything else is
     * conversation, not a command.
     */
    private fun normalizeExpression(raw: String): String? {
        val translated = buildString {
            for (ch in raw) {
                append(
                    when (ch) {
                        '×', '✕', 'x', 'X' -> '*'
                        '÷' -> '/'
                        '،' -> '.'
                        in '٠'..'٩' -> ('0' + (ch - '٠'))
                        in '۰'..'۹' -> ('0' + (ch - '۰'))
                        else -> ch
                    },
                )
            }
        }.replace(" ", "")
        if (translated.isEmpty()) return null
        // An ISO date is a date, not a subtraction.
        if (translated.matches(Regex("""\d{4}-\d{1,2}-\d{1,2}"""))) return null
        if (!translated.all { it.isDigit() || it in "+-*/%()." }) return null
        if (translated.none { it.isDigit() }) return null
        if (translated.none { it in "+-*/%" }) return null
        return translated
    }

    /**
     * A target the user named after «افتحي»: a full domain as
     * typed, or one Latin word that names a site ("spotify" →
     * spotify.com). An unknown Arabic word is NOT a site —
     * «افتح الباب» is conversation, not a command.
     */
    private fun domainOf(target: String): String? {
        val candidate = target.lowercase()
        if (candidate.isEmpty() || candidate.contains(' ')) return null
        if (candidate.contains('.')) {
            return candidate.takeIf { it.all { c -> c.isLetterOrDigit() || c in ".-" } }
        }
        return if (candidate.all { it in 'a'..'z' || it.isDigit() || it == '-' }) {
            "$candidate.com"
        } else {
            null
        }
    }

    const val TOOL_CALCULATOR = "calc.evaluate"
    const val TOOL_TIME = "device.time"
    const val TOOL_BATTERY = "device.battery"
    const val TOOL_OPEN_URL = "device.open_url"
}
