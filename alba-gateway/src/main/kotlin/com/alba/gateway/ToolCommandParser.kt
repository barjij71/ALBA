package com.alba.gateway

/** A tool invocation recognized in plain user words. */
data class ToolCall(
    val toolId: String,
    val arguments: Map<String, String>,
)

/**
 * Deterministic recognition of tool intents in what the user
 * actually says — Darija first, then Arabic, English, French.
 * No model involved: a command either matches a known shape
 * exactly or falls through to conversation. This is what makes
 * «احسبي 6×7» EXECUTE instead of being chatted about.
 */
object ToolCommandParser {

    private val batteryWords = listOf(
        "بطارية", "البطارية", "battery", "batterie", "شحن الهاتف",
    )

    private val timeWords = listOf(
        "كم الساعة", "الساعة كم", "قداش الوقت", "الوقت دابا",
        "what time", "quelle heure",
    )

    private val calcPrefixes = listOf(
        "احسبي", "احسب", "حساب", "calculate", "calc", "calcule", "compute",
    )

    private val openPrefixes = listOf(
        "افتحي", "افتح", "open", "ouvre",
    )

    private val knownSites = mapOf(
        "فيسبوك" to "facebook.com", "facebook" to "facebook.com",
        "يوتيوب" to "youtube.com", "youtube" to "youtube.com",
        "غوغل" to "google.com", "جوجل" to "google.com", "google" to "google.com",
        "انستغرام" to "instagram.com", "instagram" to "instagram.com",
        "تيك توك" to "tiktok.com", "tiktok" to "tiktok.com",
        "تويتر" to "twitter.com", "twitter" to "twitter.com",
        "واتساب" to "web.whatsapp.com", "whatsapp" to "web.whatsapp.com",
        "جيميل" to "mail.google.com", "gmail" to "mail.google.com",
        "غيتهاب" to "github.com", "github" to "github.com",
        "ويكيبيديا" to "wikipedia.org", "wikipedia" to "wikipedia.org",
    )

    fun parse(rawText: String, nowEpochMs: Long = System.currentTimeMillis()): ToolCall? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        val lower = text.lowercase()

        // Explicit shell requests take precedence over keyword tools:
        // the command itself may mention words like "battery" or "time".
        parseTermuxCommand(text, lower)?.let { return it }

        if (batteryWords.any { lower.contains(it) }) {
            return ToolCall(TOOL_BATTERY, emptyMap())
        }
        if (timeWords.any { lower.contains(it) }) {
            return ToolCall(TOOL_TIME, emptyMap())
        }

        parseAppCommand(text, lower)?.let { return it }

        for (prefix in openPrefixes) {
            if (lower.startsWith(prefix)) {
                val target = text.substring(prefix.length).trim().trimEnd('.', '!', '؟', '?')
                val domain = knownSites[target.lowercase()] ?: domainOf(target)
                if (domain != null) {
                    val url = "https://$domain"
                    return ToolCall(TOOL_OPEN_URL, mapOf("url" to url, "detail" to "Open $url"))
                }
            }
        }

        // Her ear on the shade (Phase 12): what landed, and
        // what he spent — both read from her local record.
        if (isNotificationsCommand(lower)) {
            return ToolCall(TOOL_NOTIFICATIONS, emptyMap())
        }
        if (isExpensesCommand(lower)) {
            return ToolCall(TOOL_EXPENSES, emptyMap())
        }
        // Her hands inside apps (Phase 13): read the screen,
        // tap by name, scroll — acting stays approval-gated.
        if (isScreenReadCommand(lower)) {
            return ToolCall(TOOL_SCREEN_READ, emptyMap())
        }
        parseScreenScroll(lower)?.let { return it }
        parseScreenTap(text, lower)?.let { return it }
        parseYouTubeSearch(text, lower)?.let { return it }
        parseRememberCommand(text, lower)?.let { return it }
        if (isRecallCommand(lower)) {
            // «شنو كتذكري على نجوى؟» searches memory (P3);
            // a bare recall lists everything.
            val query = recallQuery(text, lower)
            return ToolCall(
                TOOL_RECALL,
                if (query.isEmpty()) emptyMap() else mapOf("query" to query),
            )
        }
        // Time commands come before weather on purpose: a
        // reminder ABOUT the weather («ذكرني غدا بالطقس») is a
        // reminder, not a forecast request.
        parseRoutineCommand(lower)?.let { return it }
        parseReminderCommand(text, lower, nowEpochMs)?.let { return it }
        if (isAgendaCommand(lower)) {
            return ToolCall(TOOL_AGENDA, emptyMap())
        }
        parseWeatherCommand(text, lower)?.let { return it }

        parseContactCommand(text, lower)?.let { return it }

        for (prefix in calcPrefixes) {
            if (lower.startsWith(prefix)) {
                val rest = text.substring(prefix.length).trim().trimStart(':', '：')
                return normalizeExpression(rest)?.let {
                    ToolCall(TOOL_CALCULATOR, mapOf("expression" to it))
                }
            }
        }
        return normalizeExpression(text)?.let {
            ToolCall(TOOL_CALCULATOR, mapOf("expression" to it))
        }
    }

    /**
     * Explicit terminal requests only. A bare mention of Termux is
     * conversation; the command is extracted only after an execution verb.
     */
    private fun parseTermuxCommand(text: String, lower: String): ToolCall? {
        val prefixes = listOf(
            "نفذ في تيرمكس:", "نفذ في ترمكس:", "شغل في تيرمكس:",
            "شغلي في تيرمكس:", "نفذ في termux:", "شغل في termux:",
            "run in termux:", "execute in termux:", "termux run:",
            "run in termux ", "execute in termux ",
        )
        val prefix = prefixes.firstOrNull { lower.startsWith(it) } ?: return null
        val command = text.substring(prefix.length).trim()
        if (command.isBlank() || command.length > 8_000) return null
        return ToolCall(
            TOOL_TERMUX_RUN,
            mapOf(
                "command" to command,
                "workdir" to "~/",
                "detail" to "Run this command in Termux after approval:\n$command",
            ),
        )
    }

    private val notificationPhrases = listOf(
        "شنو وصلني", "شنو وصل", "الإشعارات", "الاشعارات",
        "آخر الإشعارات", "what did i miss", "my notifications",
        "recent notifications", "mes notifications",
        "quoi de neuf",
    )

    private fun isNotificationsCommand(lower: String): Boolean =
        notificationPhrases.any { lower.contains(it) }

    private val expensePhrases = listOf(
        "شحال صرفت", "كم صرفت", "مصاريفي", "مصروفاتي",
        "how much did i spend", "my expenses", "mes dépenses",
        "combien j'ai dépensé",
    )

    private fun isScreenReadCommand(lower: String): Boolean =
        listOf(
            "شنو كاين في الشاشة", "شنو في الشاشة", "اش كاين في الشاشة",
            "اقرأ الشاشة", "اقراي الشاشة", "شاشتي", "الشاشة شنو فيها",
            "what's on my screen", "what is on my screen",
            "what's on the screen", "what is on the screen",
            "read my screen", "read the screen",
            "lis mon écran", "lis l'écran", "sur mon écran",
            "qu'est-ce qu'il y a sur l'écran",
        ).any { lower.contains(it) }

    private fun parseScreenScroll(lower: String): ToolCall? {
        val down = listOf(
            "مرر لتحت", "مرري لتحت", "نزل لتحت", "هبط لتحت",
            "scroll down", "fais défiler vers le bas", "défile vers le bas",
        ).any { lower.contains(it) }
        val up = listOf(
            "مرر لفوق", "مرري لفوق", "طلع لفوق", "رجع لفوق",
            "scroll up", "fais défiler vers le haut", "défile vers le haut",
        ).any { lower.contains(it) }
        if (!down && !up) return null
        val direction = if (down) "down" else "up"
        return ToolCall(
            TOOL_SCREEN_SCROLL,
            mapOf("direction" to direction, "detail" to "Scroll $direction on screen"),
        )
    }

    private fun parseScreenTap(text: String, lower: String): ToolCall? {
        val prefixes = listOf(
            "اضغطي على ", "اضغط على ", "كليكي على ", "انقر على ",
            "tap on ", "tap ", "click on ", "click ", "press ",
            "appuie sur ", "clique sur ",
        )
        for (prefix in prefixes) {
            if (lower.startsWith(prefix)) {
                val target = text.substring(prefix.length)
                    .trim().trimEnd('.', '!', '؟', '?')
                if (target.isNotEmpty() && target.length <= 60) {
                    return ToolCall(
                        TOOL_SCREEN_TAP,
                        mapOf(
                            "target" to target,
                            "detail" to "Tap on screen: $target",
                        ),
                    )
                }
            }
        }
        return null
    }

    private fun isExpensesCommand(lower: String): Boolean =
        expensePhrases.any { lower.contains(it) }

    private val appPrefixes = listOf(
        "افتح تطبيق", "افتحي تطبيق", "شغل تطبيق", "شغّل تطبيق",
        "open app", "launch app", "ouvre l'application", "ouvrir l'application",
    )

    private val appMarkerWords = listOf("تطبيق", "app", "application")

    /**
     * «افتح تطبيق واتساب» / "open app Spotify" — launching an
     * installed app. An explicit app marker is required: a
     * bare «افتح» followed by a non-site word stays
     * conversation («افتح الباب» opens nothing).
     */
    private fun parseAppCommand(text: String, lower: String): ToolCall? {
        for (prefix in appPrefixes) {
            if (lower.startsWith(prefix)) {
                val name = text.substring(prefix.length).trim()
                    .trimEnd('.', '!', '؟', '?')
                if (name.length >= 2) {
                    return ToolCall(TOOL_OPEN_APP, mapOf("name" to name))
                }
                return null
            }
        }
        for (prefix in openPrefixes) {
            if (lower.startsWith(prefix)) {
                val target = text.substring(prefix.length).trim()
                for (marker in appMarkerWords) {
                    if (target.lowercase().startsWith(marker)) {
                        val name = target.substring(marker.length).trim()
                            .trimEnd('.', '!', '؟', '?')
                        if (name.length >= 2) {
                            return ToolCall(TOOL_OPEN_APP, mapOf("name" to name))
                        }
                    }
                }
            }
        }
        return null
    }

    private val contactPrefixes = listOf(
        "ابحث عن رقم", "رقم هاتف", "رقم", "phone number of", "number of", "numéro de",
    )

    /**
     * «رقم هاتف نجوى» / "phone number of Mom" — a contacts
     * lookup. A remainder that is only digits is a number,
     * not a name, and stays conversation.
     */
    private fun parseContactCommand(text: String, lower: String): ToolCall? {
        for (prefix in contactPrefixes) {
            if (lower.startsWith(prefix)) {
                val query = text.substring(prefix.length).trim()
                    .trimEnd('.', '!', '؟', '?')
                if (query.length >= 2 && query.any { it.isLetter() }) {
                    return ToolCall(TOOL_CONTACTS, mapOf("query" to query))
                }
                return null
            }
        }
        return null
    }

    /**
     * A string is an expression when — after translating Arabic
     * digits and ×/÷ signs — it holds only arithmetic characters
     * with at least one digit and one operator. Anything else is
     * conversation, not a command.
     */
    private fun normalizeExpression(raw: String): String? {
        val translated = buildString {
            for (ch in raw) {
                append(
                    when (ch) {
                        '×', '✕', 'x', 'X' -> '*'
                        '÷' -> '/'
                        '،' -> '.'
                        in '٠'..'٩' -> ('0' + (ch - '٠'))
                        in '۰'..'۹' -> ('0' + (ch - '۰'))
                        else -> ch
                    },
                )
            }
        }.replace(" ", "")
        if (translated.isEmpty()) return null
        // An ISO date is a date, not a subtraction.
        if (translated.matches(Regex("""\d{4}-\d{1,2}-\d{1,2}"""))) return null
        if (!translated.all { it.isDigit() || it in "+-*/%()." }) return null
        if (translated.none { it.isDigit() }) return null
        if (translated.none { it in "+-*/%" }) return null
        return translated
    }

    /**
     * A target the user named after «افتحي»: a full domain as
     * typed, or one Latin word that names a site ("spotify" →
     * spotify.com). An unknown Arabic word is NOT a site —
     * «افتح الباب» is conversation, not a command.
     */
    private fun domainOf(target: String): String? {
        val candidate = target.lowercase()
        if (candidate.isEmpty() || candidate.contains(' ')) return null
        if (candidate.contains('.')) {
            return candidate.takeIf { it.all { c -> c.isLetterOrDigit() || c in ".-" } }
        }
        return if (candidate.all { it in 'a'..'z' || it.isDigit() || it == '-' }) {
            "$candidate.com"
        } else {
            null
        }
    }

    /**
     * «شغلي الموعود في يوتيوب» / "search youtube for lofi" —
     * opens the YouTube RESULTS page for his words. This is
     * her honest path to a song or video: a search URL is
     * built from his query, never a video link recalled from
     * memory (those are always wrong — she served him a
     * famous rickroll ID for «الموعود», 2026-12-08).
     */
    private fun parseYouTubeSearch(text: String, lower: String): ToolCall? {
        val mentionsYouTube = lower.contains("يوتيوب") || lower.contains("اليوتيوب") ||
            lower.contains("youtube")
        if (!mentionsYouTube) return null
        val verbs = listOf(
            "ابحث", "شغلي", "شغل", "قلب", "search", "play", "cherche", "joue",
        )
        if (verbs.none { lower.contains(it) }) return null
        var query = text
        val strips = listOf(
            "ابحث في يوتيوب عن", "ابحث في اليوتيوب عن", "ابحث على يوتيوب عن",
            "ابحث في يوتوب عن", "ابحث عن", "ابحث",
            "search youtube for", "search on youtube for",
            "play on youtube", "play", "search", "cherche",
            "شغلي", "شغل", "قلب على", "قلب",
            "في يوتيوب", "في اليوتيوب", "على يوتيوب", "على اليوتيوب",
            "youtube", "يوتيوب", "اليوتيوب",
            "عن", "في", "على",
        )
        for (strip in strips) {
            query = query.replace(strip, " ", ignoreCase = true)
        }
        query = query.replace(Regex("\\s+"), " ").trim().trim('?', '؟', '.', '!', '،', ',')
        if (query.length < 2) return null
        val url = "https://www.youtube.com/results?search_query=" +
            java.net.URLEncoder.encode(query, "UTF-8")
        return ToolCall(
            TOOL_OPEN_URL,
            mapOf("url" to url, "detail" to "Search YouTube for $query"),
        )
    }

    /**
     * «تذكري أن عيد ميلادي في مارس» / "remember that my
     * birthday is in March" — a fact for her long-term memory.
     * Careful shapes only: «تذكرت…» (a statement about the
     * past) must NOT match, so the bare verb alone never fires.
     */
    private fun parseRememberCommand(text: String, lower: String): ToolCall? {
        val prefixes = listOf(
            "تذكري أن", "تذكري ان", "تذكري", "تذكر أن", "تذكر ان",
            "احفظي عندك", "احفظي",
            "remember that", "remember",
            "souviens-toi que", "souviens toi que",
        )
        val prefix = prefixes.firstOrNull { lower.startsWith(it) } ?: return null
        val fact = text.substring(prefix.length).trim()
            .removePrefix("أن").removePrefix("ان").removePrefix(":").trim()
        if (fact.length < 3) return null
        return ToolCall(TOOL_REMEMBER, mapOf("fact" to fact))
    }

    /** «شنو كتذكري عليا؟» — asking her what she remembers. */
    private fun isRecallCommand(lower: String): Boolean {
        val hints = listOf(
            "شنو كتذكري", "شنو كتذكر", "ماذا تذكر", "ما الذي تذكر",
            "شنو كتعرفي عليا", "شنو عارفة عليا", "what do you remember",
            "que sais-tu de moi", "qu'est-ce que tu retiens",
        )
        return hints.any { lower.contains(it) }
    }

    /** The topic after «على / عن / about» in a recall command. */
    private fun recallQuery(text: String, lower: String): String {
        val markers = listOf(" على ", " عن ", " about ", " sur ")
        for (marker in markers) {
            val at = lower.indexOf(marker)
            if (at >= 0) {
                return text.drop(at + marker.length)
                    .trim()
                    .trimEnd('؟', '?', '.', ' ')
                    .take(60)
            }
        }
        return ""
    }

    /**
     * «الطقس في فاس» / «شنو الطقس اليوم» / "weather in Paris"
     * — the city is whatever follows the keyword and a
     * connector (في / in / à); no city means her default.
     * Bare «الجو» is deliberately NOT a keyword: it would fire
     * on «الجواب» and half of everyday Arabic.
     */
    private fun parseWeatherCommand(text: String, lower: String): ToolCall? {
        val keywords = listOf(
            "حالة الطقس", "شنو الطقس", "كيف الجو", "الطقس",
            "weather", "météo", "meteo",
        )
        val keyword = keywords.firstOrNull { lower.contains(it) } ?: return null
        var after = text.substring(lower.indexOf(keyword) + keyword.length).trim()
        for (connector in listOf("في", "in", "à", "a")) {
            if (after.startsWith(connector)) {
                after = after.substring(connector.length).trim()
                break
            }
        }
        after = after.trim('?', '؟', '.', ' ')
        // «الطقس اليوم» names a time, not a city — without a
        // real city the tool uses its default place.
        val notCities = setOf(
            "اليوم", "غدا", "غداً", "الآن", "دابا",
            "today", "tomorrow", "now", "aujourd'hui", "demain",
        )
        val args = if (
            after.length in 2..40 && after.none { it.isDigit() } &&
            after.lowercase() !in notCities
        ) {
            mapOf("city" to after)
        } else {
            emptyMap()
        }
        return ToolCall(TOOL_WEATHER, args)
    }

    /** «شنو عندي اليوم؟» — today's calendar, read-only. */
    private fun isAgendaCommand(lower: String): Boolean {
        val hints = listOf(
            "شنو عندي", "اشنو عندي", "مواعيدي", "مواعيد اليوم",
            "my agenda", "what do i have today", "what's on today",
            "mon agenda", "mes rendez-vous",
        )
        return hints.any { lower.contains(it) }
    }

    /**
     * «ذكرني غدا على 9 بـ…» / "remind me tomorrow at 9 to …" —
     * a calendar reminder. Day and time are parsed from his
     * words (defaults: tomorrow/today at 09:00, or in an hour
     * when he says today without a time); the title is what
     * remains. No title, no command — it falls to conversation.
     * The tool is SENSITIVE: the approval card shows title and
     * moment before anything touches his calendar.
     */
    private fun parseReminderCommand(
        text: String,
        lower: String,
        nowEpochMs: Long,
    ): ToolCall? {
        val triggers = listOf(
            "ذكريني", "ذكّرني", "ذكرني", "فكرني",
            "remind me", "rappelle-moi", "rappelle moi",
        )
        val trigger = triggers.firstOrNull { lower.contains(it) } ?: return null

        var dayOffset = 0
        when {
            lower.contains("بعد غد") || lower.contains("après-demain") ||
                lower.contains("apres-demain") -> dayOffset = 2
            lower.contains("غدا") || lower.contains("غداً") || lower.contains("غدًا") ||
                lower.contains("غدوة") || lower.contains("tomorrow") ||
                lower.contains("demain") -> dayOffset = 1
        }

        val zone = java.time.ZoneId.systemDefault()
        val now = java.time.Instant.ofEpochMilli(nowEpochMs).atZone(zone)
        val hm = parseClock(lower)
        val target = if (hm != null) {
            now.toLocalDate().plusDays(dayOffset.toLong()).atTime(hm.first, hm.second)
        } else if (dayOffset > 0) {
            now.toLocalDate().plusDays(dayOffset.toLong()).atTime(9, 0)
        } else {
            now.toLocalDateTime().plusHours(1).withMinute(0).withSecond(0).withNano(0)
        }
        val atMs = target.atZone(zone).toInstant().toEpochMilli()

        var title = text
        title = title.replace(trigger, " ", ignoreCase = true)
        val strips = listOf(
            "بعد غد", "غداً", "غدًا", "غدا", "غدوة", "اليوم",
            "tomorrow", "demain", "après-demain", "apres-demain", "today",
            "فالصباح", "في الصباح", "فالعشية", "في المساء", "فالليل", "في الليل",
            "بـ", "أن", "ان",
        )
        for (strip in strips) {
            title = title.replace(strip, " ", ignoreCase = true)
        }
        title = title.replace(Regex("""(على|الساعة|at|à)\s*\d{1,2}([:.]\d{2})?"""), " ")
        title = title.replace(Regex("""\d{1,2}[:.]\d{2}"""), " ")
        title = title.replace(Regex("\\s+"), " ").trim()
            .trim(' ', '.', '!', '؟', '?', '،', ',', ':', '؛')
            .removePrefix("ب").removePrefix("to ").trim()
        if (title.length < 2) return null

        val whenLabel = target.format(
            java.time.format.DateTimeFormatter.ofPattern("EEE d MMM HH:mm", java.util.Locale.ENGLISH),
        )
        return ToolCall(
            TOOL_REMINDER,
            mapOf(
                "title" to title,
                "atEpochMs" to atMs.toString(),
                "detail" to "Reminder: $title — $whenLabel",
            ),
        )
    }

    /**
     * «قولي لي الطقس كل صباح» / "weather every morning at 8" —
     * a standing daily routine, not a one-off forecast. The
     * hour defaults to 08:00. SENSITIVE: scheduling persistent
     * work parks at his approval card.
     */
    private fun parseRoutineCommand(lower: String): ToolCall? {
        val recurring = listOf("كل صباح", "كل يوم", "every morning", "every day", "chaque matin")
        if (recurring.none { lower.contains(it) }) return null
        val hour = parseClock(lower)?.first ?: 8
        val agendaWords = listOf("أجندتي", "اجندتي", "أجندة", "agenda", "مواعيدي")
        if (agendaWords.any { lower.contains(it) }) {
            return ToolCall(
                TOOL_ROUTINE_AGENDA,
                mapOf(
                    "hour" to hour.toString(),
                    "detail" to "Daily agenda routine — every day at " +
                        hour.toString().padStart(2, '0') + ":00",
                ),
            )
        }
        // The morning briefing (Phase 11) is checked before
        // weather: «ملخص الطقس كل صباح» asks for the composed
        // briefing, not the bare forecast routine.
        val briefingWords = listOf("ملخص", "إيجاز", "briefing", "résumé", "resume")
        if (briefingWords.any { lower.contains(it) }) {
            return ToolCall(
                TOOL_ROUTINE_BRIEFING,
                mapOf(
                    "hour" to hour.toString(),
                    "detail" to "Morning briefing routine — every day at " +
                        hour.toString().padStart(2, '0') + ":00",
                ),
            )
        }
        val weatherWords = listOf("الطقس", "weather", "météo", "meteo")
        if (weatherWords.none { lower.contains(it) }) return null
        return ToolCall(
            TOOL_ROUTINE_WEATHER,
            mapOf(
                "hour" to hour.toString(),
                "detail" to "Daily weather routine — every day at " +
                    hour.toString().padStart(2, '0') + ":00",
            ),
        )
    }

    /** A clock time in his words: «على 9»، «الساعة 14:30», "at 8", «فالصباح»… */
    private fun parseClock(rawLower: String): Pair<Int, Int>? {
        // Arabic-Indic digits become Latin before matching.
        val lower = buildString {
            for (ch in rawLower) {
                append(
                    when (ch) {
                        in '٠'..'٩' -> '0' + (ch - '٠')
                        in '۰'..'۹' -> '0' + (ch - '۰')
                        else -> ch
                    },
                )
            }
        }
        val withMinutes = Regex("""(\d{1,2})[:.](\d{2})""").find(lower)
        if (withMinutes != null) {
            val h = withMinutes.groupValues[1].toInt()
            val m = withMinutes.groupValues[2].toInt()
            if (h in 0..23 && m in 0..59) return h to m
        }
        val hourOnly = Regex("""(?:على|الساعة|at|à)\s*(?:الـ|ال)?\s*(\d{1,2})(?!\d)""").find(lower)
        if (hourOnly != null) {
            val h = hourOnly.groupValues[1].toInt()
            if (h in 0..23) return h to 0
        }
        return when {
            lower.contains("فالصباح") || lower.contains("في الصباح") -> 9 to 0
            lower.contains("فالعشية") || lower.contains("في المساء") -> 18 to 0
            lower.contains("فالليل") || lower.contains("في الليل") -> 21 to 0
            else -> null
        }
    }

    const val TOOL_CALCULATOR = "calc.evaluate"
    const val TOOL_TIME = "device.time"
    const val TOOL_BATTERY = "device.battery"
    const val TOOL_OPEN_URL = "device.open_url"
    const val TOOL_OPEN_APP = "device.open_app"
    const val TOOL_CONTACTS = "contacts.search"
    const val TOOL_WEB_READ = "web.read"
    const val TOOL_WEATHER = "info.weather"
    const val TOOL_REMEMBER = "memory.remember"
    const val TOOL_RECALL = "memory.recall"
    const val TOOL_AGENDA = "calendar.today"
    const val TOOL_REMINDER = "calendar.remind"
    const val TOOL_ROUTINE_WEATHER = "routine.daily_weather"
    const val TOOL_ROUTINE_AGENDA = "routine.daily_agenda"
    const val TOOL_ROUTINE_BRIEFING = "routine.morning_briefing"
    const val TOOL_NOTIFICATIONS = "notifications.recent"
    const val TOOL_EXPENSES = "expenses.summary"
    const val TOOL_SCREEN_READ = "screen.read"
    const val TOOL_SCREEN_TAP = "screen.tap"
    const val TOOL_SCREEN_SCROLL = "screen.scroll"
    const val TOOL_TERMUX_RUN = "termux.run"
}
