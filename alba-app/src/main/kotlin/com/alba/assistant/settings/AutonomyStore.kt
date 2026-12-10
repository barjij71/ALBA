package com.alba.assistant.settings

import android.content.Context

/** How much ALBA may do without asking first (Phase 8). */
enum class AutonomyLevel {
    ASSISTED,
    SUPERVISED,
    ADVANCED,
    TRUSTED,
}

/**
 * The autonomy policy the TaskEngine consults before parking
 * a sensitive task for approval. The levels, exactly as the
 * Settings card states them:
 *
 * - ASSISTED: she asks before every sensitive action.
 * - SUPERVISED: reminders and standing routines run alone;
 *   opening links still asks.
 * - ADVANCED: reminders, routines and links run alone.
 * - TRUSTED: sensitive actions run without asking.
 *
 * Read-only tools never needed approval at any level. The
 * user's choice persists; ASSISTED is the default.
 */
class AutonomyStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun level(): AutonomyLevel {
        val name = prefs.getString(KEY_LEVEL, null) ?: return AutonomyLevel.ASSISTED
        return runCatching { AutonomyLevel.valueOf(name) }
            .getOrDefault(AutonomyLevel.ASSISTED)
    }

    fun setLevel(level: AutonomyLevel) {
        prefs.edit().putString(KEY_LEVEL, level.name).apply()
    }

    /** Whether [toolId] may run without an approval card. */
    fun autoApproves(toolId: String): Boolean = when (level()) {
        AutonomyLevel.ASSISTED -> false
        AutonomyLevel.SUPERVISED ->
            toolId in setOf("calendar.remind", "routine.daily_weather", "routine.daily_agenda", "routine.morning_briefing")
        AutonomyLevel.ADVANCED ->
            toolId in setOf(
                "calendar.remind",
                "routine.daily_weather",
                "routine.daily_agenda",
                "routine.morning_briefing",
                "device.open_url",
            )
        AutonomyLevel.TRUSTED -> true
    }

    private companion object {
        const val PREFS = "alba_autonomy"
        const val KEY_LEVEL = "level"
    }
}
