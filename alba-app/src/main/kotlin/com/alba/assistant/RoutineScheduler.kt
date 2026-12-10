package com.alba.assistant

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.alba.assistant.settings.RoutineStore
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Schedules and cancels her standing routines (WorkManager —
 * survives reboots and process death, unlike an in-app timer).
 */
object RoutineScheduler {

    /** Starts (or moves) the daily weather routine to [hour]:00 local. */
    fun scheduleDailyWeather(context: Context, hour: Int) {
        val now = LocalDateTime.now()
        var first = now.toLocalDate().atTime(hour, 0)
        if (!first.isAfter(now)) {
            first = first.plusDays(1)
        }
        val delayMs = first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() -
            System.currentTimeMillis()
        val request = PeriodicWorkRequestBuilder<WeatherRoutineWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WeatherRoutineWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
        RoutineStore(context).setDailyWeatherHour(hour)
    }

    /** Stops the daily weather routine, if one runs. */
    fun cancelDailyWeather(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WeatherRoutineWorker.WORK_NAME)
        RoutineStore(context).setDailyWeatherHour(null)
    }

    /** Starts (or moves) the daily agenda routine to [hour]:00 local. */
    fun scheduleDailyAgenda(context: Context, hour: Int) {
        val now = LocalDateTime.now()
        var first = now.toLocalDate().atTime(hour, 0)
        if (!first.isAfter(now)) {
            first = first.plusDays(1)
        }
        val delayMs = first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() -
            System.currentTimeMillis()
        val request = PeriodicWorkRequestBuilder<AgendaRoutineWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            AgendaRoutineWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
        RoutineStore(context).setDailyAgendaHour(hour)
    }

    /** Stops the daily agenda routine, if one runs. */
    fun cancelDailyAgenda(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(AgendaRoutineWorker.WORK_NAME)
        RoutineStore(context).setDailyAgendaHour(null)
    }
/** Starts (or moves) the morning briefing routine to [hour]:00 local. */
    fun scheduleMorningBriefing(context: Context, hour: Int) {
        val now = LocalDateTime.now()
        var first = now.toLocalDate().atTime(hour, 0)
        if (!first.isAfter(now)) {
            first = first.plusDays(1)
        }
        val delayMs = first.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() -
            System.currentTimeMillis()
        val request = PeriodicWorkRequestBuilder<BriefingRoutineWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            BriefingRoutineWorker.WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
        RoutineStore(context).setMorningBriefingHour(hour)
    }

    /** Stops the morning briefing routine, if one runs. */
    fun cancelMorningBriefing(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(BriefingRoutineWorker.WORK_NAME)
        RoutineStore(context).setMorningBriefingHour(null)
    }
}
