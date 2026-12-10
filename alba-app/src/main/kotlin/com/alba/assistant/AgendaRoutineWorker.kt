package com.alba.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * The daily-agenda routine's hands (Phase 6): reads today's
 * real calendar events and posts them as a notification from
 * ALBA. Without the calendar grant it ends quietly — a
 * routine never invents an agenda it could not read.
 */
class AgendaRoutineWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val access = CalendarAccess(applicationContext)
        if (!access.canRead()) return Result.success()
        val events = access.todaysEvents()
        val text = if (events.isEmpty()) {
            com.alba.assistant.settings.LanguageStore.wrap(applicationContext, com.alba.assistant.settings.LanguageStore.current(applicationContext)).getString(R.string.chat_calendar_empty_today)
        } else {
            events.take(4).joinToString(" · ") { "${it.timeLabel} ${it.title}" }
        }
        postNotification(text)
        return Result.success()
    }

    private fun postNotification(text: String) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
            ?: return
        val channel = NotificationChannel(
            WeatherRoutineWorker.CHANNEL_ID,
            "ALBA routines",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager.createNotificationChannel(channel)
        val openApp = PendingIntent.getActivity(
            applicationContext,
            1,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(
            applicationContext,
            WeatherRoutineWorker.CHANNEL_ID,
        )
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("ALBA")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted — the routine ran;
            // only the shade entry is missing, nothing faked.
        }
    }

    companion object {
        const val NOTIFICATION_ID = 4202
        const val WORK_NAME = "alba_daily_agenda"
    }
}
