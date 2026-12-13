package com.alba.assistant

import com.alba.ai.json.MiniJson
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One executable step of an agent plan: a real tool call. */
data class PlanStep(val toolId: String, val args: Map<String, String>)

/**
 * The multi-step planner's pure core (JARVIS program Phase 3,
 * 2026-12-09): when a request carries several intents, the
 * active engine is asked ONCE for a JSON plan over the real
 * tool catalog; the steps then execute through the existing
 * TaskEngine — approvals, verification and all. This object
 * holds everything testable without Android or a network:
 * the trigger, the planning instruction, and the strict
 * parsing/validation of whatever the model answers. A reply
 * that is not a clean plan parses to null and the caller
 * falls back to ordinary chat — a bad plan never executes.
 */
object AgentPlan {

    const val MAX_STEPS = 5

    /** Tools a plan may call — the gateway's real registry ids. */
    val KNOWN_TOOLS = setOf(
        "info.weather",
        "device.time",
        "device.battery",
        "calc.evaluate",
        "calendar.today",
        "memory.recall",
        "memory.remember",
        "calendar.remind",
        "device.open_url",
        "device.open_app",
        "contacts.search",
        "web.read",
        "notifications.recent",
        "expenses.summary",
        "termux.run",
        "termux.bridge",
    )

    private val explicitPhrases = listOf(
        "خطط", "خطوات", "plan:", "plan and execute", "step by step", "étape par étape",
    )

    /** Intent families whose co-occurrence means "several tasks". */
    private val families: List<List<String>> = listOf(
        listOf("طقس", "weather", "météo", "meteo"),
        listOf("ذكرني", "ذكّرني", "تذكير", "remind", "rappelle"),
        listOf("احسب", "حساب", "calcul", "×"),
        listOf("الساعة", "الوقت", "what time", "heure"),
        listOf("بطارية", "battery", "batterie"),
        listOf("مواعيد", "أجندة", "agenda", "calendar"),
        listOf("تذكري أن", "تذكري ان", "remember that", "souviens"),
        listOf("افتح", "افتحي", "open ", "ouvre"),
        listOf("رقم هاتف", "phone number", "numéro de"),
        listOf("تيرمكس", "ترمكس", "termux", "terminal command", "shell command"),
    )

    /** True when the message asks for more than one thing. */
    fun looksMultiStep(text: String): Boolean {
        val lower = text.lowercase()
        if (explicitPhrases.any { lower.contains(it) }) return true
        val hits = families.count { family -> family.any { lower.contains(it) } }
        return hits >= 2
    }

    /** The one-shot planning instruction handed to the engine. */
    fun planningPrompt(userText: String, todayLabel: String): String =
        """
        You are ALBA's task planner. Break the user's request into tool steps.
        Reply with ONLY a JSON object, no prose: {"steps":[{"tool":"<id>","args":{...}}]}
        Use at most $MAX_STEPS steps. Use ONLY these tools and argument shapes:
        - info.weather {"city":"<city>"}
        - device.time {"zone":"<IANA zone or empty>"}
        - device.battery {}
        - calc.evaluate {"expression":"<arithmetic>"}
        - calendar.today {}
        - memory.recall {}
        - memory.remember {"fact":"<fact>"}
        - calendar.remind {"title":"<title>","dayOffset":<0 today, 1 tomorrow, or more>,"hour":<0-23>,"minute":<0-59>}
        - device.open_url {"url":"<https url>"}
        - device.open_app {"name":"<app name>"}
        - contacts.search {"query":"<person name>"}
        - web.read {"url":"<https url>"}
        - notifications.recent {}
        - expenses.summary {}
        - termux.run {"command":"<shell command>","workdir":"<optional Termux path>"}
        - termux.bridge {}
        Termux commands are SENSITIVE and will always require user approval.
        Today is $todayLabel. If no tool is needed, reply {"steps":[]}.
        User request: $userText
        """.trimIndent()

    /**
     * Parses and validates a planning reply. Reminder steps
     * are converted here — deterministically — from
     * dayOffset/hour/minute into the epoch the reminder tool
     * consumes, because models do unreliable epoch math.
     * Returns null when the reply is not a usable plan.
     */
    fun parsePlan(reply: String, nowMs: Long): List<PlanStep>? {
        val start = reply.indexOf('{')
        val end = reply.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val root = try {
            MiniJson.parse(reply.substring(start, end + 1)) as? Map<*, *>
        } catch (e: Exception) {
            null
        } ?: return null
        val rawSteps = root["steps"] as? List<*> ?: return null
        val steps = mutableListOf<PlanStep>()
        for (raw in rawSteps) {
            val entry = raw as? Map<*, *> ?: return null
            val toolId = entry["tool"] as? String ?: return null
            if (toolId !in KNOWN_TOOLS) return null
            val rawArgs = entry["args"] as? Map<*, *> ?: emptyMap<Any, Any>()
            val args = rawArgs.entries.associate { (k, v) -> k.toString() to argString(v) }
            steps += if (toolId == "calendar.remind") {
                convertReminder(args, nowMs) ?: return null
            } else {
                PlanStep(toolId, args)
            }
            if (steps.size > MAX_STEPS) return null
        }
        return steps
    }

    /**
     * JSON numbers arrive as doubles ("9.0"); tool arguments
     * are strings, so integral numbers normalize to their
     * plain integer form before any toIntOrNull sees them.
     */
    private fun argString(value: Any?): String = when (value) {
        is Double -> if (value == value.toLong().toDouble()) {
            value.toLong().toString()
        } else {
            value.toString()
        }
        is Float -> if (value == value.toLong().toFloat()) {
            value.toLong().toString()
        } else {
            value.toString()
        }
        else -> value?.toString() ?: ""
    }

    private fun convertReminder(args: Map<String, String>, nowMs: Long): PlanStep? {
        val title = args["title"]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val dayOffset = args["dayOffset"]?.toIntOrNull()?.coerceIn(0, 30) ?: 1
        val hour = args["hour"]?.toIntOrNull()?.coerceIn(0, 23) ?: 9
        val minute = args["minute"]?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        val zone = ZoneId.systemDefault()
        var target = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            .plusDays(dayOffset.toLong())
            .atTime(hour, minute)
        if (dayOffset == 0 && target.atZone(zone).toInstant().toEpochMilli() <= nowMs) {
            target = target.plusDays(1)
        }
        val atMs = target.atZone(zone).toInstant().toEpochMilli()
        val whenLabel = target.format(
            DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.ENGLISH),
        )
        return PlanStep(
            "calendar.remind",
            mapOf(
                "title" to title,
                "atEpochMs" to atMs.toString(),
                "detail" to "Reminder: $title — $whenLabel",
            ),
        )
    }
}
