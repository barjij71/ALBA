package com.alba.assistant.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxSandboxStoreTest {

    @Test
    fun `sandbox markers are extracted without exposing them in visible text`() {
        val first = "123e4567-e89b-12d3-a456-426614174000"
        val second = "123e4567-e89b-12d3-a456-426614174001"
        val text = "Command finished ${TermuxSandboxStore.marker(first)} and ${TermuxSandboxStore.marker(second)}"

        assertEquals(listOf(first, second), TermuxSandboxStore.markersIn(text))
        assertEquals("Command finished and", TermuxSandboxStore.visibleText(text))
        assertFalse(TermuxSandboxStore.visibleText(text).contains("ALBA_TERMUX_SANDBOX"))
    }

    @Test
    fun `malformed sandbox marker is ignored`() {
        val text = "Result [[ALBA_TERMUX_SANDBOX:not-an-id]]"
        assertTrue(TermuxSandboxStore.markersIn(text).isEmpty())
        assertEquals(text, TermuxSandboxStore.visibleText(text))
    }
}
