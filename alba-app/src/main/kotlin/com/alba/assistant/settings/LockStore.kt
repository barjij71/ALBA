package com.alba.assistant.settings

import android.content.Context

/**
 * Whether ALBA asks for his fingerprint / device credential
 * when the app starts (Phase 5). The gate can only be turned
 * on when the device can actually authenticate — she never
 * locks him out of his own assistant.
 */
class LockStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(): Boolean = prefs.getBoolean(KEY_ENABLED, false)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    private companion object {
        const val PREFS = "alba_lock"
        const val KEY_ENABLED = "enabled"
    }
}
