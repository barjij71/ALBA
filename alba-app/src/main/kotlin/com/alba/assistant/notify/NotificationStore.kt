package com.alba.assistant.notify

import android.content.Context

/** One captured notification, already triaged. */
data class CapturedNotification(
    val timestampMs: Long,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val category: NotificationTriage.Category,
    val scamFlags: List<String>,
    val expense: NotificationTriage.Expense?,
)

/**
 * The on-device record of what landed in Hassan's shade
 * (Phase 12). Capped, deduplicated, and never leaves the
 * phone: SharedPreferences on his device, cleared by his tap.
 * The expense ledger is derived from the MONEY entries, so
 * there is one source of truth and clearing the record clears
 * the ledger with it.
 */
class NotificationStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(): List<CapturedNotification> =
        prefs.getString(KEY_ENTRIES, null)
            ?.split("\n")
            ?.filter { it.isNotEmpty() }
            ?.mapNotNull { decode(it) }
            ?: emptyList()

    /** Newest first. */
    fun recent(limit: Int = 50): List<CapturedNotification> =
        all().sortedByDescending { it.timestampMs }.take(limit)

    fun add(entry: CapturedNotification) {
        val updated = NotificationLedger.add(all(), entry)
        prefs.edit()
            .putString(KEY_ENTRIES, updated.joinToString("\n") { encode(it) })
            .apply()
    }

    /** Money, codes and flagged items since [sinceMs] — the briefing's count. */
    fun importantSince(sinceMs: Long): List<CapturedNotification> =
        all().filter {
            it.timestampMs >= sinceMs &&
                (it.category == NotificationTriage.Category.MONEY ||
                    it.category == NotificationTriage.Category.CODE ||
                    it.scamFlags.isNotEmpty())
        }

    fun clear() {
        prefs.edit().remove(KEY_ENTRIES).apply()
    }

    private fun encode(e: CapturedNotification): String = listOf(
        e.timestampMs.toString(),
        escape(e.packageName),
        escape(e.appLabel),
        escape(e.title),
        escape(e.text),
        e.category.name,
        e.scamFlags.joinToString(","),
        e.expense?.amount?.toString() ?: "",
        e.expense?.currency ?: "",
        e.expense?.incoming?.toString() ?: "",
    ).joinToString("\t")

    private fun decode(line: String): CapturedNotification? {
        val parts = line.split("\t")
        if (parts.size < 10) return null
        val amount = parts[7].toDoubleOrNull()
        return CapturedNotification(
            timestampMs = parts[0].toLongOrNull() ?: return null,
            packageName = unescape(parts[1]),
            appLabel = unescape(parts[2]),
            title = unescape(parts[3]),
            text = unescape(parts[4]),
            category = runCatching {
                NotificationTriage.Category.valueOf(parts[5])
            }.getOrDefault(NotificationTriage.Category.OTHER),
            scamFlags = parts[6].split(",").filter { it.isNotEmpty() },
            expense = amount?.let {
                NotificationTriage.Expense(
                    it,
                    parts[8],
                    parts[9].toBoolean(),
                )
            },
        )
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\t", " ").replace("\n", " ")

    private fun unescape(s: String): String = s.replace("\\\\", "\\")

    private companion object {
        const val PREFS = "alba_notifications"
        const val KEY_ENTRIES = "entries"
    }
}

/** The store's pure rules — cap, dedupe, ledger totals. */
object NotificationLedger {

    const val MAX_ENTRIES = 200
    const val DEDUPE_WINDOW_MS = 120_000L

    /**
     * Adds [entry]: an identical notification re-posted within
     * the dedupe window (apps update their notifications in
     * place) refreshes the old one's timestamp instead of
     * piling up copies. The record keeps the newest
     * [MAX_ENTRIES].
     */
    fun add(
        current: List<CapturedNotification>,
        entry: CapturedNotification,
    ): List<CapturedNotification> {
        // Live-updating notifications (battery monitors, progress)
        // re-post the same title with slightly changed text every
        // few seconds — replace, never pile up (Hassan 2026-12-11,
        // Franco Kernel flood). Money/code entries always count
        // individually, so they dedupe only when identical.
        val liveUpdate = entry.category != NotificationTriage.Category.MONEY &&
            entry.category != NotificationTriage.Category.CODE
        val withoutDupe = current.filterNot {
            it.packageName == entry.packageName &&
                it.title == entry.title &&
                (liveUpdate || it.text == entry.text) &&
                entry.timestampMs - it.timestampMs in 0..DEDUPE_WINDOW_MS
        }
        return (withoutDupe + entry)
            .sortedBy { it.timestampMs }
            .takeLast(MAX_ENTRIES)
    }

    data class MonthTotals(
        val outgoing: Double,
        val incoming: Double,
        val movements: Int,
    )

    /** This calendar month's money movements, from the record itself. */
    fun monthTotals(
        entries: List<CapturedNotification>,
        year: Int,
        month: Int,
    ): MonthTotals {
        val calendar = java.util.Calendar.getInstance()
        var out = 0.0
        var incoming = 0.0
        var count = 0
        entries.forEach { entry ->
            val expense = entry.expense ?: return@forEach
            calendar.timeInMillis = entry.timestampMs
            if (calendar.get(java.util.Calendar.YEAR) == year &&
                calendar.get(java.util.Calendar.MONTH) + 1 == month
            ) {
                count++
                if (expense.incoming) incoming += expense.amount
                else out += expense.amount
            }
        }
        return MonthTotals(out, incoming, count)
    }
}
