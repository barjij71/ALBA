package com.alba.assistant.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolStepTest {

    @Test
    fun `marker round trips and never shows`() {
        val text = ToolStep.marker("termux.run", true) + "\nDone"
        val steps = ToolStep.stepsIn(text)
        assertEquals(1, steps.size)
        assertEquals("termux.run", steps.single().toolId)
        assertTrue(steps.single().succeeded)
        assertEquals("Done", ToolStep.visibleText(text))
        assertEquals("Termux · Run", ToolStep.label("termux.run"))
    }
}
