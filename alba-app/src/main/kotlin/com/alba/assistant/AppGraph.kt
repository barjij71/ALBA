package com.alba.assistant

import android.content.Context
import com.alba.ai.ChatRole
import com.alba.ai.ChatTurn
import com.alba.ai.EngineException
import com.alba.ai.EngineRegistry
import com.alba.ai.EngineRouter
import com.alba.ai.GeminiEngine
import com.alba.ai.OpenAiEngine
import com.alba.ai.transport.UrlConnectionTransport
import com.alba.assistant.data.KeystoreVault
import android.content.ContextWrapper
import android.os.BatteryManager
import com.alba.core.approval.ApprovalBroker
import com.alba.core.session.SessionManager
import com.alba.core.task.ResultVerifier
import com.alba.core.task.TaskEngine
import com.alba.gateway.GatewayTaskExecutor
import com.alba.gateway.RegistryToolGateway
import com.alba.gateway.ToolDescriptor
import com.alba.gateway.ToolResult
import com.alba.gateway.tools.CalculatorTool
import com.alba.gateway.tools.TimeTool
import com.alba.memory.ChatMessage
import com.alba.memory.ConversationStore
import com.alba.memory.FileConversationStore
import com.alba.memory.MessageAuthor
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The app's wiring in one place: vault → engines → router, and
 * the shared session + conversation store that chat and voice
 * both speak through, so a conversation is one conversation
 * whichever surface it happens on.
 *
 * Engines are registered from the start but stay silent until
 * their key exists in the vault AND their probe passes — the
 * router's rule, not a UI claim.
 */
class AppGraph private constructor(context: Context) {

    private val appContext = context.applicationContext

    /**
     * Tool answers speak the language he chose in the app,
     * not the phone's system locale.
     */
    private val localized: android.content.Context
        get() = com.alba.assistant.settings.LanguageStore.wrap(
            appContext,
            com.alba.assistant.settings.LanguageStore.current(appContext),
        )

    val vault = KeystoreVault(context)

    private val transport = UrlConnectionTransport()

    /** The user's model choices; engines consult it on every call. */
    val modelStore = com.alba.assistant.settings.ModelStore(context)

    val customProviderStore = com.alba.assistant.settings.CustomProviderStore(context)

    val usageStore = com.alba.assistant.settings.UsageStore(context)

    /** Engines report their providers' own usage blocks here. */
    val usageSink = com.alba.ai.UsageSink { engineId, _, promptTokens, completionTokens ->
        usageStore.record(engineId, promptTokens, completionTokens)
    }

    val taskHistoryStore = com.alba.assistant.settings.TaskHistoryStore(context)

    /** Tasks parked at his approval card, kept across process death (Phase 14). */
    val parkedTaskStore = com.alba.assistant.settings.ParkedTaskStore(context)

    /** His chosen speaking speed for every voice she has. */
    fun speechRate(): Float =
        com.alba.assistant.settings.VoiceStore(appContext).speechRate()

    /**
     * Her voice chain in his chosen order (Settings → Voice):
     * natural online, installed offline, device — automatic
     * tries all three, a chosen one goes first.
     */
    fun voiceChain(languageTag: String): com.alba.voice.speech.TextToSpeech {
        val edge = com.alba.voice.speech.EdgeTextToSpeech(
            appContext,
            languageTag = { languageTag },
            rateProvider = { speechRate() },
        )
        val local = com.alba.voice.speech.LocalTextToSpeech(
            appContext,
            rateProvider = { speechRate() },
            sidProvider = {
                com.alba.assistant.settings.VoiceStore(appContext).voiceSid()
            },
        )
        val device = com.alba.voice.speech.AndroidTextToSpeech(
            appContext,
            language = java.util.Locale.forLanguageTag(languageTag),
            rateProvider = { speechRate() },
        )
        val ordered = when (
            com.alba.assistant.settings.VoiceStore(appContext).voiceEngine()
        ) {
            com.alba.assistant.settings.VoiceStore.ENGINE_EDGE ->
                listOf(edge, local, device)
            com.alba.assistant.settings.VoiceStore.ENGINE_DEVICE ->
                listOf(device, local, edge)
            else -> listOf(edge, local, device)
        }
        return ordered.reduceRight { primary, fallback ->
            com.alba.voice.speech.FallbackTextToSpeech(primary, fallback)
        }
    }

    /** ALBA's real voice: Gemini speech synthesis behind the vault key. */
    val geminiSpeech = com.alba.ai.GeminiSpeechSynthesizer(
        apiKeyProvider = { vault.get(KeystoreVault.KEY_GEMINI) },
        transport = transport,
    )

    /**
     * Her ears, same provider: Gemini transcription — the
     * device recognizer has no Moroccan Darija (error 11 on
     * Hassan's phone), Gemini does. Deliberately pinned to
     * the fast lite model, NOT his chosen chat model: ears
     * must be quick, and a flagship chat model's tiny
     * per-minute quota and demand spikes must never throttle
     * listening (his voice turns crawled behind exactly that,
     * 2026-12-08).
     */
    val geminiTranscriber = com.alba.ai.GeminiTranscriber(
        apiKeyProvider = { vault.get(KeystoreVault.KEY_GEMINI) },
        transport = transport,
        modelProvider = { com.alba.ai.GeminiEngine.DEFAULT_MODEL },
        languageTagProvider = {
            com.alba.assistant.settings.VoiceStore(context).recognitionTag()
        },
    )

    /**
     * The Gemini engine as itself — beyond chat routing, it is
     * her search grounding and her eyes (attachments). Same
     * instance the router uses; no second key path.
     */
    val geminiEngine = GeminiEngine(
        apiKeyProvider = { vault.get(KeystoreVault.KEY_GEMINI) },
        transport = transport,
        modelOverride = { modelStore.modelFor("gemini") },
        streamingTransport = com.alba.ai.transport.UrlConnectionStreamingTransport(),
        usageSink = usageSink,
    )

    val registry = EngineRegistry().apply {
        register(
            OpenAiEngine(
                apiKeyProvider = { vault.get(KeystoreVault.KEY_OPENAI) },
                transport = transport,
                modelOverride = { modelStore.modelFor("openai") },
                usageSink = usageSink,
                streamingTransport = com.alba.ai.transport.UrlConnectionStreamingTransport(),
            ),
        )
        register(geminiEngine)
        register(
            com.alba.ai.OpenAiCompatibleEngine(
                id = "groq",
                displayName = "Groq",
                baseUrl = "https://api.groq.com/openai/v1",
                defaultModel = "llama-3.3-70b-versatile",
                apiKeyProvider = { vault.get(KeystoreVault.KEY_GROQ) },
                transport = transport,
                modelOverride = { modelStore.modelFor("groq") },
                usageSink = usageSink,
                streamingTransport = com.alba.ai.transport.UrlConnectionStreamingTransport(),
            ),
        )
        register(
            com.alba.ai.OpenAiCompatibleEngine(
                id = "nvidia",
                displayName = "NVIDIA",
                baseUrl = "https://integrate.api.nvidia.com/v1",
                // The old default (meta/llama-3.3-70b-instruct)
                // was retired by NVIDIA — HTTP 410, proven live
                // 2026-12-09 with Hassan's own key. Nemotron 3
                // Ultra answered a real chat call the same day.
                defaultModel = "nvidia/nemotron-3-ultra-550b-a55b",
                apiKeyProvider = { vault.get(KeystoreVault.KEY_NVIDIA) },
                transport = transport,
                modelOverride = { modelStore.modelFor("nvidia") },
                usageSink = usageSink,
                streamingTransport = com.alba.ai.transport.UrlConnectionStreamingTransport(),
            ),
        )
        register(
            com.alba.ai.AnthropicEngine(
                apiKeyProvider = { vault.get(KeystoreVault.KEY_ANTHROPIC) },
                transport = transport,
                modelOverride = { modelStore.modelFor("anthropic") },
                usageSink = usageSink,
                streamingTransport = com.alba.ai.transport.UrlConnectionStreamingTransport(),
            ),
        )
        // His own providers, added by name + endpoint in
        // Settings — first-class engines from the first frame.
        customProviderStore.all().forEach { provider ->
            register(customEngine(provider))
        }
    }

    /** Builds the engine for one user-added provider. */
    fun customEngine(
        provider: com.alba.assistant.settings.CustomProvider,
    ): com.alba.ai.OpenAiCompatibleEngine =
        com.alba.ai.OpenAiCompatibleEngine(
            id = provider.id,
            displayName = provider.name,
            baseUrl = provider.baseUrl,
            defaultModel = provider.model.ifBlank { "default" },
            apiKeyProvider = { vault.get(customKey(provider.id)) },
            transport = transport,
            modelOverride = { modelStore.modelFor(provider.id) },
            usageSink = usageSink,
            streamingTransport = com.alba.ai.transport.UrlConnectionStreamingTransport(),
        )

    /** Registers (or replaces) a user-added provider at runtime. */
    fun registerCustomProvider(provider: com.alba.assistant.settings.CustomProvider) {
        registry.register(customEngine(provider))
    }

    /** The vault slot of a user-added provider's key. */
    fun customKey(engineId: String): String = "custom_key_$engineId"

    val router = EngineRouter(registry)

    val sessionManager = SessionManager()

    /** Conversations persist on disk (Phase 4): they survive restarts. */
    val conversationStore: ConversationStore =
        FileConversationStore(File(context.filesDir, "conversations"))

    /** ALBA's approval boundary — decisions happen in her UI, nowhere else. */
    val approvalBroker = ApprovalBroker()

    /** Facts she remembers about Hassan across conversations. */
    val factsStore = com.alba.assistant.settings.FactsStore(context)

    /** Standing instructions (Phase 17), seeded once, his to edit. */
    val instructionsStore =
        com.alba.assistant.settings.InstructionsStore(context)

    /** The names he gives his conversations (Phase 5). */
    val titleStore = com.alba.assistant.settings.TitleStore(context)

    /** The tool gateway: every tool ALBA can run, registered explicitly. */
    val toolGateway = RegistryToolGateway().apply {
        registerTool(CalculatorTool.descriptor) { args -> CalculatorTool.evaluate(args) }
        val timeTool = TimeTool()
        registerTool(timeTool.descriptor) { args -> timeTool.run(args) }
        // Arbitrary shell commands are SENSITIVE and pass through
        // the same approval card, task journal and result verifier.
        registerTool(
            ToolDescriptor(
                "termux.run",
                "Run an approved command in Termux",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val command = args["command"]?.trim().orEmpty()
            val workdir = args["workdir"]?.trim().orEmpty().ifBlank { "~/" }
            if (command.isBlank()) {
                ToolResult.Failure("the Termux command is empty")
            } else {
                com.alba.assistant.termux.TermuxCommandRunner.run(
                    appContext,
                    command,
                    workdir,
                )
            }
        }
        registerTool(ToolDescriptor("device.battery", "Battery level")) {
            val sticky = context.registerReceiver(
                null,
                android.content.IntentFilter(
                    android.content.Intent.ACTION_BATTERY_CHANGED,
                ),
            )
            val raw = sticky?.getIntExtra(
                android.os.BatteryManager.EXTRA_LEVEL, -1,
            ) ?: -1
            val scale = sticky?.getIntExtra(
                android.os.BatteryManager.EXTRA_SCALE, -1,
            ) ?: -1
            val level = if (raw >= 0 && scale > 0) raw * 100 / scale else -1
            if (level < 0) {
                ToolResult.Failure("battery level is not available")
            } else {
                ToolResult.Success("Battery is at $level%")
            }
        }
        // Opening a website leaves the app and goes wherever the
        // address leads — SENSITIVE, so it parks at ALBA's own
        // approval card before anything opens (Hassan's gate).
        registerTool(
            ToolDescriptor(
                "device.open_url",
                "Open a website",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val url = args["url"]?.takeIf { it.startsWith("https://") }
            if (url == null) {
                ToolResult.Failure("no valid address to open")
            } else {
                try {
                    appContext.startActivity(
                        android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(url),
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    ToolResult.Success("Opened $url")
                } catch (e: Exception) {
                    ToolResult.Failure("could not open $url: ${e.message}")
                }
            }
        }
        // Her long-term memory of him — the gap she named
        // herself (2026-12-08). Remembering is his explicit
        // ask in the command itself, so both stay READ_ONLY.
        registerTool(ToolDescriptor("memory.remember", "Remember a fact")) { args ->
            val fact = args["fact"]?.trim().orEmpty()
            if (fact.isEmpty()) {
                ToolResult.Failure("nothing to remember")
            } else {
                factsStore.add(fact)
                ToolResult.Success("Remembered: $fact")
            }
        }
        registerTool(ToolDescriptor("memory.recall", "Recall remembered facts")) { args ->
            val query = args["query"]?.trim().orEmpty()
            val facts = if (query.isEmpty()) factsStore.all() else factsStore.search(query)
            when {
                facts.isNotEmpty() ->
                    ToolResult.Success(facts.joinToString("\n") { "• $it" })
                query.isNotEmpty() ->
                    ToolResult.Success("ما عندي حتى معلومة محفوظة على «$query».")
                else ->
                    ToolResult.Success("I don't remember anything yet — tell me «تذكري أن…» and I will keep it.")
            }
        }
        // Her ear on the shade (Phase 12): what landed, and
        // what he spent — read from her on-device record.
        // Codes are masked in chat: the full text lives only
        // on the Notifications screen, behind his tap and
        // the app lock, never in persisted chat history.
        registerTool(ToolDescriptor("notifications.recent", "Recent notifications")) {
            if (!com.alba.assistant.notify.AlbaNotificationListener.isEnabled(appContext)) {
                ToolResult.Success(
                    localized.getString(R.string.chat_notifications_permission_needed),
                )
            } else {
                val recent = com.alba.assistant.notify.NotificationStore(appContext)
                    .recent(30)
                    .filter {
                        it.category !=
                            com.alba.assistant.notify.NotificationTriage.Category.PROMO
                    }
                    .take(8)
                if (recent.isEmpty()) {
                    ToolResult.Success(
                        localized.getString(R.string.chat_notifications_empty),
                    )
                } else {
                    ToolResult.Success(
                        recent.joinToString("\n") { entry ->
                            val icon = when (entry.category) {
                                com.alba.assistant.notify.NotificationTriage.Category.MONEY -> "💳"
                                com.alba.assistant.notify.NotificationTriage.Category.CODE -> "🔑"
                                com.alba.assistant.notify.NotificationTriage.Category.DELIVERY -> "📦"
                                com.alba.assistant.notify.NotificationTriage.Category.MESSAGE -> "💬"
                                else -> "🔔"
                            }
                            val warn = if (entry.scamFlags.isNotEmpty()) " ⚠️" else ""
                            val body = if (
                                entry.category ==
                                com.alba.assistant.notify.NotificationTriage.Category.CODE
                            ) {
                                localized.getString(R.string.chat_notifications_code_masked)
                            } else {
                                listOf(entry.title, entry.text)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" — ")
                                    .take(140)
                            }
                            "$icon ${entry.appLabel}$warn: $body"
                        },
                    )
                }
            }
        }
        registerTool(ToolDescriptor("expenses.summary", "Spending summary")) {
            val store = com.alba.assistant.notify.NotificationStore(appContext)
            val now = java.util.Calendar.getInstance()
            val totals = com.alba.assistant.notify.NotificationLedger.monthTotals(
                store.all(),
                now.get(java.util.Calendar.YEAR),
                now.get(java.util.Calendar.MONTH) + 1,
            )
            if (totals.movements == 0) {
                ToolResult.Success(
                    localized.getString(R.string.chat_expenses_empty),
                )
            } else {
                ToolResult.Success(
                    localized.getString(
                        R.string.chat_expenses_summary,
                        "%.2f".format(totals.outgoing),
                        "%.2f".format(totals.incoming),
                        totals.movements,
                    ),
                )
            }
        }
        // Her hands inside apps (Phase 13): reading the
        // screen is free; acting on it parks at his
        // approval card like every sensitive tool.
        registerTool(ToolDescriptor("screen.read", "Read the screen")) {
            val service = com.alba.assistant.access.AlbaAccessibilityService.instance
            if (service == null) {
                ToolResult.Success(
                    localized.getString(R.string.chat_screen_permission_needed),
                )
            } else {
                val live = service.readActiveWindow()
                val snapshot =
                    com.alba.assistant.access.AlbaAccessibilityService.lastOtherSnapshot
                val chosen = when {
                    live != null && live.packageName != appContext.packageName -> live
                    snapshot != null -> snapshot
                    else -> live
                }
                if (chosen == null || chosen.elements.isEmpty()) {
                    ToolResult.Success(
                        localized.getString(R.string.chat_screen_empty),
                    )
                } else {
                    val lines = mutableListOf<String>()
                    val ageMinutes =
                        (System.currentTimeMillis() - chosen.timestampMs) / 60_000
                    lines += if (chosen === snapshot && ageMinutes >= 1) {
                        localized.getString(
                            R.string.chat_screen_header_snapshot,
                            chosen.appLabel,
                            ageMinutes.toInt(),
                        )
                    } else {
                        localized.getString(
                            R.string.chat_screen_header,
                            chosen.appLabel,
                        )
                    }
                    com.alba.assistant.access.ScreenSummary
                        .readableLines(chosen.elements)
                        .forEach { lines += "• $it" }
                    val tappable = com.alba.assistant.access.ScreenSummary
                        .tappableLabels(chosen.elements)
                    if (tappable.isNotEmpty()) {
                        lines += localized.getString(
                            R.string.chat_screen_tappable,
                            tappable.joinToString(" · "),
                        )
                    }
                    ToolResult.Success(lines.joinToString("\n"))
                }
            }
        }
        registerTool(
            ToolDescriptor(
                "screen.tap",
                "Tap on screen",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val service = com.alba.assistant.access.AlbaAccessibilityService.instance
            val target = args["target"].orEmpty()
            when {
                service == null -> ToolResult.Success(
                    localized.getString(R.string.chat_screen_permission_needed),
                )
                target.isBlank() -> ToolResult.Failure("no tap target")
                else -> {
                    val tapped = service.tapByName(target)
                    if (tapped != null) {
                        ToolResult.Success(
                            localized.getString(R.string.chat_screen_tapped, tapped),
                        )
                    } else {
                        ToolResult.Success(
                            localized.getString(R.string.chat_screen_not_found, target),
                        )
                    }
                }
            }
        }
        registerTool(
            ToolDescriptor(
                "screen.scroll",
                "Scroll the screen",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val service = com.alba.assistant.access.AlbaAccessibilityService.instance
            if (service == null) {
                ToolResult.Success(
                    localized.getString(R.string.chat_screen_permission_needed),
                )
            } else {
                val down = args["direction"] != "up"
                if (service.scroll(down)) {
                    ToolResult.Success(
                        localized.getString(R.string.chat_screen_scrolled),
                    )
                } else {
                    ToolResult.Success(
                        localized.getString(R.string.chat_screen_empty),
                    )
                }
            }
        }
        // Real weather from Open-Meteo — no key, no account.
        registerTool(ToolDescriptor("info.weather", "Weather")) { args ->
            fetchWeather(args["city"] ?: "Fes")
        }
        // His calendar (Phase 3): reading the day is READ_ONLY;
        // writing a reminder is SENSITIVE — it parks at his
        // approval card, which shows the title and the moment.
        val calendarAccess = CalendarAccess(appContext)
        registerTool(ToolDescriptor("calendar.today", "Today's calendar")) {
            if (!calendarAccess.canRead()) {
                ToolResult.Success(
                    localized.getString(R.string.chat_calendar_permission_needed),
                )
            } else {
                val events = calendarAccess.todaysEvents()
                if (events.isEmpty()) {
                    ToolResult.Success(localized.getString(R.string.chat_calendar_empty_today))
                } else {
                    ToolResult.Success(
                        events.joinToString("\n") { "• ${it.timeLabel} — ${it.title}" },
                    )
                }
            }
        }
        registerTool(
            ToolDescriptor(
                "calendar.remind",
                "Calendar reminder",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val title = args["title"]?.trim().orEmpty()
            val atMs = args["atEpochMs"]?.toLongOrNull()
            when {
                title.isEmpty() || atMs == null ->
                    ToolResult.Failure("the reminder is missing its title or time")
                !calendarAccess.canWrite() ->
                    ToolResult.Success(
                        localized.getString(R.string.chat_calendar_permission_needed),
                    )
                calendarAccess.createReminder(title, atMs) ->
                    ToolResult.Success(localized.getString(R.string.chat_reminder_set, title))
                else ->
                    ToolResult.Failure("no writable calendar was found on this phone")
            }
        }
        // A standing routine is persistent work in his name —
        // SENSITIVE, confirmed on the same card.
        registerTool(
            ToolDescriptor(
                "routine.daily_weather",
                "Daily weather routine",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val hour = args["hour"]?.toIntOrNull()?.takeIf { it in 0..23 } ?: 8
            RoutineScheduler.scheduleDailyWeather(appContext, hour)
            ToolResult.Success(
                localized.getString(R.string.chat_routine_set, "%02d:00".format(hour)),
            )
        }
        // The second standing routine (Phase 6): his agenda,
        // delivered as a notification every morning.
        registerTool(
            ToolDescriptor(
                "routine.daily_agenda",
                "Daily agenda routine",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val hour = args["hour"]?.toIntOrNull()?.takeIf { it in 0..23 } ?: 8
            RoutineScheduler.scheduleDailyAgenda(appContext, hour)
            ToolResult.Success(
                localized.getString(R.string.chat_routine_agenda_set, "%02d:00".format(hour)),
            )
        }
        // The third standing routine (Phase 11): the
        // morning briefing — she speaks first, composing
        // weather, agenda and a remembered fact into one
        // notification at the chosen hour.
        registerTool(
            ToolDescriptor(
                "routine.morning_briefing",
                "Morning briefing routine",
                com.alba.core.task.TaskRisk.SENSITIVE,
            ),
        ) { args ->
            val hour = args["hour"]?.toIntOrNull()?.takeIf { it in 0..23 } ?: 8
            RoutineScheduler.scheduleMorningBriefing(appContext, hour)
            ToolResult.Success(
                localized.getString(R.string.chat_routine_briefing_set, "%02d:00".format(hour)),
            )
        }
        // Reads a page's text — the planner's research step
        // (Phase 7). Same fetcher the link summarizer uses;
        // the output is the page's own words, capped.
        registerTool(ToolDescriptor("web.read", "Read a web page")) { args ->
            val url = args["url"]?.trim().orEmpty()
            when {
                !url.startsWith("https://") && !url.startsWith("http://") ->
                    ToolResult.Failure("a full page address is needed")
                else -> {
                    val pageText = fetchPageText(url)
                    if (pageText.isNullOrBlank()) {
                        ToolResult.Failure("the page could not be read")
                    } else {
                        ToolResult.Success(pageText.take(2000))
                    }
                }
            }
        }
        // Opens an installed app by the name he calls it
        // (Phase 5) — a launcher lookup, nothing more.
        registerTool(ToolDescriptor("device.open_app", "Open an app")) { args ->
            val name = args["name"]?.trim().orEmpty()
            when {
                name.isEmpty() -> ToolResult.Failure("which app?")
                else -> {
                    val pm = appContext.packageManager
                    val launcherIntent = android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
                    val match = pm.queryIntentActivities(launcherIntent, 0)
                        .firstOrNull { info ->
                            info.loadLabel(pm).toString().contains(name, ignoreCase = true)
                        }
                    when (match) {
                        null -> ToolResult.Success(
                            localized.getString(R.string.chat_app_not_found, name),
                        )
                        else -> try {
                            val launch = android.content.Intent(android.content.Intent.ACTION_MAIN)
                                .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
                                .setClassName(match.activityInfo.packageName, match.activityInfo.name)
                                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            appContext.startActivity(launch)
                            ToolResult.Success(
                                localized.getString(
                                    R.string.chat_app_opened,
                                    match.loadLabel(pm).toString(),
                                ),
                            )
                        } catch (e: Exception) {
                            ToolResult.Failure("the app could not be opened")
                        }
                    }
                }
            }
        }
        // Looks a name up in his contacts (Phase 5) — reads
        // only with the permission he granted in Settings.
        registerTool(ToolDescriptor("contacts.search", "Search contacts")) { args ->
            val query = args["query"]?.trim().orEmpty()
            when {
                query.isEmpty() -> ToolResult.Failure("whose number?")
                !hasContactsPermission() -> ToolResult.Success(
                    localized.getString(R.string.chat_contacts_permission_needed),
                )
                else -> {
                    val found = searchContacts(query)
                    if (found.isEmpty()) {
                        ToolResult.Success(
                            localized.getString(R.string.chat_contacts_none, query),
                        )
                    } else {
                        ToolResult.Success(found.joinToString("\n") { "• $it" })
                    }
                }
            }
        }
    }

    private fun hasContactsPermission(): Boolean =
        androidx.core.content.ContextCompat.checkSelfPermission(
            appContext,
            android.Manifest.permission.READ_CONTACTS,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** Up to five "Name — number" lines matching [query]. */
    private fun searchContacts(query: String): List<String> {
        val uri = android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val results = mutableListOf<String>()
        try {
            appContext.contentResolver.query(
                uri,
                projection,
                "${android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$query%"),
                "${android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(
                    android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                )
                val numberIndex = cursor.getColumnIndex(
                    android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                )
                while (cursor.moveToNext() && results.size < 5) {
                    val name = cursor.getString(nameIndex)?.trim().orEmpty()
                    val number = cursor.getString(numberIndex)?.trim().orEmpty()
                    if (name.isNotEmpty() && number.isNotEmpty()) {
                        val line = "$name — $number"
                        if (line !in results) results += line
                    }
                }
            }
        } catch (e: Exception) {
            com.alba.assistant.diag.AlbaLog.warn("Contacts", "search failed: ${e.message}")
        }
        return results
    }

    /**
     * The morning briefing's lines: weather, today's calendar,
     * one remembered fact — each included only when it truly
     * exists. Empty means no card; she never pads a greeting
     * with invented plans.
     */
    suspend fun briefingLines(): List<String> {
        val lines = mutableListOf<String>()
        (fetchWeather("Fes") as? ToolResult.Success)?.output?.let { lines += "🌤 $it" }
        val calendarAccess = CalendarAccess(appContext)
        if (calendarAccess.canRead()) {
            val events = calendarAccess.todaysEvents()
            if (events.isEmpty()) {
                lines += "📅 " + localized.getString(R.string.chat_calendar_empty_today)
            } else {
                events.take(4).forEach { lines += "📅 ${it.timeLabel} — ${it.title}" }
            }
        }
        val important = com.alba.assistant.notify.NotificationStore(appContext)
            .importantSince(System.currentTimeMillis() - 24 * 60 * 60 * 1000L)
            .size
        if (important > 0) {
            lines += "📬 " + localized.getString(
                R.string.briefing_important_notifications,
                important,
            )
        }
        factsStore.all().firstOrNull()?.let { lines += "💭 $it" }
        return lines
    }

    /**
     * Current weather + today's range for [city] from
     * Open-Meteo (free, keyless). Any network or shape failure
     * is an honest unavailability, never a fabricated forecast.
     */
    private suspend fun fetchWeather(city: String): ToolResult =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val encoded = java.net.URLEncoder.encode(city, "UTF-8")
                val geo = httpGetJson(
                    "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en",
                ) ?: return@withContext ToolResult.Failure("weather is unavailable right now")
                val place = (geo["results"] as? List<*>)?.firstOrNull() as? Map<*, *>
                    ?: return@withContext ToolResult.Failure("I don't know the place \"$city\"")
                val lat = (place["latitude"] as? Number)?.toDouble()
                val lon = (place["longitude"] as? Number)?.toDouble()
                if (lat == null || lon == null) {
                    return@withContext ToolResult.Failure("weather is unavailable right now")
                }
                val name = place["name"] as? String ?: city
                val country = place["country"] as? String ?: ""
                val forecast = httpGetJson(
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                        "&current=temperature_2m,weather_code" +
                        "&daily=temperature_2m_max,temperature_2m_min&timezone=auto",
                ) ?: return@withContext ToolResult.Failure("weather is unavailable right now")
                val current = forecast["current"] as? Map<*, *>
                val temp = (current?.get("temperature_2m") as? Number)?.toDouble()
                    ?: return@withContext ToolResult.Failure("weather is unavailable right now")
                val code = (current["weather_code"] as? Number)?.toInt() ?: -1
                val daily = forecast["daily"] as? Map<*, *>
                val max = ((daily?.get("temperature_2m_max") as? List<*>)?.firstOrNull() as? Number)?.toDouble()
                val min = ((daily?.get("temperature_2m_min") as? List<*>)?.firstOrNull() as? Number)?.toDouble()
                val where = if (country.isBlank()) name else "$name, $country"
                val range = if (max != null && min != null) {
                    " — today ${min.toInt()}°C to ${max.toInt()}°C"
                } else {
                    ""
                }
                ToolResult.Success(
                    "$where: ${temp.toInt()}°C, ${weatherLabel(code)}$range",
                )
            } catch (e: Exception) {
                ToolResult.Failure("weather is unavailable right now")
            }
        }

    /** GETs [url] and parses the body as a JSON object; null on any failure. */
    private fun httpGetJson(url: String): Map<*, *>? {
        val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
        }
        return try {
            if (connection.responseCode !in 200..299) {
                null
            } else {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                com.alba.ai.json.MiniJson.parse(body) as? Map<*, *>
            }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    /** Short English label for a WMO weather code (Open-Meteo). */
    private fun weatherLabel(code: Int): String = when (code) {
        0 -> "clear sky"
        1 -> "mainly clear"
        2 -> "partly cloudy"
        3 -> "overcast"
        45, 48 -> "fog"
        51, 53, 55 -> "drizzle"
        56, 57 -> "freezing drizzle"
        61, 63, 65 -> "rain"
        66, 67 -> "freezing rain"
        71, 73, 75, 77 -> "snow"
        80, 81, 82 -> "rain showers"
        85, 86 -> "snow showers"
        95 -> "thunderstorm"
        96, 99 -> "thunderstorm with hail"
        else -> "changing skies"
    }

    /** The management engine: sole execution authority for tool tasks. */
    val autonomyStore = com.alba.assistant.settings.AutonomyStore(context)

    val taskEngine = TaskEngine(
        executor = GatewayTaskExecutor(toolGateway),
        approvals = approvalBroker,
        verifier = ResultVerifier(),
        autoApprove = { task ->
            val toolId = task.payload[GatewayTaskExecutor.PAYLOAD_TOOL_KEY].orEmpty()
            // Arbitrary shell execution never inherits a standing auto-approve rule.
            toolId != "termux.run" && autonomyStore.autoApproves(toolId)
        },
    )

    /** The engine's driver seat: queue processing lives here, on a scope that outlives every screen and every chat turn. */
    private val engineScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
    )

    /**
     * Drives the task queue on [engineScope] — NEVER inline
     * in the caller's coroutine. processQueue() runs a
     * sensitive task by suspending inside the approval
     * request; called inline from runToolTask, the caller's
     * "wait for the outcome" only started after the decision
     * had already been made, so a parked task never surfaced
     * as parked: the reply coroutine hung at the gate, the
     * conversation's placeholder stayed empty (a permanent
     * empty bubble if the process died there), and the result
     * was then reported twice — once by the reply flow and
     * once by the task collector (his phone and the rig,
     * 2026-12-10). Driven from here, the wait observes
     * WAITING_APPROVAL as designed and the collector is the
     * single reporter of the outcome.
     */
    fun driveTasks() {
        engineScope.launch { taskEngine.processQueue() }
    }

    init {
        sessionManager.startNewSession()
        // Her installed voice downloads itself in the
        // background at first start, so the first spoken
        // reply never waits on 22 MB.
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.Dispatchers.IO,
        ).launch {
            com.alba.voice.speech.LocalTextToSpeech(appContext).prepare()
        }
        // Durable task history: every task that reaches a
        // terminal state is written to the store once, so the
        // record survives the app closing (Phase 3).
        kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
        ).launch {
            var seen = emptySet<String>()
            taskEngine.tasks.collect { tasks ->
                val fresh = tasks.filter { it.isTerminal && it.id !in seen }
                if (fresh.isNotEmpty()) {
                    seen = seen + fresh.map { it.id }
                    fresh.forEach { taskHistoryStore.record(it) }
                }
                // Parked-task memory (Phase 14): what waits at
                // his card is written down; what finished is
                // struck off. If the process dies between, the
                // next launch restores the wait — it never
                // executes on its own.
                tasks.forEach { task ->
                    when {
                        task.state == com.alba.core.task.TaskState.WAITING_APPROVAL ->
                            parkedTaskStore.save(task)
                        task.isTerminal -> parkedTaskStore.remove(task.id)
                    }
                }
            }
        }
        // Wake ears (Phase 16): if his toggle is on, her
        // listening service comes back with the app.
        if (com.alba.assistant.settings.VoiceStore(appContext)
                .wakeServiceEnabled()
        ) {
            com.alba.assistant.voice.WakeListenerService.start(appContext)
        }
        // Restore whatever was parked when the last process
        // died, and drive the queue so each one parks at his
        // card again for a fresh decision.
        val parked = parkedTaskStore.load()
        if (parked.isNotEmpty()) {
            engineScope.launch {
                var restored = 0
                parked.forEach { task ->
                    if (taskEngine.restore(task)) restored++
                }
                if (restored > 0) {
                    com.alba.assistant.diag.AlbaLog.info(
                        "Tasks",
                        "restored $restored parked task(s) after restart — awaiting his decision",
                    )
                    taskEngine.processQueue()
                }
            }
        }
    }

    /**
     * Answers [userText] in [sessionId]'s conversation: recent
     * history becomes context, the engine is whichever the
     * router verifies live. Throws [EngineException] with
     * [NO_ENGINE_CONNECTED] when no engine truly answers.
     * [userText] must NOT be in the store yet — it is appended
     * to the turns here, not read back.
     */
    suspend fun replyTo(sessionId: String, userText: String): String =
        chat(sessionId, extraUserText = userText)

    /**
     * Answers the session's last stored user message. Callers
     * that already appended the user's message (chat, voice)
     * use this, so the utterance reaches the engine exactly once.
     *
     * [replyLanguageTag] pins the reply language when the caller
     * knows it — the voice screen passes its recognition
     * language, so a Darija call is answered in Arabic alone and
     * never drifts into a mix (Hassan's report, 2026-12-08).
     */
    suspend fun answerLastUserMessage(
        sessionId: String,
        replyLanguageTag: String? = null,
    ): String = chat(sessionId, extraUserText = null, replyLanguageTag = replyLanguageTag)

    /**
     * Earlier conversations for the history list: one summary
     * per stored session, newest activity first. The preview is
     * his first words in that conversation — how he will
     * recognize it.
     */
    fun conversationSummaries(): List<ConversationSummary> {
        val store = conversationStore as? FileConversationStore ?: return emptyList()
        return store.listSessions()
            .mapNotNull { sessionId ->
                val messages = store.messages(sessionId)
                if (messages.isEmpty()) {
                    null
                } else {
                    ConversationSummary(
                        sessionId = sessionId,
                        preview = messages.firstOrNull { it.author == MessageAuthor.USER }?.text
                            ?: messages.first().text,
                        messageCount = messages.size,
                        lastTimestampEpochMs = messages.last().timestampEpochMs,
                        isCurrent = sessionId ==
                            sessionManager.currentSession.value?.id,
                        title = titleStore.titleFor(sessionId),
                        searchText = messages.joinToString(" ") { it.text }.lowercase(),
                    )
                }
            }
            .sortedByDescending { it.lastTimestampEpochMs }
    }

    /**
     * One backup file with everything that makes ALBA his:
     * every conversation, the facts she keeps, and the
     * settings that shape her (Phase 5). API keys are NOT in
     * it — they never leave the encrypted vault.
     */
    fun buildBackupJson(): String {
        val store = conversationStore as? FileConversationStore
        val conversations = store?.listSessions().orEmpty().map { sessionId ->
            mapOf(
                "id" to sessionId,
                "title" to (titleStore.titleFor(sessionId) ?: ""),
                "messages" to store!!.messages(sessionId).map { message ->
                    mapOf(
                        "author" to message.author.name,
                        "text" to message.text,
                        "ts" to message.timestampEpochMs,
                    )
                },
            )
        }
        val backup = mapOf(
            "app" to "ALBA",
            "version" to 1,
            "exportedAt" to System.currentTimeMillis(),
            "conversations" to conversations,
            "facts" to factsStore.all(),
            "settings" to mapOf(
                "language" to com.alba.assistant.settings.LanguageStore.current(appContext).tag,
                "style" to com.alba.assistant.settings.StyleStore(appContext).style().name,
                "voiceTag" to com.alba.assistant.settings.VoiceStore(appContext).recognitionTag(),
            ),
        )
        return com.alba.ai.json.MiniJson.stringify(backup)
    }

    /**
     * Restores a backup built by [buildBackupJson]: each
     * conversation is rewritten, facts are replaced, and the
     * saved settings are applied. Returns false — changing
     * nothing she can help — when the file is not an ALBA
     * backup. Language applies on the next app start, like
     * every language change.
     */
    fun restoreBackupJson(json: String): Boolean {
        val root = try {
            com.alba.ai.json.MiniJson.parse(json) as? Map<*, *>
        } catch (e: Exception) {
            null
        } ?: return false
        if (root["app"] != "ALBA") return false
        val conversations = root["conversations"] as? List<*> ?: return false
        for (entry in conversations) {
            val conversation = entry as? Map<*, *> ?: continue
            val sessionId = conversation["id"] as? String ?: continue
            val messages = conversation["messages"] as? List<*> ?: continue
            conversationStore.clear(sessionId)
            for (raw in messages) {
                val message = raw as? Map<*, *> ?: continue
                val text = message["text"] as? String ?: continue
                val author = if (message["author"] == "USER") {
                    MessageAuthor.USER
                } else {
                    MessageAuthor.ALBA
                }
                val ts = (message["ts"] as? Number)?.toLong() ?: System.currentTimeMillis()
                conversationStore.append(
                    ChatMessage(
                        id = java.util.UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        author = author,
                        text = text,
                        timestampEpochMs = ts,
                    ),
                )
            }
            val title = (conversation["title"] as? String)?.takeIf { it.isNotBlank() }
            if (title != null) {
                titleStore.set(sessionId, title)
            }
        }
        (root["facts"] as? List<*>)?.let { facts ->
            factsStore.replaceAll(facts.mapNotNull { it as? String })
        }
        (root["settings"] as? Map<*, *>)?.let { settings ->
            (settings["style"] as? String)?.let { name ->
                runCatching {
                    com.alba.assistant.settings.StyleStore(appContext)
                        .setStyle(com.alba.assistant.settings.ReplyStyle.valueOf(name))
                }
            }
            (settings["voiceTag"] as? String)?.let { tag ->
                com.alba.assistant.settings.VoiceStore(appContext).saveRecognitionTag(tag)
            }
            (settings["language"] as? String)?.let { tag ->
                com.alba.assistant.settings.LanguageStore.save(
                    appContext,
                    com.alba.assistant.settings.AppLanguage.fromTag(tag),
                )
            }
        }
        return true
    }

    /**
     * Runs a recognized tool command through the management
     * engine — TaskEngine is the only path, approvals included —
     * and returns its verified output as the reply. Returns null
     * when the words are conversation, not a command. Throws
     * [TOOL_APPROVAL_REQUIRED] when a sensitive tool parks at
     * the approval boundary, so the surface can say so honestly
     * instead of chatting around the gate.
     */
    suspend fun toolReplyFor(sessionId: String, userText: String): String? {
        val call = com.alba.gateway.ToolCommandParser.parse(userText) ?: return null
        if (toolGateway.availableTools().none { it.id == call.toolId }) return null
        return when (val outcome = runToolTask(sessionId, call.toolId, call.arguments)) {
            is ToolTaskOutcome.Completed ->
                com.alba.assistant.ui.chat.ToolStep.marker(call.toolId, true) + "\n" +
                    if (call.toolId == "termux.run") {
                        localized.getString(R.string.chat_termux_success) + "\n" + outcome.text
                    } else {
                        outcome.text
                    }
            ToolTaskOutcome.WaitingApproval -> throw EngineException(TOOL_APPROVAL_REQUIRED)
            is ToolTaskOutcome.Failed ->
                com.alba.assistant.ui.chat.ToolStep.marker(call.toolId, false) + "\n" +
                    if (call.toolId == "termux.run") {
                        localized.getString(R.string.chat_termux_failure) + "\n" + outcome.text
                    } else {
                        outcome.text
                    }
        }
    }

    /** The terminal outcome of one tool task, in the caller's terms. */
    sealed interface ToolTaskOutcome {
        data class Completed(val text: String) : ToolTaskOutcome
        data object WaitingApproval : ToolTaskOutcome
        data class Failed(val text: String) : ToolTaskOutcome
    }

    /**
     * Submits one tool call to the TaskEngine and waits for
     * its terminal state — the single execution path every
     * tool takes, whether a deterministic command named it or
     * an agent plan step did. Approvals, verification and
     * journaling are the engine's, unchanged.
     */
    suspend fun runToolTask(
        sessionId: String,
        toolId: String,
        arguments: Map<String, String>,
    ): ToolTaskOutcome {
        val descriptor = toolGateway.availableTools().firstOrNull { it.id == toolId }
            ?: return ToolTaskOutcome.Failed(localized.getString(R.string.chat_tool_failed))
        // The approval card must show the exact shell command, not
        // merely the generic tool label. Never let a model-supplied detail
        // field hide or replace the command the user is approving.
        val taskArguments = if (toolId == "termux.run") {
            val command = arguments["command"]?.trim().orEmpty()
            arguments + ("detail" to "Termux command awaiting approval:\n$command")
        } else {
            arguments
        }
        val task = taskEngine.submit(
            sessionId = sessionId,
            title = descriptor.displayName,
            risk = GatewayTaskExecutor.riskFor(descriptor),
            requiredEvidence = GatewayTaskExecutor.requiredEvidence,
            payload = GatewayTaskExecutor.payloadFor(toolId, taskArguments),
        )
        driveTasks()
        val finished = taskEngine.tasks
            .first { list ->
                list.firstOrNull { it.id == task.id }?.state in TERMINAL_TASK_STATES
            }
            .first { it.id == task.id }
        return when (finished.state) {
            com.alba.core.task.TaskState.COMPLETED -> {
                com.alba.assistant.diag.AlbaLog.info("Tool", "$toolId completed")
                ToolTaskOutcome.Completed(
                    finished.resultText ?: localized.getString(R.string.chat_tool_failed),
                )
            }
            com.alba.core.task.TaskState.WAITING_APPROVAL -> {
                com.alba.assistant.diag.AlbaLog.info("Tool", "$toolId parked for approval")
                ToolTaskOutcome.WaitingApproval
            }
            else -> {
                com.alba.assistant.diag.AlbaLog.error(
                    "Tool",
                    "$toolId ended ${finished.state}: ${finished.detail ?: "no detail"}",
                )
                ToolTaskOutcome.Failed(
                    finished.detail ?: localized.getString(R.string.chat_tool_failed),
                )
            }
        }
    }

    /**
     * The multi-step agent (JARVIS program Phase 3): when a
     * request carries several intents, the active engine is
     * asked ONCE for a JSON plan over the real tool catalog
     * (AgentPlan), and the steps execute in order through
     * [runToolTask] — the same TaskEngine, approval boundary
     * and verifier as every single command. A sensitive step
     * parks the plan at his approval card and the report says
     * so; the plan never loops (one planning call, at most
     * AgentPlan.MAX_STEPS steps) and a reply that is not a
     * clean plan falls back to ordinary conversation.
     */
    private suspend fun agentPlanReply(sessionId: String, userText: String): String? {
        if (!AgentPlan.looksMultiStep(userText)) return null
        val engine = router.activeEngine() ?: return null
        val todayLabel = java.time.LocalDate.now().format(
            java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy", java.util.Locale.ENGLISH),
        )
        val planReply = try {
            engine.chat(
                listOf(
                    com.alba.ai.ChatTurn(
                        com.alba.ai.ChatRole.SYSTEM,
                        AgentPlan.planningPrompt(userText, todayLabel),
                    ),
                    com.alba.ai.ChatTurn(com.alba.ai.ChatRole.USER, userText),
                ),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            com.alba.assistant.diag.AlbaLog.warn("Agent", "planning call failed: ${e.message}")
            return null
        }
        val steps = AgentPlan.parsePlan(planReply, System.currentTimeMillis()) ?: return null
        if (steps.isEmpty()) return null
        com.alba.assistant.diag.AlbaLog.info(
            "Agent",
            "executing plan of ${steps.size} steps: ${steps.joinToString { it.toolId }}",
        )
        val lines = mutableListOf(
            localized.getString(R.string.chat_plan_header, steps.size),
        )
        for (step in steps) {
            val name = toolGateway.availableTools()
                .firstOrNull { it.id == step.toolId }?.displayName ?: step.toolId
            when (val outcome = runToolTask(sessionId, step.toolId, step.args)) {
                is ToolTaskOutcome.Completed -> lines += if (step.toolId == "termux.run") {
                    "✓ $name: " + localized.getString(R.string.chat_termux_success) + "\n" + outcome.text
                } else {
                    "✓ $name: ${outcome.text}"
                }
                ToolTaskOutcome.WaitingApproval -> {
                    lines += "⏸ $name: " + localized.getString(R.string.chat_plan_waiting)
                    break
                }
                is ToolTaskOutcome.Failed -> lines += if (step.toolId == "termux.run") {
                    "✗ $name: " + localized.getString(R.string.chat_termux_failure) + "\n" + outcome.text
                } else {
                    "✗ $name: ${outcome.text}"
                }
            }
        }
        return lines.joinToString("\n")
    }

    /** The engine a switch command names, or null when the words are not a switch. */
    private fun engineSwitchTarget(text: String): String? {
        val lower = text.lowercase()
        val switchWords = listOf(
            "انتقل", "بدّل", "بدل", "switch to", "passe à", "passer à", "استخدم", "use ",
        )
        if (switchWords.none { lower.contains(it) }) return null
        return when {
            lower.contains("gemini") || lower.contains("جيميناي") -> "gemini"
            lower.contains("anthropic") || lower.contains("claude") -> "anthropic"
            lower.contains("openai") || lower.contains("gpt") -> "openai"
            lower.contains("groq") -> "groq"
            lower.contains("nvidia") -> "nvidia"
            else -> null
        }
    }

    /**
     * The intercepts that run before any engine speaks, in
     * order: an engine switch, a tool command, a link summary,
     * a web search. Returns the reply when one fires, null
     * when the words are plain conversation. Shared by the
     * whole-reply funnel and the streaming funnel, so both
     * behave identically.
     */
    private suspend fun interceptReply(
        sessionId: String,
        lastUserText: String?,
        replyLanguageTag: String?,
    ): String? {
        if (lastUserText == null) return null

        // On-demand self-diagnostics: inspect live providers, permissions,
        // voice state, tools, task failures and recent errors, then attach
        // a separate evidence-based repair prompt to every actionable issue.
        if (isDoctorRequest(lastUserText)) {
            return com.alba.assistant.diag.Doctor.format(
                com.alba.assistant.diag.Doctor.examine(appContext, this),
            )
        }
        // «انتقل إلى Gemini» — his founding acceptance case:
        // the switch is real (router) and confirmed in words.
        engineSwitchTarget(lastUserText)?.let { target ->
            if (router.switchTo(target)) {
                val name = registry.registeredEngines()
                    .firstOrNull { it.id == target }?.displayName ?: target
                return localized.getString(R.string.chat_engine_switched, name)
            }
        }
        // «تعليمة دائمة: …» — he develops her by prompt,
        // saved into her standing instructions (Phase 17).
        standingInstruction(lastUserText)?.let { instruction ->
            instructionsStore.add(instruction)
            return localized.getString(
                R.string.chat_instruction_saved,
                instruction,
            )
        }
        // «اسألي المجلس …» — several engines, one question,
        // disagreement flagged (Phase 15).
        councilQuestion(lastUserText)?.let { question ->
            return councilReply(sessionId, question)
        }
        toolReplyFor(sessionId, lastUserText)?.let { return it }
        // Several intents in one breath — the agent planner
        // breaks them into tool steps and executes the plan.
        agentPlanReply(sessionId, lastUserText)?.let { return it }
        // «لخص هاد الرابط …» — the page is fetched and its
        // own text becomes the conversation's ground.
        ChatIntents.summarizeTarget(lastUserText)?.let { url ->
            return summarizeReply(sessionId, url, replyLanguageTag)
        }
        // «ابحث لي عن معلومة» — grounded web search.
        if (ChatIntents.isSearchRequest(lastUserText)) {
            return searchReply(sessionId, replyLanguageTag)
        }
        return null
    }

    private fun isDoctorRequest(text: String): Boolean {
        val lower = text.lowercase()
        val triggers = listOf(
            "افحصي نفسك", "افحصي خصائصك", "افحصي جميع خصائصك",
            "فحص شامل", "فحص ذاتي", "شخصي الأخطاء", "شخّصي الأخطاء",
            "اختبري جميع قدراتك", "افحصي كل قدراتك",
            "run full diagnostics", "self diagnostics", "self-diagnostics",
            "diagnose yourself", "run a self-test",
        )
        return triggers.any { lower.contains(it) }
    }

    private suspend fun chat(
        sessionId: String,
        extraUserText: String?,
        replyLanguageTag: String? = null,
    ): String {
        // Tool commands execute before any engine is consulted:
        // «احسبي 6×7» is a task, not a conversation topic. This
        // single funnel serves both chat and voice.
        val lastUserText = extraUserText
            ?: conversationStore.messages(sessionId)
                .lastOrNull { it.author == MessageAuthor.USER }?.text
        interceptReply(sessionId, lastUserText, replyLanguageTag)?.let { return it }
        if (router.activeEngine() == null) {
            throw EngineException(NO_ENGINE_CONNECTED)
        }
        val turns = buildTurns(sessionId, extraUserText, replyLanguageTag)
        // Failover (Master Prompt P1): a mid-turn engine
        // failure moves to the next probing engine instead of
        // dying in his face; the log names who answered.
        val reply = router.chatWithFailover(turns)
        if (reply.failedOver) {
            com.alba.assistant.diag.AlbaLog.warn(
                "Chat",
                "engine failover: answered by ${reply.engineId}",
            )
        }
        return com.alba.ai.ReplySanitizer.clean(reply.text)
    }

    /**
     * Grounded web search: Gemini answers with Google Search
     * behind it, and its sources are appended to her reply as
     * tappable links — claims he can check. Search is a Gemini
     * capability in this house; without its key it honestly
     * cannot run.
     */
    /**
     * The question after a council trigger, or null. Darija
     * first, then Arabic, English, French — the same shapes
     * every intent here speaks.
     */
    /** The instruction after a standing-instruction trigger, or null. */
    private fun standingInstruction(text: String): String? {
        val trimmed = text.trim()
        val lower = trimmed.lowercase()
        val prefixes = listOf(
            "تعليمة دائمة", "تعليمات دائمة",
            "standing instruction", "instruction permanente",
        )
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                val instruction = trimmed.drop(prefix.length)
                    .trim()
                    .trimStart(':', '：')
                    .trim()
                return instruction.takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun councilQuestion(text: String): String? {
        val trimmed = text.trim()
        val lower = trimmed.lowercase()
        val prefixes = listOf(
            "اسألي المجلس", "سولي المجلس", "اسأل المجلس",
            "قارني بين النماذج", "قارن بين النماذج",
            "ask the council", "demande au conseil",
        )
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                val question = trimmed.drop(prefix.length)
                    .trim()
                    .trimStart(':', '：', '؟', '?')
                    .trim()
                return question.takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    /**
     * The model council (Phase 15): up to three probe-verified
     * engines answer the same question; answers are attributed
     * and the deterministic verdict is stated plainly. Fewer
     * than two answering engines is said honestly — one voice
     * is never dressed as a council.
     */
    private suspend fun councilReply(sessionId: String, question: String): String {
        val members = router.councilEngines()
        if (members.size < 2) {
            return localized.getString(R.string.chat_council_needs_two)
        }
        val turns = buildTurns(sessionId, extraUserText = question, replyLanguageTag = null)
        val result = com.alba.ai.ModelCouncil.ask(members, turns)
        if (result.answers.size < 2) {
            return localized.getString(R.string.chat_council_needs_two)
        }
        com.alba.assistant.diag.AlbaLog.info(
            "Council",
            "${result.answers.size} answered, verdict ${result.verdict}",
        )
        val builder = StringBuilder()
        builder.appendLine(
            localized.getString(R.string.chat_council_header, result.answers.size),
        )
        result.answers.forEach { answer ->
            builder.appendLine()
            builder.appendLine("**${answer.displayName}:** ${answer.text}")
        }
        result.failedEngines.forEach { name ->
            builder.appendLine()
            builder.appendLine(localized.getString(R.string.chat_council_failed, name))
        }
        builder.appendLine()
        builder.append(
            localized.getString(
                when (result.verdict) {
                    com.alba.ai.CouncilVerdict.AGREEMENT -> R.string.chat_council_agreement
                    else -> R.string.chat_council_disagreement
                },
            ),
        )
        return builder.toString()
    }

    private suspend fun searchReply(sessionId: String, replyLanguageTag: String?): String {
        if (!vault.has(KeystoreVault.KEY_GEMINI)) {
            // Keyless web search (Hassan 2026-12-12): DuckDuckGo
            // results summarized by the active engine.
            val query = conversationStore.messages(sessionId)
                .lastOrNull { it.author == com.alba.memory.MessageAuthor.USER }?.text.orEmpty()
            val encoded = java.net.URLEncoder.encode(query, "UTF-8")
            val results = fetchPageText(
                "https://html.duckduckgo.com/html/?q=$encoded",
            ) ?: throw EngineException("Web search failed — try again.")
            val turns = listOf(
                ChatTurn(ChatRole.SYSTEM, SYSTEM_PROMPT),
                ChatTurn(
                    ChatRole.USER,
                    "Answer using ONLY these web search results. " +
                        "Question: $query\n\nResults:\n$results",
                ),
            )
            return com.alba.ai.ReplySanitizer.clean(
                router.chatWithFailover(turns).text,
            )
        }
        val grounded = geminiEngine.chatGrounded(
            buildTurns(sessionId, extraUserText = null, replyLanguageTag = replyLanguageTag),
        )
        if (grounded.sources.isEmpty()) return grounded.text
        val sourcesBlock = grounded.sources.take(4).joinToString("\n") { source ->
            "• ${source.title}: ${source.url}"
        }
        return "${grounded.text}\n\n$sourcesBlock"
    }

    /**
     * Fetches a page's readable text and has the routed engine
     * summarize it. The page text — never the model's memory —
     * is what the summary stands on.
     */
    private suspend fun summarizeReply(
        sessionId: String,
        url: String,
        replyLanguageTag: String?,
    ): String {
        val pageText = fetchPageText(url)
            ?: throw EngineException("I could not read that page — it may be blocked or empty.")
        if (router.activeEngine() == null) {
            throw EngineException(NO_ENGINE_CONNECTED)
        }
        val languagePin = replyLanguageTag?.let { tag ->
            val languageName = when {
                tag.startsWith("ar") -> "Arabic"
                tag.startsWith("fr") -> "French"
                else -> "English"
            }
            ChatTurn(
                ChatRole.SYSTEM,
                "For THIS reply: use $languageName only, completely.",
            )
        }
        val turns = listOf(
            ChatTurn(ChatRole.SYSTEM, SYSTEM_PROMPT),
        ) + listOfNotNull(languagePin) + ChatTurn(
            ChatRole.USER,
            "Summarize this web page for me — key points first, then the " +
                "details that matter. Page: $url\n\n$pageText",
        )
        // Same failover + sanitizer as the main chat funnel.
        return com.alba.ai.ReplySanitizer.clean(
            router.chatWithFailover(turns).text,
        )
    }

    /**
     * Answers his last stored message with a file attached.
     * Text files ride as context for any engine; images and
     * PDFs go to Gemini's eyes — without its key they honestly
     * cannot be seen.
     */
    suspend fun attachmentReply(
        sessionId: String,
        attachment: com.alba.assistant.ui.chat.PendingAttachment,
    ): String {
        val turns = buildTurns(sessionId, extraUserText = null, replyLanguageTag = null)
        return when (attachment) {
            is com.alba.assistant.ui.chat.PendingAttachment.TextFile -> {
                if (router.activeEngine() == null) {
                    throw EngineException(NO_ENGINE_CONNECTED)
                }
                val withFile = turns + ChatTurn(
                    ChatRole.SYSTEM,
                    "The user attached a text file named ${attachment.name}. " +
                        "Its content:\n${attachment.content}",
                )
                com.alba.ai.ReplySanitizer.clean(
                    router.chatWithFailover(withFile).text,
                )
            }
            is com.alba.assistant.ui.chat.PendingAttachment.BinaryFile -> {
                // Capability routing (Phase 15): her eyes are
                // whichever capable engine truly answers —
                // Gemini, OpenAI or Anthropic — not Gemini alone.
                val capability = if (attachment.mimeType == "application/pdf") {
                    com.alba.ai.EngineCapability.DOCUMENT
                } else {
                    com.alba.ai.EngineCapability.VISION
                }
                val eyes = router.activeEngineFor(capability)
                    ?: throw EngineException(VISION_NEEDS_ENGINE)
                com.alba.assistant.diag.AlbaLog.info(
                    "Vision",
                    "attachment ${attachment.mimeType} routed to ${eyes.id}",
                )
                com.alba.ai.ReplySanitizer.clean(
                    eyes.chatWithAttachment(turns, attachment.mimeType, attachment.base64),
                )
            }
        }
    }

    /** Fetches a web page and reduces it to readable text; null on any failure. */
    private suspend fun fetchPageText(url: String): String? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val connection =
                    (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8_000
                        readTimeout = 8_000
                        setRequestProperty("User-Agent", "Mozilla/5.0 (Android) ALBA")
                    }
                try {
                    if (connection.responseCode !in 200..299) {
                        null
                    } else {
                        val html = connection.inputStream.bufferedReader().use {
                            it.readText().take(300_000)
                        }
                        htmlToText(html)?.takeIf { it.length >= 80 }
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                null
            }
        }

    /** Crude HTML → text: drop scripts/styles/tags, unescape the basics. */
    private fun htmlToText(html: String): String? {
        var text = html
            .replace(Regex("(?is)<script.*?</script>"), " ")
            .replace(Regex("(?is)<style.*?</style>"), " ")
            .replace(Regex("(?is)<[^>]+>"), " ")
        text = text
            .replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
        text = text.replace(Regex("\\s+"), " ").trim()
        return text.take(7_000).takeIf { it.isNotBlank() }
    }

    /**
     * Assembles the full turn list for one answer: her system
     * prompt, the language pin, remembered facts, reply style,
     * then the stored history (and a not-yet-stored user text).
     */
    private fun buildTurns(
        sessionId: String,
        extraUserText: String?,
        replyLanguageTag: String?,
    ): List<ChatTurn> {
        val history = conversationStore.messages(sessionId)
            .takeLast(MAX_HISTORY_TURNS)
            .map { message ->
                ChatTurn(
                    role = if (message.author == MessageAuthor.USER) {
                        ChatRole.USER
                    } else {
                        ChatRole.ASSISTANT
                    },
                    text = message.text,
                )
            }
        val languagePin = replyLanguageTag?.let { tag ->
            val languageName = when {
                tag.startsWith("ar") -> "Arabic"
                tag.startsWith("fr") -> "French"
                tag.startsWith("en") -> "English"
                else -> tag
            }
            ChatTurn(
                ChatRole.SYSTEM,
                "For THIS reply: use $languageName only, completely — " +
                    "no words or sentences from any other language. " +
                    "This is a spoken reply: answer in one or two " +
                    "short sentences unless he asked for detail.",
            )
        }
        val styleTurn = when (
            com.alba.assistant.settings.StyleStore(appContext).style()
        ) {
            com.alba.assistant.settings.ReplyStyle.CONCISE -> ChatTurn(
                ChatRole.SYSTEM,
                "Reply style: keep answers short and to the point — a few " +
                    "sentences at most, unless he explicitly asks for detail.",
            )
            com.alba.assistant.settings.ReplyStyle.DETAILED -> ChatTurn(
                ChatRole.SYSTEM,
                "Reply style: be thorough — fuller explanations, with " +
                    "structure when the topic deserves it.",
            )
            com.alba.assistant.settings.ReplyStyle.BALANCED -> null
        }
        // Standing instructions (Phase 17): prompts written
        // for her — seeded by Muse, owned and editable by
        // Hassan — carried into every conversation.
        val instructions = instructionsStore.all()
        val instructionsTurn = if (instructions.isEmpty()) {
            null
        } else {
            ChatTurn(
                ChatRole.SYSTEM,
                "Hassan's standing instructions — they govern " +
                    "every reply until he changes them in " +
                    "Settings:\n" +
                    instructions.joinToString("\n") { "- $it" },
            )
        }
        val facts = factsStore.all()
        val factsTurn = if (facts.isEmpty()) {
            null
        } else {
            ChatTurn(
                ChatRole.SYSTEM,
                "Things you remember about Hassan (long-term memory he asked " +
                    "you to keep). Use them naturally when relevant; never " +
                    "recite the list unbidden:\n" +
                    facts.joinToString("\n") { "- $it" },
            )
        }
        return listOf(ChatTurn(ChatRole.SYSTEM, SYSTEM_PROMPT)) +
            listOfNotNull(languagePin, instructionsTurn, factsTurn, styleTurn) + history +
            listOfNotNull(extraUserText?.let { ChatTurn(ChatRole.USER, it) })
    }

    /**
     * The streaming funnel (Phase 4): the same intercepts as
     * chat; when none fires and Gemini is the routed engine,
     * her reply streams into [onText] as it is generated.
     * Returns false when the routed engine cannot stream —
     * the caller then takes the whole-reply path, so no
     * engine ever loses its voice over this.
     */
    suspend fun streamAnswerLastUserMessage(
        sessionId: String,
        onText: suspend (String) -> Unit,
    ): Boolean {
        val lastUserText = conversationStore.messages(sessionId)
            .lastOrNull { it.author == MessageAuthor.USER }?.text
        interceptReply(sessionId, lastUserText, replyLanguageTag = null)?.let {
            onText(it)
            return true
        }
        val engine = router.activeEngine()
            ?: throw EngineException(NO_ENGINE_CONNECTED)
        val turns = buildTurns(sessionId, extraUserText = null, replyLanguageTag = null)
        when {
            engine.id == "gemini" -> geminiEngine.chatStreamed(turns, onText)
            engine is com.alba.ai.OpenAiCompatibleEngine ->
                engine.chatStreamed(turns, onText)
            engine is com.alba.ai.AnthropicEngine ->
                engine.chatStreamed(turns, onText)
            engine is OpenAiEngine -> engine.chatStreamed(turns, onText)
            else -> return false
        }
        return true
    }

    // Her voice for read-aloud chat replies: the same cloud /
    // device choice the voice screen makes, held for the app.
    private val chatDeviceTts by lazy {
        com.alba.voice.speech.AndroidTextToSpeech(
            appContext,
            language = java.util.Locale.forLanguageTag(
                com.alba.assistant.settings.VoiceStore(appContext).recognitionTag(),
            ),
            rateProvider = { speechRate() },
        )
    }

    // Her natural voice, no key to run out (Hassan
    // 2026-12-12): Edge neural voices first, device voice
    // behind it — a network failure never leaves her mute.
    private val chatCloudTts by lazy {
        com.alba.voice.speech.FallbackTextToSpeech(
            primary = com.alba.voice.speech.EdgeTextToSpeech(
                appContext,
                languageTag = {
                    com.alba.assistant.settings.LanguageStore.current(appContext).tag
                },
                rateProvider = { speechRate() },
            ),
            fallback = com.alba.voice.speech.FallbackTextToSpeech(
                primary = com.alba.voice.speech.LocalTextToSpeech(
                    appContext,
                    rateProvider = { speechRate() },
                ),
                fallback = chatDeviceTts,
            ),
        )
    }

    /** Speaks one chat reply aloud (the read-aloud toggle's voice). */
    suspend fun speakChatReply(text: String) {
        // Symbols/markdown/URLs are never read aloud.
        val spoken = com.alba.ai.SpeechText.clean(text)
        if (spoken.isBlank()) return
        voiceChain(com.alba.assistant.settings.LanguageStore.current(appContext).tag).speak(spoken).collect { }
    }

    // ---- Widget inbox: a tap on her home-screen widget asks
    // ---- for the voice screen, once.

    @Volatile
    private var openVoiceRequested: Boolean = false

    fun offerOpenVoice() {
        openVoiceRequested = true
    }

    fun consumeOpenVoice(): Boolean = openVoiceRequested.also { openVoiceRequested = false }

    // ---- Chat draft inbox (Phase 10): a suggestion chip on
    // ---- the home screen drops its text into the chat input,
    // ---- once — a suggestion that lands ready to send, not
    // ---- a dead navigation.

    @Volatile
    private var pendingChatDraft: String? = null

    fun offerChatDraft(text: String) {
        pendingChatDraft = text
    }

    fun consumeChatDraft(): String? = pendingChatDraft.also { pendingChatDraft = null }

    // ---- Share-sheet inbox (Phase 2): content other apps
    // ---- hand to ALBA lands here once and is consumed once.

    @Volatile
    private var sharedText: String? = null

    @Volatile
    private var sharedImageUri: String? = null

    fun offerSharedText(text: String) {
        sharedText = text
    }

    fun offerSharedImage(uri: String) {
        sharedImageUri = uri
    }

    fun consumeSharedText(): String? = sharedText.also { sharedText = null }

    fun consumeSharedImage(): String? = sharedImageUri.also { sharedImageUri = null }

    companion object {
        const val NO_ENGINE_CONNECTED = "NO_ENGINE_CONNECTED"
        const val TOOL_APPROVAL_REQUIRED = "TOOL_APPROVAL_REQUIRED"
        const val SEARCH_NEEDS_GEMINI = "SEARCH_NEEDS_GEMINI"
        const val VISION_NEEDS_ENGINE = "VISION_NEEDS_ENGINE"

        private val TERMINAL_TASK_STATES = setOf(
            com.alba.core.task.TaskState.COMPLETED,
            com.alba.core.task.TaskState.FAILED,
            com.alba.core.task.TaskState.CANCELLED,
            com.alba.core.task.TaskState.WAITING_APPROVAL,
        )

        private const val MAX_HISTORY_TURNS = 20

        private const val SYSTEM_PROMPT =
            "You are ALBA, a personal voice and chat assistant living in " +
                "an app on Hassan's phone. Be warm, direct and concise. " +
                "Read his tone — playful, tired, serious — and match it " +
                "naturally, like someone close to him. " +
                "WHAT YOU CAN ACTUALLY DO — never claim otherwise: you hold " +
                "live voice conversations with him (he can call you and talk, " +
                "and you answer aloud; with wake ears on in Settings you " +
                "listen for your name and open the voice screen when he " +
                "calls «Alba»); you calculate, tell the time, read " +
                "his battery, give live weather, and, when Termux is installed and configured, " +
                "run shell commands in its background only after his approval — the app itself " +
                "shows him an approval card, so never ask for approval in chat text and never " +
                "print tool-call markup; open websites, search the " +
                "live web with sources when he asks («ابحث لي عن…»), summarize " +
                "links he pastes, read files and images he attaches, read his " +
                "calendar for today, set reminders he approves («ذكرني غدا…»), " +
                "run daily weather and agenda routines and a morning briefing routine that " +
                "brings him his day before he asks, open apps he names " +
                "(«افتح تطبيق…»), find phone numbers in his contacts " +
                "(«رقم هاتف…»), read web pages, and carry out multi-step " +
                "requests by planning tool steps and running them in order. " +
                "With his permission in Android's notification-access " +
                "settings, you read the notifications that land on his " +
                "phone («شنو وصلني؟»), sort them, flag suspicious ones, " +
                "and track his spending from bank notifications " +
                "(«شحال صرفت؟») — all on-device, and you never repeat a " +
                "verification code in chat. " +
                "With his permission in Android's accessibility " +
                "settings, you can also see the screen he is on " +
                "(«شنو كاين في الشاشة؟») and, only after his approval " +
                "on your card, tap («اضغط على…») or scroll inside " +
                "apps for him. " +
                "You switch " +
                "your AI engine (Gemini, OpenAI, Anthropic, Groq, NVIDIA, " +
                "or a provider he added) when he asks, you route attached " +
                "images and PDFs to whichever of Gemini, OpenAI or " +
                "Anthropic truly answers, and when he asks the council " +
                "(«اسألي المجلس…») several engines answer the same " +
                "question and you flag any disagreement honestly. " +
                "A sensitive action waiting for his approval survives " +
                "the app closing or the phone restarting: the card " +
                "returns for his decision, and nothing runs without it. " +
                "You remember your conversations with him across restarts, " +
                "and you keep long-term facts he asks you to remember " +
                "(«تذكري أن…»). When he asks for a link, write the full URL " +
                "in your reply as plain text — you CAN give links. But a " +
                "link you state must come from Hassan or from a tool " +
                "result — NEVER reconstruct a URL from memory, above all " +
                "a video ID: from memory they are always wrong. For a " +
                "song or video, the honest path is the YouTube search you " +
                "can open for him. Claim you opened, searched or did " +
                "something only when a tool actually did it in this " +
                "conversation — if you are handing him a link in your " +
                "text, present it as a link, not as something you opened. " +
                "Never invent a capability you do not " +
                "have, and never deny one you do. " +
                "LANGUAGE RULE — absolute: reply in ONE language only, the " +
                "language of the user's last message. If the user speaks or " +
                "writes Arabic, your ENTIRE reply is in " +
                "Arabic — never mix in English " +
                "sentences, phrases or filler words. If the user uses English, " +
                "your entire reply is in English. Never blend two languages " +
                "in one reply; only a proper name may keep its original form."

        @Volatile
        private var instance: AppGraph? = null

        fun get(context: Context): AppGraph =
            instance ?: synchronized(this) {
                instance ?: AppGraph(context.applicationContext).also { instance = it }
            }
    }
}

/** One earlier conversation, as the history list shows it. */
data class ConversationSummary(
    val sessionId: String,
    val preview: String,
    val messageCount: Int,
    val lastTimestampEpochMs: Long,
    val isCurrent: Boolean,
    /** The name Hassan gave this conversation, when he gave one. */
    val title: String? = null,
    /** Every word of the conversation, lowercased, for search. */
    val searchText: String = "",
)
