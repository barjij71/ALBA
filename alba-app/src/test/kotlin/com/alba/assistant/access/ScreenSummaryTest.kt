package com.alba.assistant.access

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Phase 13: screen summary and tap-target matching. */
class ScreenSummaryTest {

    private fun el(text: String, clickable: Boolean = false) =
        ScreenSummary.Element(text, clickable, 100, 200)

    @Test
    fun `readable lines dedupe and cap`() {
        val elements = listOf(
            el("Settings"), el("Wi-Fi"), el("Wi-Fi"), el("  "),
            el("Bluetooth"), el("Display"),
        )
        assertEquals(
            listOf("Settings", "Wi-Fi", "Bluetooth"),
            ScreenSummary.readableLines(elements, cap = 3),
        )
    }

    @Test
    fun `tappable labels list only clickable named elements`() {
        val elements = listOf(
            el("Wi-Fi", clickable = true),
            el("Connected", clickable = false),
            el("Bluetooth", clickable = true),
            el("", clickable = true),
        )
        assertEquals(
            listOf("Wi-Fi", "Bluetooth"),
            ScreenSummary.tappableLabels(elements),
        )
    }

    @Test
    fun `tap target prefers exact then containment, clickable first`() {
        val elements = listOf(
            el("Send message", clickable = false),
            el("Send", clickable = true),
            el("Sent", clickable = true),
        )
        assertEquals("Send", ScreenSummary.findTapTarget(elements, "send")?.text)
        assertEquals(
            "Send message",
            ScreenSummary.findTapTarget(elements, "message")?.text,
        )
        assertNull(ScreenSummary.findTapTarget(elements, "delete"))
        assertNull(ScreenSummary.findTapTarget(elements, "  "))
    }

    @Test
    fun `tap target matches Arabic labels`() {
        val elements = listOf(
            el("الإعدادات", clickable = true),
            el("المهام", clickable = true),
        )
        assertEquals("المهام", ScreenSummary.findTapTarget(elements, "المهام")?.text)
    }
}
