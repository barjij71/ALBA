package com.alba.assistant.diag

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.alba.assistant.AppGraph
import com.alba.assistant.data.KeystoreVault
import com.alba.assistant.settings.LockStore
import com.alba.assistant.settings.ReadAloudStore
import com.alba.assistant.settings.RoutineStore
import com.alba.assistant.settings.VoiceStore

/**
 * The doctor (Hassan's order, 2026-12-09): one examination of
 * the app and every service in it — device, permissions, keys
 * (presence only, never values), a LIVE probe of each engine
 * that has a key, voice and data state — rendered as one text
 * report he can copy with a single button and send to Muse.
 *
 * The report's shape is a pure function ([format]) over a
 * snapshot ([Report]) so its wording is unit-testable; the
 * snapshot itself is gathered live by [examine].
 */
object Doctor {

    data class EngineLine(
        val name: String,
        val hasKey: Boolean,
        val model: String?,
        val probe: String,
    )

    data class Report(
        val time: String,
        val appVersion: String,
        val device: String,
        val android: String,
        val micGranted: Boolean,
        val notificationsGranted: Boolean,
        val calendarGranted: Boolean,
        val engines: List<EngineLine>,
        val activeEngine: String,
        val recognitionTag: String,
        val wakeEnabled: Boolean,
        val readAloudEnabled: Boolean,
        val appLockEnabled: Boolean,
        val language: String,
        val conversations: Int,
        val messages: Int,
        val facts: Int,
        val dailyWeatherHour: Int?,
        val morningBriefingHour: Int? = null,
        val notificationAccess: Boolean = false,
        val capturedNotifications: Int = 0,
    val accessibilityAccess: Boolean = false,
    val wakeEarsRunning: Boolean = false,
        val recentErrors: List<String>,
    )

    fun format(report: Report): String {
        fun mark(ok: Boolean) = if (ok) "✓" else "✗"
        val out = StringBuilder()
        out.appendLine("ALBA — تقرير الفحص / Diagnostics report")
        out.appendLine("Time: ${report.time}")
        out.appendLine("App: ALBA ${report.appVersion}")
        out.appendLine("Device: ${report.device} · Android ${report.android}")
        out.appendLine()
        out.appendLine("Permissions:")
        out.appendLine("  microphone ${mark(report.micGranted)} · notifications ${mark(report.notificationsGranted)} · calendar ${mark(report.calendarGranted)}")
        out.appendLine()
        out.appendLine("Engines (live probe, keys are presence only):")
        for (engine in report.engines) {
            val key = if (engine.hasKey) "key ✓" else "no key"
            val model = engine.model?.let { " · model $it" } ?: ""
            out.appendLine("  - ${engine.name}: $key$model — ${engine.probe}")
        }
        out.appendLine("Active engine: ${report.activeEngine}")
        out.appendLine()
        out.appendLine("Voice & settings:")
        out.appendLine("  recognition ${report.recognitionTag} · wake-by-name ${mark(report.wakeEnabled)} · read-aloud ${mark(report.readAloudEnabled)} · app lock ${mark(report.appLockEnabled)} · language ${report.language}")
        out.appendLine("Data: ${report.conversations} conversations · ${report.messages} messages · ${report.facts} remembered facts")
        out.appendLine("Notification access: ${mark(report.notificationAccess)} · ${report.capturedNotifications} captured (on-device only)")
        out.appendLine("Accessibility (screen hands): ${mark(report.accessibilityAccess)}")
        out.appendLine("Wake ears (always listening): ${mark(report.wakeEarsRunning)}")
        out.appendLine(
            "Routines: " + listOfNotNull(
                report.dailyWeatherHour?.let { "daily weather at $it:00" },
                report.morningBriefingHour?.let { "morning briefing at $it:00" },
            ).ifEmpty { listOf("none") }.joinToString(" · "),
        )
        out.appendLine()
        out.appendLine("Recent errors:")
        if (report.recentErrors.isEmpty()) {
            out.appendLine("  (none recorded)")
        } else {
            report.recentErrors.forEach { out.appendLine("  $it") }
        }
        return out.toString().trimEnd()
    }

    /** Gathers the snapshot live: real permission checks, real engine probes. */
    suspend fun examine(context: Context, graph: AppGraph): Report {
        fun granted(permission: String) =
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        // Which vault key belongs to which engine id — the
        // four built-in providers; presence only, never values.
        val keyFor = mapOf(
            "gemini" to KeystoreVault.KEY_GEMINI,
            "openai" to KeystoreVault.KEY_OPENAI,
            "groq" to KeystoreVault.KEY_GROQ,
            "nvidia" to KeystoreVault.KEY_NVIDIA,
        )
        val engines = graph.registry.registeredEngines().map { engine ->
            val hasKey = keyFor[engine.id]?.let { graph.vault.has(it) } ?: false
            val probe = when {
                !hasKey -> "not probed (no key)"
                else -> try {
                    if (engine.probe()) "answers ✓" else "does not answer ✗"
                } catch (e: Exception) {
                    "probe error: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            EngineLine(
                name = engine.displayName,
                hasKey = hasKey,
                model = if (hasKey) graph.modelStore.modelFor(engine.id) ?: "default" else null,
                probe = probe,
            )
        }
        val summaries = graph.conversationSummaries()
        val errors = AlbaLog.entries()
            .filter { it.contains(" ERROR ") || it.contains(" CRASH ") }
            .takeLast(8)
        val voiceStore = VoiceStore(context)
        return Report(
            time = java.text.SimpleDateFormat(
                "yyyy-MM-dd HH:mm:ss",
                java.util.Locale.US,
            ).format(java.util.Date()),
            appVersion = packageInfo?.versionName ?: "?",
            device = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            android = "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            micGranted = granted(Manifest.permission.RECORD_AUDIO),
            notificationsGranted = if (Build.VERSION.SDK_INT >= 33) {
                granted(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                true
            },
            calendarGranted = granted(Manifest.permission.READ_CALENDAR),
            engines = engines,
            activeEngine = when (val status = graph.router.status()) {
                is com.alba.ai.EngineStatus.Connected -> "connected: ${status.engineId}"
                else -> "no engine connected"
            },
            recognitionTag = voiceStore.recognitionTag(),
            wakeEnabled = voiceStore.wakeWordEnabled(),
            readAloudEnabled = ReadAloudStore(context).enabled(),
            appLockEnabled = LockStore(context).enabled(),
            language = com.alba.assistant.settings.LanguageStore.current(context).tag,
            conversations = summaries.size,
            messages = summaries.sumOf { it.messageCount },
            facts = graph.factsStore.all().size,
            dailyWeatherHour = RoutineStore(context).dailyWeatherHour(),
            morningBriefingHour = RoutineStore(context).morningBriefingHour(),
            notificationAccess = com.alba.assistant.notify.AlbaNotificationListener.isEnabled(context),
            capturedNotifications = com.alba.assistant.notify.NotificationStore(context).all().size,
            accessibilityAccess = com.alba.assistant.access.AlbaAccessibilityService.isEnabled(context),
            wakeEarsRunning = com.alba.assistant.voice.WakeListenerService.running,
            recentErrors = errors,
        ).also {
            AlbaLog.info("Doctor", "examination completed")
        }
    }
}
