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
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The daily-weather routine's hands: fetches Fès weather from
 * Open-Meteo (keyless, like her weather tool) and posts it as
 * a notification from ALBA. A failed fetch is a silent retry,
 * never a fabricated forecast in his notification shade.
 */
class WeatherRoutineWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val text = fetchWeatherText() ?: return Result.retry()
        postNotification(text)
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
            CHANNEL_ID,
            "ALBA routines",
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        manager.createNotificationChannel(channel)
        val openApp = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("ALBA")
            .setContentText(text)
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
        const val CHANNEL_ID = "alba_routines"
        const val NOTIFICATION_ID = 4201
        const val WORK_NAME = "alba_daily_weather"
    }
}
