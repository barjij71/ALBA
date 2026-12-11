package com.alba.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplySanitizerTest {

    @Test
    fun `leaked tool markup is stripped, words kept`() {
        val mixed = "Checking now.\n<|open|>argument key=\"command\"|ls<|close|>argument<|sep|>"
        assertEquals("Checking now.", ReplySanitizer.clean(mixed))
    }

    @Test
    fun `ordinary text untouched`() {
        assertEquals("a < b and c | d", ReplySanitizer.clean("a < b and c | d"))
    }
}
