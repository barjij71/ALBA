package com.alba.assistant.settings

import android.content.Context

/**
 * Remembers which day the morning briefing card was last
 * shown, so she greets him with it once a day — not on every
 * visit to the chat.
 */
class BriefingStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastShownDate(): String? = prefs.getString(KEY_DATE, null)

    fun markShownToday() {
        val today = java.time.LocalDate.now().toString()
        prefs.edit().putString(KEY_DATE, today).apply()
    }

    fun shownToday(): Boolean = lastShownDate() == java.time.LocalDate.now().toString()

    private companion object {
        const val PREFS = "alba_briefing"
        const val KEY_DATE = "last_shown_date"
    }
}
