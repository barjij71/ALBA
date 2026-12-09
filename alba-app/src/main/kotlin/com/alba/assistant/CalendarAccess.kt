package com.alba.assistant

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One event of today, ready to read aloud or show. */
data class TodayEvent(val title: String, val timeLabel: String)

/**
 * ALBA's hands on the phone's real calendar (CalendarContract).
 * Reading needs READ_CALENDAR, writing needs WRITE_CALENDAR;
 * both are checked here and reported honestly — nothing here
 * invents an event or pretends one was saved.
 */
class CalendarAccess(private val context: Context) {

    fun canRead(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.READ_CALENDAR,
    ) == PackageManager.PERMISSION_GRANTED

    fun canWrite(): Boolean = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.WRITE_CALENDAR,
    ) == PackageManager.PERMISSION_GRANTED

    /** Today's events in order; empty when the day is free (or unreadable). */
    fun todaysEvents(): List<TodayEvent> {
        if (!canRead()) return emptyList()
        val zone = ZoneId.systemDefault()
        val start = java.time.LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = java.time.LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { builder ->
            ContentUris.appendId(builder, start)
            ContentUris.appendId(builder, end)
        }.build()
        val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
        val events = mutableListOf<Pair<Long, TodayEvent>>()
        try {
            context.contentResolver.query(
                uri,
                arrayOf(
                    CalendarContract.Instances.TITLE,
                    CalendarContract.Instances.BEGIN,
                    CalendarContract.Instances.ALL_DAY,
                ),
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val title = cursor.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    val begin = cursor.getLong(1)
                    val allDay = cursor.getInt(2) == 1
                    val label = if (allDay) {
                        "—"
                    } else {
                        Instant.ofEpochMilli(begin).atZone(zone).format(timeFormat)
                    }
                    events += begin to TodayEvent(title, label)
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }
        return events.sortedBy { it.first }.map { it.second }
    }

    /**
     * Creates a 30-minute event with a 10-minute alert.
     * False when there is no writable calendar or the insert
     * fails — the caller reports that honestly.
     */
    fun createReminder(title: String, atEpochMs: Long): Boolean {
        if (!canWrite()) return false
        val calendarId = writableCalendarId() ?: return false
        return try {
            val values = ContentValues().apply {
                put(CalendarContract.Events.DTSTART, atEpochMs)
                put(CalendarContract.Events.DTEND, atEpochMs + 30 * 60 * 1000L)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.CALENDAR_ID, calendarId)
                put(CalendarContract.Events.EVENT_TIMEZONE, ZoneId.systemDefault().id)
                put(CalendarContract.Events.HAS_ALARM, 1)
            }
            val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
                ?: return false
            val eventId = ContentUris.parseId(uri)
            val reminder = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, 10)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, reminder)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** The first visible calendar she may write to; the primary one wins. */
    private fun writableCalendarId(): Long? {
        var fallback: Long? = null
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.IS_PRIMARY,
                    // CalendarColumns.CAL_ACCESS_LEVEL — the
                    // interface is protected in CalendarContract,
                    // so the column travels by its real name.
                    "access_level",
                ),
                null,
                null,
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val isPrimary = cursor.getInt(1) == 1
                    val access = cursor.getInt(2)
                    if (access < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                    if (isPrimary) return id
                    if (fallback == null) fallback = id
                }
            }
        } catch (e: Exception) {
            return null
        }
        return fallback
    }
}
