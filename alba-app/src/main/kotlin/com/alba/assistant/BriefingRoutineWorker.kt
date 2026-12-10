package com.alba.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.alba.ai.json.MiniJson
import com.alba.assistant.diag.AlbaLog
import com.alba.assistant.settings.FactsStore
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The morning briefing routine's hands (Phase 11 — the
 * proactivity pack): she speaks FIRST. At the chosen hour the
 * briefing is composed from the same real sources as the chat
 * briefing card — Fès weather (Open-Meteo, keyless), today's
 * calendar (only with the grant), one remembered fact (only
 * when one exists) — and delivered as one notification. A
 * source that fails is simply absent; if nothing exists, no
 * notification is posted at all. An empty briefing is never
 * fabricated to fill the shade.
 */
class BriefingRoutineWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val weather = fetchWeatherText()
        val events = mutableListOf<String>()
        val access = CalendarAccess(applicationContext)
        if (access.canRead()) {
            access.todaysEvents().take(4).forEach {
                events += "${it.timeLabel} ${it.title}"
            }
        }
        val fact = FactsStore(applicationContext).all().firstOrNull()
        val important = com.alba.assistant.notify.NotificationStore(applicationContext)
            .importantSince(System.currentTimeMillis() - 24 * 60 * 60 * 1000L)
            .size
        val importantLine = if (important > 0) {
            com.alba.assistant.settings.LanguageStore.wrap(applicationContext, com.alba.assistant.settings.LanguageStore.current(applicationContext)).getString(
                R.string.briefing_important_notifications,
                important,
            )
        } else {
            null
        }
        val lines = BriefingText.lines(weather, events, fact, importantLine)
        if (lines.isEmpty()) {
            AlbaLog.info("Briefing", "morning briefing skipped — nothing to report")
            return Result.success()
        }
        postNotification(lines.joinToString("\n"))
        AlbaLog.info("Briefing", "morning briefing delivered (${lines.size} lines)")
        return Result.success()
    }

    private fun fetchWeatherText(): String? = try {
        val geo = getJson(
            "https://geocoding-api.open-meteo.com/v1/search?name=" +
                URLEncoder.encode("Fes", "UTF-8") + "&count=1&language=en",
        ) ?: return null
        val place = (geo["results"] as? List<*>)?.firstOrNull() as? Map<*, *> ?: return null
        val lat = (place["latitude"] as? Number)?.toDouble() ?: return null
        val lon = (place["longitude"] as? Number)?.toDouble() ?: return null
        val forecast = getJson(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m&daily=temperature_2m_max,temperature_2m_min&timezone=auto",
        ) ?: return null
        val temp = ((forecast["current"] as? Map<*, *>)?.get("temperature_2m") as? Number)
            ?.toDouble() ?: return null
        val daily = forecast["daily"] as? Map<*, *>
        val max = ((daily?.get("temperature_2m_max") as? List<*>)?.firstOrNull() as? Number)?.toDouble()
        val min = ((daily?.get("temperature_2m_min") as? List<*>)?.firstOrNull() as? Number)?.toDouble()
        val range = if (max != null && min != null) {
            " (${min.toInt()}° – ${max.toInt()}°)"
        } else {
            ""
        }
        "Fès: ${temp.toInt()}°C$range"
    } catch (e: Exception) {
        null
    }

    private fun getJson(url: String): Map<*, *>? {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
        }
        return try {
            if (connection.responseCode !in 200..299) {
                null
            } else {
                connection.inputStream.bufferedReader().use {
                    MiniJson.parse(it.readText())
                } as? Map<*, *>
            }
        } finally {
            connection.disconnect()
        }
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
            2,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(
            applicationContext,
            WeatherRoutineWorker.CHANNEL_ID,
        )
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(
                com.alba.assistant.settings.LanguageStore.wrap(applicationContext, com.alba.assistant.settings.LanguageStore.current(applicationContext)).getString(R.string.briefing_notification_title),
            )
            .setContentText(text.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted — the briefing was
            // composed; only the shade entry is missing.
            AlbaLog.warn("Briefing", "briefing composed but notifications are not granted")
        }
    }

    companion object {
        const val NOTIFICATION_ID = 4203
        const val WORK_NAME = "alba_morning_briefing"
    }
}

/**
 * The briefing's composition, kept pure so it is unit-tested
 * without Android: every line exists only when its source
 * truly produced it.
 */
object BriefingText {

    fun lines(
        weather: String?,
        events: List<String>,
        fact: String?,
        importantLine: String? = null,
    ): List<String> {
        val lines = mutableListOf<String>()
        weather?.takeIf { it.isNotBlank() }?.let { lines += "🌤 $it" }
        events.forEach { lines += "📅 $it" }
        // Count only — notification content (above all
        // codes) never rides the briefing.
        importantLine?.takeIf { it.isNotBlank() }?.let { lines += "📬 $it" }
        fact?.takeIf { it.isNotBlank() }?.let { lines += "💭 $it" }
        return lines
    }
}
