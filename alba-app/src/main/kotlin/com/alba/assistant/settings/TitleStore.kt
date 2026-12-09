package com.alba.assistant.settings

import android.content.Context

/**
 * The names Hassan gives his conversations (Phase 5). A
 * conversation without a name shows its first words, as
 * before; a name he sets wins everywhere the history lists it.
 */
class TitleStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun titleFor(sessionId: String): String? =
        prefs.getString(sessionId, null)?.takeIf { it.isNotBlank() }

    fun set(sessionId: String, title: String) {
        val cleaned = title.trim()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(sessionId).apply()
        } else {
            prefs.edit().putString(sessionId, cleaned).apply()
        }
    }

    fun remove(sessionId: String) {
        prefs.edit().remove(sessionId).apply()
    }

    private companion object {
        const val PREFS = "alba_titles"
    }
}
