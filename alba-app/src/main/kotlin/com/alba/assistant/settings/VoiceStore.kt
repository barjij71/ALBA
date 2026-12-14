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

    fun recognitionTag(): String {
        val stored = prefs.getString(KEY_RECOGNITION_TAG, null)
            ?.takeIf { it.isNotBlank() } ?: return DEFAULT_TAG
        // Darija deferred (Hassan 2026-12-12): Arabic for now.
        return if (stored == "ar-MA") DEFAULT_TAG else stored
    }

    fun saveRecognitionTag(tag: String) {
        prefs.edit().putString(KEY_RECOGNITION_TAG, tag).apply()
    }

    /** Her speaking speed (Phase 4): 1.0 is natural pace. */
    fun speechRate(): Float =
        prefs.getFloat(KEY_SPEECH_RATE, 0.9f).coerceIn(0.5f, 2.0f)

    fun saveSpeechRate(rate: Float) {
        prefs.edit().putFloat(KEY_SPEECH_RATE, rate.coerceIn(0.5f, 2.0f)).apply()
    }

    /** Which voice speaks first (Hassan 2026-12-12). */
    fun voiceEngine(): String =
        prefs.getString(KEY_VOICE_ENGINE, null)?.takeIf { it.isNotBlank() }
            ?: ENGINE_AUTO

    fun saveVoiceEngine(engine: String) {
        prefs.edit().putString(KEY_VOICE_ENGINE, engine).apply()
    }

    /** Installed female voice id 0..4 (Hassan 2026-12-12). */
    fun voiceSid(): Int = prefs.getInt(KEY_VOICE_SID, 2).coerceIn(0, 4)
    /** Chosen Termux Arabic female voice (Hassan 2026-12-14). */
    fun termuxVoice(): String =
        prefs.getString(KEY_TERMUX_VOICE, null)?.takeIf { it.isNotBlank() }
            ?: "ar-SA-ZariyahNeural"

    fun saveTermuxVoice(voice: String) {
        prefs.edit().putString(KEY_TERMUX_VOICE, voice).apply()
    }

    fun saveVoiceSid(sid: Int) {
        prefs.edit().putInt(KEY_VOICE_SID, sid.coerceIn(0, 4)).apply()
    }

    /** Wake-by-name on the voice screen (Phase 4): she listens for «Alba». */
    fun wakeWordEnabled(): Boolean = prefs.getBoolean(KEY_WAKE_WORD, true)

    fun setWakeWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_WORD, enabled).apply()
    }

    /** Always-present wake ears service (Phase 16). */
    fun wakeServiceEnabled(): Boolean = prefs.getBoolean(KEY_WAKE_SERVICE, false)

    fun setWakeServiceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WAKE_SERVICE, enabled).apply()
    }

    companion object {
        const val DEFAULT_TAG = "ar-SA"
        const val TAG_DARIJA = "ar-SA"
        const val TAG_ENGLISH = "en-US"
        const val TAG_FRENCH = "fr-FR"

        private const val PREFS_NAME = "alba_voice"
        private const val KEY_RECOGNITION_TAG = "recognition_tag"
        private const val KEY_WAKE_WORD = "wake_word_enabled"
        private const val KEY_WAKE_SERVICE = "wake_service_enabled"
        private const val KEY_SPEECH_RATE = "speech_rate"
        private const val KEY_VOICE_ENGINE = "voice_engine"
        private const val KEY_VOICE_SID = "voice_sid"
        const val ENGINE_AUTO = "auto"
        const val ENGINE_EDGE = "edge"
        const val ENGINE_LOCAL = "local"
        const val ENGINE_DEVICE = "device"
        const val ENGINE_TERMUX = "termux"
        private const val KEY_TERMUX_VOICE = "termux_voice"
    }
}
