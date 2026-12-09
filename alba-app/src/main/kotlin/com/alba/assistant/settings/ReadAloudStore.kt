package com.alba.assistant.settings

import android.content.Context

/**
 * Whether she reads her chat replies aloud (Phase 4). Off by
 * default — a chat is silent until he asks for her voice in it.
 */
class ReadAloudStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    private companion object {
        const val PREFS = "alba_read_aloud"
        const val KEY_ENABLED = "enabled"
    }
}
