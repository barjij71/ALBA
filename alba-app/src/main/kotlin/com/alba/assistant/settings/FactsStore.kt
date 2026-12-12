package com.alba.assistant.settings

import android.content.Context

/**
 * The facts ALBA remembers about Hassan across conversations
 * — the long-term personal memory she herself asked for
 * (2026-12-08, in her own words to him: "نحتفظ ببعض المعلومات
 * المهمة عليك باش ما تبقاش تعاودها ليا كل مرة").
 *
 * Facts enter only when he asks her to remember something
 * («تذكري أن…») and are injected into her context so she
 * uses them naturally. Stored as one fact per line in
 * SharedPreferences; his data, on his phone, nowhere else.
 */
class FactsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** All remembered facts, oldest first. */
    fun all(): List<String> =
        prefs.getString(KEY_FACTS, null)
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()

    /** Replaces all facts at once (a backup restore). */
    fun replaceAll(facts: List<String>) {
        val cleaned = facts.map { it.trim().replace("\n", " ") }.filter { it.isNotEmpty() }
            .distinctBy { normalize(it) }
        prefs.edit().putString(KEY_FACTS, cleaned.joinToString("\n")).apply()
    }

    /** Remembers [fact]; duplicates are kept once. */
    fun add(fact: String) {
        val cleaned = fact.trim().replace("\n", " ")
        if (cleaned.isEmpty()) return
        val current = all()
        if (current.any { normalize(it) == normalize(cleaned) }) return
        prefs.edit().putString(KEY_FACTS, (current + cleaned).joinToString("\n")).apply()
    }

    /** Forgets one fact — his review-and-delete control. */
    fun remove(fact: String) {
        replaceAll(all().filterNot { it == fact })
    }

    /**
     * Keyword search over remembered facts (Master Prompt
     * P3): every query word must appear, case-insensitive,
     * Arabic diacritics ignored. Empty query returns all.
     */
    fun search(query: String): List<String> {
        val words = normalize(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return all()
        return all().filter { fact ->
            val normalized = normalize(fact)
            words.all { it in normalized }
        }
    }

    /** Forgets everything, on his explicit tap only. */
    fun clear() {
        prefs.edit().remove(KEY_FACTS).apply()
    }

    companion object {
        private const val PREFS = "alba_facts"
        private const val KEY_FACTS = "facts"

        /** Lowercase + strip Arabic diacritics/tatweel for search. */
        fun normalize(text: String): String =
            text.lowercase().filterNot { it in 'ً'..'ٟ' || it == 'ٰ' || it == 'ـ' }
    }
}
