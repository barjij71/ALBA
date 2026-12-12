package com.alba.assistant

/**
 * Conversation-level intents that are neither gateway tools
 * nor plain chat: web search and link summarization. Both are
 * recognized deterministically in his words, Darija first —
 * the same discipline as the tool parser.
 */
object ChatIntents {

    private val searchPhrases = listOf(
        "ابحث لي", "ابحثي", "ابحث عن", "ابحث", "دور على", "دوري على",
        "search for", "search the web", "look up",
        "cherche", "recherche",
        "أخبار", "اخبار", "news", "actualités", "latest",
    )

    private val summarizePhrases = listOf(
        "لخص", "لخّص", "لخصي", "تلخيص",
        "summarize", "summarise", "summary of",
        "résume", "resume",
        "شنو هاد الرابط", "اشرح هاد الرابط", "شنو في هاد الرابط",
    )

    private val urlPattern = Regex("""https?://[^\s]+""")

    /** True when the message asks her to search the web. */
    fun isSearchRequest(text: String): Boolean {
        val lower = text.lowercase()
        return searchPhrases.any { lower.contains(it) }
    }

    /**
     * The URL to summarize when the message asks for a summary
     * of a link; null otherwise. A bare link with no summary
     * words is conversation, not a command.
     */
    fun summarizeTarget(text: String): String? {
        val lower = text.lowercase()
        if (summarizePhrases.none { lower.contains(it) }) return null
        return urlPattern.find(text)?.value?.trimEnd('.', ',', '،', '؛', ')', '(', '؟', '?')
    }
}
