package com.alba.assistant.notify

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

/** Phase 12: the record's cap, dedupe and ledger totals. */
class NotificationLedgerTest {

    private fun entry(
        ts: Long,
        title: String = "CIH",
        text: String = "خصم",
        expense: NotificationTriage.Expense? = null,
    ) = CapturedNotification(
        timestampMs = ts,
        packageName = "ma.cih.bank",
        appLabel = "CIH Bank",
        title = title,
        text = text,
        category = NotificationTriage.Category.MONEY,
        scamFlags = emptyList(),
        expense = expense,
    )

    @Test
    fun `an identical repost inside the window refreshes instead of piling up`() {
        val first = entry(1_000_000L)
        val repost = entry(1_060_000L)
        val result = NotificationLedger.add(listOf(first), repost)
        assertEquals(1, result.size)
        assertEquals(1_060_000L, result.single().timestampMs)

        val later = entry(1_000_000L + NotificationLedger.DEDUPE_WINDOW_MS + 1)
        assertEquals(2, NotificationLedger.add(listOf(first), later).size)
    }

    @Test
    fun `live updates replace instead of flooding`() {
        val base = entry(1_000_000L, title = "Franco", text = "84% 260 mA")
            .copy(category = NotificationTriage.Category.OTHER)
        val update = entry(1_005_000L, title = "Franco", text = "84% 223 mA")
            .copy(category = NotificationTriage.Category.OTHER)
        val result = NotificationLedger.add(listOf(base), update)
        assertEquals(1, result.size)
        assertEquals("84% 223 mA", result.single().text)
    }

    @Test
    fun `the record keeps only the newest entries`() {
        var entries = emptyList<CapturedNotification>()
        repeat(NotificationLedger.MAX_ENTRIES + 25) { i ->
            entries = NotificationLedger.add(
                entries,
                entry(i * 1_000L, title = "T$i", text = "body $i"),
            )
        }
        assertEquals(NotificationLedger.MAX_ENTRIES, entries.size)
        assertEquals("T25", entries.first().title)
    }

    @Test
    fun `month totals sum only that month movements`() {
        val calendar = Calendar.getInstance()
        calendar.set(2026, Calendar.DECEMBER, 5, 10, 0, 0)
        val december = calendar.timeInMillis
        calendar.set(2026, Calendar.NOVEMBER, 20, 10, 0, 0)
        val november = calendar.timeInMillis

        val entries = listOf(
            entry(
                december,
                expense = NotificationTriage.Expense(250.0, "MAD", false),
            ),
            entry(
                december + 1000,
                title = "Attijari",
                expense = NotificationTriage.Expense(1500.0, "MAD", true),
            ),
            entry(
                november,
                expense = NotificationTriage.Expense(999.0, "MAD", false),
            ),
            entry(december + 2000, title = "No amount"),
        )
        val totals = NotificationLedger.monthTotals(entries, 2026, 12)
        assertEquals(250.0, totals.outgoing, 0.001)
        assertEquals(1500.0, totals.incoming, 0.001)
        assertEquals(2, totals.movements)
    }
}
