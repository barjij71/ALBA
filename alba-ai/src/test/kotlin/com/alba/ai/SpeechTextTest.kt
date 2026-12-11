package com.alba.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechTextTest {

    @Test
    fun `symbols markdown and urls are never spoken`() {
        val spoken = SpeechText.clean(
            "**Salam** Hassan ✓ [[ALBA_TOOL:termux.run|ok]] " +
                "see https://example.com/x ## Title - item `code`",
        )
        assertEquals("Salam Hassan see Title item code", spoken)
    }
}
