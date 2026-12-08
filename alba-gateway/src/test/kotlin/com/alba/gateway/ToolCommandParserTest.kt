package com.alba.gateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Plain-words tool recognition: Darija first, no false fires. */
class ToolCommandParserTest {

    @Test
    fun `darija calculate with times sign`() {
        val call = ToolCommandParser.parse("احسبي 6×7")
        assertEquals("calc.evaluate", call?.toolId)
        assertEquals("6*7", call?.arguments?.get("expression"))
    }

    @Test
    fun `bare expression with arabic digits`() {
        val call = ToolCommandParser.parse("٦ × ٧")
        assertEquals("calc.evaluate", call?.toolId)
        assertEquals("6*7", call?.arguments?.get("expression"))
    }

    @Test
    fun `english calculate prefix`() {
        val call = ToolCommandParser.parse("calculate (3 + 4) / 2")
        assertEquals("calc.evaluate", call?.toolId)
        assertEquals("(3+4)/2", call?.arguments?.get("expression"))
    }

    @Test
    fun `time in darija and english`() {
        assertEquals("device.time", ToolCommandParser.parse("كم الساعة دابا؟")?.toolId)
        assertEquals("device.time", ToolCommandParser.parse("what time is it")?.toolId)
    }

    @Test
    fun `battery in arabic`() {
        assertEquals("device.battery", ToolCommandParser.parse("شحال بقا في البطارية")?.toolId)
    }

    @Test
    fun `ordinary conversation is not a command`() {
        assertNull(ToolCommandParser.parse("أهلا، كيف دايرة اليوم؟"))
        assertNull(ToolCommandParser.parse("tell me a story about 7 cats"))
        assertNull(ToolCommandParser.parse("2026-12-08"))
        assertNull(ToolCommandParser.parse("شكرا بزاف"))
    }
}
