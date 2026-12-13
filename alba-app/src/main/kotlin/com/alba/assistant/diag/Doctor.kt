package com.alba.assistant.diag

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
        val id: String? = null,
    )

    data class Report(
        val time: String,
        val appVersion: String,
        val device: String,
        val android: String,
        val micGranted: Boolean,
        val notificationsGranted: Boolean,
        val calendarGranted: Boolean,
        val contactsGranted: Boolean = true,
        val calendarWriteGranted: Boolean = true,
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
        val dailyAgendaHour: Int? = null,
        val autonomyLevel: String = "ASSISTED",
        val standingInstructions: Int = 0,
        val notificationAccess: Boolean = false,
        val capturedNotifications: Int = 0,
        val wakeEarsRunning: Boolean = false,
        val voiceModelStatus: String = "",
        val earModelStatus: String = "",
        val termuxBridgeStatus: String = "",
        val termuxVoiceStatus: String = "",
        val recentErrors: List<String>,
        val termuxInstalled: Boolean = false,
        val termuxPermissionGranted: Boolean = false,
        val networkAvailable: Boolean = true,
        val registeredTools: List<String> = emptyList(),
        val failedTasks: Int = 0,
        val failedTaskDetails: List<String> = emptyList(),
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
        out.appendLine("  microphone ${mark(report.micGranted)} · notifications ${mark(report.notificationsGranted)}")
        out.appendLine("  calendar read ${mark(report.calendarGranted)} · calendar write ${mark(report.calendarWriteGranted)} · contacts ${mark(report.contactsGranted)}")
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
        out.appendLine("Wake ears (always listening): ${mark(report.wakeEarsRunning)}")
        out.appendLine("Installed voice model: ${report.voiceModelStatus}")
        out.appendLine("Local ear (Whisper) model: ${report.earModelStatus}")
        out.appendLine("Termux bridge (sshd): ${report.termuxBridgeStatus}")
        out.appendLine("Termux voice service: ${report.termuxVoiceStatus}")
        out.appendLine("Autonomy: ${report.autonomyLevel} · standing instructions: ${report.standingInstructions}")
        out.appendLine("Network validated: ${mark(report.networkAvailable)}")
        out.appendLine("Termux installed: ${mark(report.termuxInstalled)} · command permission: ${mark(report.termuxPermissionGranted)}")
        out.appendLine("Registered tools: ${report.registeredTools.size} · ${report.registeredTools.joinToString(", ")}")
        out.appendLine("Failed tasks in current runtime: ${report.failedTasks}")
        out.appendLine()
        out.appendLine("Detected issues and targeted repair prompts:")
        val prompts = repairPrompts(report)
        if (prompts.isEmpty()) {
            out.appendLine("  No actionable issue detected by the checks that ran.")
        } else {
            prompts.forEachIndexed { index, prompt ->
                out.appendLine()
                out.appendLine("  [${index + 1}] ${prompt.first}")
                out.appendLine(prompt.second)
            }
        }
        out.appendLine()
        out.appendLine("Recent errors:")
        if (report.recentErrors.isEmpty()) {
            out.appendLine("  (none recorded)")
        } else {
            report.recentErrors.forEach { out.appendLine("  $it") }
        }
        return out.toString().trimEnd()
    }


    /**
     * Builds a separate repair prompt for each actionable finding.
     * Prompts are evidence-based and explicitly forbid changing secrets,
     * permissions or settings without the user's approval.
     */
    fun repairPrompts(report: Report): List<Pair<String, String>> {
        val prompts = mutableListOf<Pair<String, String>>()
        if (report.activeEngine.startsWith("no provider passed the live probe") &&
            report.engines.none { it.probe.startsWith("answers ✓") }
        ) {
            prompts += "No active AI provider" to
                "ALBA has no provider that passed its live probe. Review configured provider keys, model IDs, network/DNS reachability and endpoint responses. Do not ask for or expose secret values; explain which provider can be configured and what evidence is missing."
        }
        report.engines.forEach { engine ->
            when {
                !engine.hasKey -> Unit // An unconfigured provider is not automatically a fault.
                engine.probe == "does not answer ✗" ||
                    engine.probe.startsWith("probe error:") ||
                    engine.probe.startsWith("probe timed out") ->
                    prompts += "Provider: ${engine.name}" to
                        "Investigate the failed live probe for ${engine.name}. Model: ${engine.model ?: "unknown"}. " +
                        "Evidence: ${engine.probe}. Trace DNS, TLS, endpoint, model availability, quota and response parsing. " +
                        "Do not request or print API keys. Propose the smallest fix and tests; do not change settings without approval."
            }
        }
        if (!report.micGranted) {
            prompts += "Microphone permission" to
                "Check which enabled ALBA feature requires RECORD_AUDIO. Explain the exact user-facing permission path and verify graceful behavior when denied. Do not open settings or request permission automatically."
        }
        if (!report.notificationsGranted) {
            prompts += "Android notification permission" to
                "Check notification-dependent ALBA features under Android 13+. Identify which features are affected and ensure the app degrades gracefully. Do not change permission state."
        }
        if (!report.calendarGranted || !report.calendarWriteGranted) {
            val missing = buildList {
                if (!report.calendarGranted) add("READ_CALENDAR")
                if (!report.calendarWriteGranted) add("WRITE_CALENDAR")
            }.joinToString(" and ")
            prompts += "Calendar permission" to
                "The following calendar permission(s) are denied: $missing. Check the corresponding read/create/update flows and ensure ALBA explains the missing permission while unrelated features continue working. Do not request permission automatically."
        }
        if (!report.contactsGranted) {
            prompts += "Contacts permission" to
                "READ_CONTACTS is denied. Check contact search and lookup flows, ensure they fail gracefully with a clear permission explanation, and verify unrelated chat and tools remain available. Do not request permission automatically."
        }
        if (report.wakeEnabled && !report.wakeEarsRunning) {
            prompts += "Wake listener stopped" to
                "Investigate why wake-by-name is enabled while WakeListenerService is not running. Inspect service lifecycle, microphone permission, Android background restrictions and crash logs. Propose a fix with regression tests; do not silently change user settings."
        }
        report.failedTaskDetails.forEachIndexed { index, detail ->
            prompts += "Failed task ${index + 1}" to
                "Diagnose this failed ALBA task: ${detail.take(500)}. Identify the responsible tool or service, distinguish execution failure from verification failure, and propose a minimal fix with a regression test. Do not rerun the task or change user data."
        }
        if (!report.networkAvailable) {
            prompts += "No validated network connection" to
                "Android currently reports no validated internet connection. Check Wi-Fi/mobile connectivity, captive portal state, VPN and DNS reachability. Do not modify network settings automatically."
        }
        if (!report.termuxInstalled) {
            prompts += "Termux is not installed" to
                "ALBA cannot execute terminal commands because the Termux package is not installed. Explain that the official Termux app is required, then the RUN_COMMAND permission must be granted. Do not install apps or change settings automatically."
        } else if (!report.termuxPermissionGranted) {
            prompts += "Termux bridge permission" to
                "Termux is installed but ALBA lacks com.termux.permission.RUN_COMMAND. Explain the exact Android permission path and verify Termux external-app policy. Do not change permissions automatically."
        }
        report.recentErrors.forEachIndexed { index, error ->
            prompts += "Recent logged error ${index + 1}" to
                "Diagnose this exact ALBA log entry: ${error.take(700)}. Trace it to the responsible component, identify a reproducible root cause, and propose a minimal code fix plus a regression test. Do not assume the log message alone proves the root cause."
        }
        return prompts
    }

    private const val PROBE_TIMEOUT_MS = 12_000L

    internal suspend fun probeEngine(
        engine: com.alba.ai.AiEngine,
        timeoutMs: Long = PROBE_TIMEOUT_MS,
    ): String {
        return try {
            kotlinx.coroutines.withTimeoutOrNull(timeoutMs) {
                engine.probeDiagnostic().take(400).ifBlank { "does not answer ✗" }
            } ?: ("probe timed out after " +
                if (timeoutMs >= 1_000L) "${timeoutMs / 1_000}s" else "${timeoutMs}ms")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            "probe error: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    /** Gathers the snapshot live: real permission checks, real engine probes. */
    suspend fun examine(context: Context, graph: AppGraph): Report {
        fun granted(permission: String) =
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        // Which vault key belongs to which engine id — the
        // built-in and custom providers; presence only, never values.
        val keyFor = mapOf(
            "gemini" to KeystoreVault.KEY_GEMINI,
            "openai" to KeystoreVault.KEY_OPENAI,
            "groq" to KeystoreVault.KEY_GROQ,
            "nvidia" to KeystoreVault.KEY_NVIDIA,
            "anthropic" to KeystoreVault.KEY_ANTHROPIC,
        )
        val termuxInstalled = runCatching {
            context.packageManager.getPackageInfo("com.termux", 0)
            true
        }.getOrDefault(false)
        val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivity.activeNetwork
        val capabilities = network?.let(connectivity::getNetworkCapabilities)
        val networkAvailable = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        val customProviderIds = graph.customProviderStore.all().map { it.id }.toSet()
        // Resolve local vault/model metadata serially, then probe keyed providers
        // concurrently. A 12-second per-provider timeout must not become a
        // 12-second-per-provider wait when several engines are configured.
        val enginesToCheck = graph.registry.registeredEngines().map { engine ->
            val keyName = keyFor[engine.id]
                ?: if (engine.id in customProviderIds) graph.customKey(engine.id) else null
            val hasKey = keyName?.let { graph.vault.has(it) } ?: false
            Triple(
                engine,
                hasKey,
                if (hasKey) graph.modelStore.modelFor(engine.id) ?: "default" else null,
            )
        }
        val engineChecks = coroutineScope {
            enginesToCheck.map { (engine, hasKey, model) ->
                async {
                    val probe = if (hasKey) probeEngine(engine) else "not probed (no key)"
                    engine to EngineLine(
                        name = engine.displayName,
                        hasKey = hasKey,
                        model = model,
                        probe = probe,
                        id = engine.id,
                    )
                }
            }.awaitAll()
        }
        val engines = engineChecks.map { it.second }
        val liveResponderIds = engineChecks
            .filter { it.second.probe.startsWith("answers ✓") }
            .map { it.first.id }
        val cachedId = graph.router.cachedEngineId()
        val preferredId = graph.router.preferredEngineId()
        val activeEngine = when {
            cachedId != null && cachedId in liveResponderIds -> "cached and live: $cachedId"
            preferredId != null && preferredId in liveResponderIds -> "preferred and live: $preferredId"
            liveResponderIds.isNotEmpty() ->
                "first live responder: ${liveResponderIds.first()} (router cache not populated)"
            else -> "no provider passed the live probe" +
                (preferredId?.let { " (preferred: $it)" } ?: "")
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
            contactsGranted = granted(Manifest.permission.READ_CONTACTS),
            calendarWriteGranted = granted(Manifest.permission.WRITE_CALENDAR),
            engines = engines,
            activeEngine = activeEngine,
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
            dailyAgendaHour = RoutineStore(context).dailyAgendaHour(),
            autonomyLevel = com.alba.assistant.settings.AutonomyStore(context).level().name,
            standingInstructions = graph.instructionsStore.all().size,
            notificationAccess = com.alba.assistant.notify.AlbaNotificationListener.isEnabled(context),
            capturedNotifications = com.alba.assistant.notify.NotificationStore(context).all().size,
            wakeEarsRunning = com.alba.assistant.voice.WakeListenerService.running,
            voiceModelStatus = com.alba.voice.speech.LocalTextToSpeech(context).status(),
            earModelStatus = com.alba.voice.speech.LocalWhisperEar(context).status(),
            termuxBridgeStatus = com.alba.assistant.termux.TermuxBridge.statusLine(),
            termuxVoiceStatus = com.alba.assistant.termux.TermuxBridge
                .voiceServiceVersion()?.let { "v\$it answering" } ?: "not answering",
            recentErrors = errors,
            termuxInstalled = termuxInstalled,
            termuxPermissionGranted = termuxInstalled && granted("com.termux.permission.RUN_COMMAND"),
            networkAvailable = networkAvailable,
            registeredTools = graph.toolGateway.availableTools().map { it.id }.sorted(),
            failedTasks = graph.taskEngine.tasks.value.count {
                it.state == com.alba.core.task.TaskState.FAILED
            },
            failedTaskDetails = graph.taskEngine.tasks.value
                .filter { it.state == com.alba.core.task.TaskState.FAILED }
                .takeLast(8)
                .map { "${it.title}: ${it.detail ?: "no failure detail"}" },
        ).also {
            AlbaLog.info("Doctor", "examination completed")
        }
    }
}
