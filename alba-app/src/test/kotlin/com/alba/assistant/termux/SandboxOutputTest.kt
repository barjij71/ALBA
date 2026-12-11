package com.alba.assistant.termux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxOutputTest {

    @Test
    fun `parses stdout stderr and exit code`() {
        val parsed = SandboxOutput.parse(
            "STDOUT:\n172410\n\nExit code: 0",
        )
        assertEquals("172410", parsed.stdout)
        assertEquals("", parsed.stderr)
        assertEquals(0, parsed.exitCode)
        assertTrue(parsed.succeeded)
        assertEquals("172410", parsed.preview)
    }

    @Test
    fun `parses failure stderr`() {
        val parsed = SandboxOutput.parse(
            "STDERR:\ntimeout: failed\n\nExit code: 127",
        )
        assertEquals("timeout: failed", parsed.stderr)
        assertEquals(127, parsed.exitCode)
        assertTrue(!parsed.succeeded)
    }
}
