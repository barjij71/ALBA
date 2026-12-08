package com.alba.assistant.settings

import android.content.Context

/** How full her answers should be — his choice, Phase 1 polish. */
enum class ReplyStyle {
    CONCISE,
    BALANCED,
    DETAILED,
}

/**
 * Persists the reply-style choice (Settings → Reply style).
 * BALANCED is her natural prompt voice; the other two add one
 * steering instruction per conversation.
 */
class StyleStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun style(): ReplyStyle =
        prefs.getString(KEY_STYLE, null)
            ?.let { runCatching { ReplyStyle.valueOf(it) }.getOrNull() }
            ?: ReplyStyle.BALANCED

    fun setStyle(style: ReplyStyle) {
        prefs.edit().putString(KEY_STYLE, style.name).apply()
    }

    private companion object {
        const val PREFS = "alba_style"
        const val KEY_STYLE = "reply_style"
    }
}
