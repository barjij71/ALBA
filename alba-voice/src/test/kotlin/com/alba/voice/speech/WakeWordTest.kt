package com.alba.voice.speech

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordTest {

    @Test
    fun `her name wakes her in both scripts`() {
        assertTrue(WakeWord.matches("Alba"))
        assertTrue(WakeWord.matches("alba, are you there"))
        assertTrue(WakeWord.matches("ألبا"))
        assertTrue(WakeWord.matches("ألبا شنو الطقس اليوم"))
        assertTrue(WakeWord.matches("البا فيقي"))
        assertTrue(WakeWord.matches("hey Alba!"))
    }

    @Test
    fun `lookalike words never wake her`() {
        assertFalse(WakeWord.matches("albatross"))
        assertFalse(WakeWord.matches("الباب مفتوح"))
        assertFalse(WakeWord.matches("albanian food"))
        assertFalse(WakeWord.matches(""))
        assertFalse(WakeWord.matches("شنو الطقس اليوم"))
    }
}
