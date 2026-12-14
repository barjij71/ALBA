package com.alba.assistant.settings

import android.content.Context

/**
 * Her standing routines — today, one: the daily weather at a
 * chosen hour. Persisted so Settings can show and cancel what
 * conversation created.
 */
class RoutineStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** The hour (0–23) of the daily weather routine, or null when none runs. */
    fun dailyWeatherHour(): Int? {
        val hour = prefs.getInt(KEY_WEATHER_HOUR, -1)
        return hour.takeIf { it in 0..23 }
    }

    fun setDailyWeatherHour(hour: Int?) {
        prefs.edit().apply {
            if (hour == null) remove(KEY_WEATHER_HOUR) else putInt(KEY_WEATHER_HOUR, hour)
        }.apply()
    }

    /** The hour (0–23) of the daily agenda routine, or null when none runs. */
    fun dailyAgendaHour(): Int? {
        val hour = prefs.getInt(KEY_AGENDA_HOUR, -1)
        return hour.takeIf { it in 0..23 }
    }

    fun setDailyAgendaHour(hour: Int?) {
        prefs.edit().apply {
            if (hour == null) remove(KEY_AGENDA_HOUR) else putInt(KEY_AGENDA_HOUR, hour)
        }.apply()
    }

    /** The hour (0–23) of the morning briefing routine, or null when none runs. */
    fun morningBriefingHour(): Int? {
        val hour = prefs.getInt(KEY_BRIEFING_HOUR, -1)
        return hour.takeIf { it in 0..23 }
    }

    fun setMorningBriefingHour(hour: Int?) {
        prefs.edit().apply {
            if (hour == null) remove(KEY_BRIEFING_HOUR) else putInt(KEY_BRIEFING_HOUR, hour)
        }.apply()
    }

    private companion object {
        const val PREFS = "alba_routines"
        const val KEY_WEATHER_HOUR = "daily_weather_hour"
        const val KEY_AGENDA_HOUR = "daily_agenda_hour"
        const val KEY_BRIEFING_HOUR = "morning_briefing_hour"
    }
}
