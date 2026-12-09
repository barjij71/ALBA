package com.alba.assistant.settings

import android.content.Context

/**
 * The voice recognition language — deliberately INDEPENDENT of
 * the interface language (Hassan's fix, 2026-12-08): his UI may
 * be English while he speaks Moroccan Darija, and the
 * recognizer must follow his voice, not his menus. Default is
 * Moroccan Arabic (ar-MA), ALBA's first language.
 */
class VoiceStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun recognitionTag(): String =
        prefs.getString(KEY_RECOGNITION_TAG, null)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_TAG

    fun saveRecognitionTag(tag: String) {
        prefs.edit().putString(KEY_RECOGNITION_TAG, tag).apply()
    }

    /** Wake-by-name on the voice screen (Phase 4): she listens for «Alba». */
    fun wakeWordEnabled(): Boolean = prefs.getBoolean(KEY_WAKE_WORD, false)

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_WORD, enabled).apply()
    }

    companion object {
        const val DEFAULT_TAG = "ar-MA"
        const val TAG_DARIJA = "ar-MA"
        const val TAG_ENGLISH = "en-US"
        const val TAG_FRENCH = "fr-FR"

        private const val PREFS_NAME = "alba_voice"
        private const val KEY_RECOGNITION_TAG = "recognition_tag"
        private const val KEY_WAKE_WORD = "wake_word_enabled"
    }
}
