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

    @Test
    fun `open a known site in darija and english`() {
        val darija = ToolCommandParser.parse("افتحي فيسبوك")
        assertEquals("device.open_url", darija?.toolId)
        assertEquals("https://facebook.com", darija?.arguments?.get("url"))
        val english = ToolCommandParser.parse("open youtube")
        assertEquals("https://youtube.com", english?.arguments?.get("url"))
    }

    @Test
    fun `open a named latin site or a raw domain`() {
        assertEquals(
            "https://spotify.com",
            ToolCommandParser.parse("open spotify")?.arguments?.get("url"),
        )
        assertEquals(
            "https://example.org",
            ToolCommandParser.parse("افتح example.org")?.arguments?.get("url"),
        )
    }

    @Test
    fun `opening a door is conversation, not a command`() {
        assertNull(ToolCommandParser.parse("افتح الباب"))
    }

    @Test
    fun `youtube search opens the results page for his words`() {
        val darija = ToolCommandParser.parse("شغلي الموعود في يوتيوب")
        assertEquals("device.open_url", darija?.toolId)
        assertEquals(
            "https://www.youtube.com/results?search_query=%D8%A7%D9%84%D9%85%D9%88%D8%B9%D9%88%D8%AF",
            darija?.arguments?.get("url"),
        )
        val english = ToolCommandParser.parse("search youtube for lofi beats")
        assertEquals(
            "https://www.youtube.com/results?search_query=lofi+beats",
            english?.arguments?.get("url"),
        )
        // Merely mentioning YouTube is conversation, not a search.
        assertNull(ToolCommandParser.parse("شفت فيديو زوين في يوتيوب البارح"))
    }

    @Test
    fun `remember commands carry the fact and statements do not fire`() {
        val call = ToolCommandParser.parse("تذكري أن عيد ميلادي في مارس")
        assertEquals("memory.remember", call?.toolId)
        assertEquals("عيد ميلادي في مارس", call?.arguments?.get("fact"))
        assertEquals(
            "my birthday is in March",
            ToolCommandParser.parse("remember that my birthday is in March")
                ?.arguments?.get("fact"),
        )
        // A statement about the past is conversation, not a command.
        assertNull(ToolCommandParser.parse("تذكرت أنني نسيت المفتاح"))
    }

    @Test
    fun `recall asks her what she remembers`() {
        assertEquals(
            "memory.recall",
            ToolCommandParser.parse("شنو كتذكري عليا؟")?.toolId,
        )
        assertEquals(
            "memory.recall",
            ToolCommandParser.parse("what do you remember about me")?.toolId,
        )
    }

    @Test
    fun `weather with and without a city`() {
        val withCity = ToolCommandParser.parse("الطقس في فاس")
        assertEquals("info.weather", withCity?.toolId)
        assertEquals("فاس", withCity?.arguments?.get("city"))
        val today = ToolCommandParser.parse("شنو الطقس اليوم")
        assertEquals("info.weather", today?.toolId)
        assertNull(today?.arguments?.get("city"))
        assertEquals(
            "Paris",
            ToolCommandParser.parse("weather in Paris")?.arguments?.get("city"),
        )
        // «الجواب» must never become a weather query.
        assertNull(ToolCommandParser.parse("الجواب على سؤالي"))
    }
}
