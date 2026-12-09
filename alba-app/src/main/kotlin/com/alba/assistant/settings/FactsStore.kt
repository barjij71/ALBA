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
        prefs.edit().putString(KEY_FACTS, cleaned.joinToString("\n")).apply()
    }

    /** Remembers [fact]; duplicates are kept once. */
    fun add(fact: String) {
        val cleaned = fact.trim().replace("\n", " ")
        if (cleaned.isEmpty()) return
        val current = all()
        if (cleaned in current) return
        prefs.edit().putString(KEY_FACTS, (current + cleaned).joinToString("\n")).apply()
    }

    /** Forgets one fact — his review-and-delete control. */
    fun remove(fact: String) {
        replaceAll(all().filterNot { it == fact })
    }

    /** Forgets everything, on his explicit tap only. */
    fun clear() {
        prefs.edit().remove(KEY_FACTS).apply()
    }

    private companion object {
        const val PREFS = "alba_facts"
        const val KEY_FACTS = "facts"
    }
}
