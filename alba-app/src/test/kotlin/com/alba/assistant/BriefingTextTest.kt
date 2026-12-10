package com.alba.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The morning briefing composes only what truly exists. */
class BriefingTextTest {

    @Test
    fun `all sources present compose three lines in order`() {
        val lines = BriefingText.lines(
            weather = "Fès: 18°C (11° – 24°)",
            events = listOf("09:00 Dentist", "13:30 Call with Sam"),
            fact = "يحب القهوة بلا سكر",
        )
        assertEquals(4, lines.size)
        assertTrue(lines[0].contains("Fès"))
        assertTrue(lines[1].contains("Dentist"))
        assertTrue(lines[3].contains("القهوة"))
    }

    @Test
    fun `the important-notifications line is a count, never content`() {
        val lines = BriefingText.lines(
            weather = null,
            events = emptyList(),
            fact = null,
            importantLine = "3 important notifications since yesterday",
        )
        assertEquals(1, lines.size)
        assertTrue(lines.single().contains("3 important"))
    }

    @Test
    fun `missing sources are absent, never padded`() {
        assertEquals(
            listOf("📅 09:00 Dentist"),
            BriefingText.lines(null, listOf("09:00 Dentist"), null),
        )
        assertTrue(BriefingText.lines(null, emptyList(), null).isEmpty())
        assertTrue(BriefingText.lines("  ", emptyList(), "").isEmpty())
    }
}
