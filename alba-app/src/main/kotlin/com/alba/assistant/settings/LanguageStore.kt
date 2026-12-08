package com.alba.assistant.settings

import android.content.Context
import java.util.Locale

/** Languages ALBA speaks, from day one. */
enum class AppLanguage(val tag: String) {
    EN("en"),
    AR("ar"),
    FR("fr");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag == tag } ?: EN
    }
}

/**
 * Persists the chosen language in SharedPreferences and applies it by
 * wrapping contexts — switching is immediate (the activity recreates and
 * every string, including Arabic RTL layout, follows the new locale).
 */
object LanguageStore {

    private const val PREFS = "alba_settings"
    private const val KEY_LANGUAGE = "language_tag"

    fun current(context: Context): AppLanguage {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE, AppLanguage.EN.tag))
    }

    fun save(context: Context, language: AppLanguage) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, language.tag)
            .apply()
    }

    /** Returns a context whose resources resolve in [language]. */
    fun wrap(context: Context, language: AppLanguage): Context {
        val locale = Locale.forLanguageTag(language.tag)
        Locale.setDefault(locale)
        val config = android.content.res.Configuration(context.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }
}
