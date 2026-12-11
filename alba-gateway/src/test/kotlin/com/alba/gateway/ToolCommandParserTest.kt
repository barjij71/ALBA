package com.alba.gateway

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    fun `explicit Termux execution requests preserve the command`() {
        val darija = ToolCommandParser.parse("نفذ في تيرمكس: pwd && ls -la")
        assertEquals("termux.run", darija?.toolId)
        assertEquals("pwd && ls -la", darija?.arguments?.get("command"))
        assertEquals("~/", darija?.arguments?.get("workdir"))

        val english = ToolCommandParser.parse("run in termux: python --version")
        assertEquals("termux.run", english?.toolId)
        assertEquals("python --version", english?.arguments?.get("command"))

        // Tool keywords inside the shell command must not steal the request.
        val keyword = ToolCommandParser.parse("run in termux: echo battery && date")
        assertEquals("termux.run", keyword?.toolId)
        assertEquals("echo battery && date", keyword?.arguments?.get("command"))

        assertNull(ToolCommandParser.parse("I installed Termux yesterday"))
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

    // Tuesday 2026-12-08 10:00 UTC-ish local — a fixed "now"
    // so day/time math is asserted, not approximated.
    private val fixedNow: Long =
        java.time.LocalDateTime.of(2026, 12, 8, 10, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun `a darija reminder parses day time and title`() {
        val call = ToolCommandParser.parse("ذكرني غدا على 9 بـ شراء الدواء", fixedNow)
        assertEquals("calendar.remind", call?.toolId)
        assertEquals("شراء الدواء", call?.arguments?.get("title"))
        val at = call?.arguments?.get("atEpochMs")!!.toLong()
        val target = java.time.Instant.ofEpochMilli(at)
            .atZone(java.time.ZoneId.systemDefault())
        assertEquals(java.time.LocalDate.of(2026, 12, 9), target.toLocalDate())
        assertEquals(9, target.hour)
        assertEquals(0, target.minute)
        assertTrue(call.arguments["detail"]!!.contains("شراء الدواء"))
    }

    @Test
    fun `an english reminder without a day lands today at the named hour`() {
        val call = ToolCommandParser.parse("remind me at 18 to call mom", fixedNow)
        assertEquals("calendar.remind", call?.toolId)
        assertEquals("call mom", call?.arguments?.get("title"))
        val at = call?.arguments?.get("atEpochMs")!!.toLong()
        val target = java.time.Instant.ofEpochMilli(at)
            .atZone(java.time.ZoneId.systemDefault())
        assertEquals(java.time.LocalDate.of(2026, 12, 8), target.toLocalDate())
        assertEquals(18, target.hour)
    }

    @Test
    fun `a reminder about the weather is a reminder not a forecast`() {
        val call = ToolCommandParser.parse("ذكرني غدا بالطقس في فاس", fixedNow)
        assertEquals("calendar.remind", call?.toolId)
    }

    @Test
    fun `a reminder with no title is conversation`() {
        assertNull(ToolCommandParser.parse("ذكرني غدا", fixedNow))
    }

    @Test
    fun `agenda phrases open todays calendar`() {
        assertEquals(
            "calendar.today",
            ToolCommandParser.parse("شنو عندي اليوم؟")?.toolId,
        )
        assertEquals(
            "calendar.today",
            ToolCommandParser.parse("what do i have today")?.toolId,
        )
    }

    @Test
    fun `app launches need an explicit app marker`() {
        assertEquals(
            "device.open_app",
            ToolCommandParser.parse("افتح تطبيق واتساب")?.toolId,
        )
        assertEquals(
            "واتساب",
            ToolCommandParser.parse("افتح تطبيق واتساب")?.arguments?.get("name"),
        )
        assertEquals(
            "device.open_app",
            ToolCommandParser.parse("open app Spotify")?.toolId,
        )
        // A bare open of a non-site word is conversation, and
        // a known site still opens as a site.
        assertNull(ToolCommandParser.parse("افتح الباب"))
        assertEquals(
            "device.open_url",
            ToolCommandParser.parse("افتح فيسبوك")?.toolId,
        )
    }

    @Test
    fun `contact lookups parse names, never bare numbers`() {
        assertEquals(
            "contacts.search",
            ToolCommandParser.parse("رقم هاتف نجوى")?.toolId,
        )
        assertEquals(
            "نجوى",
            ToolCommandParser.parse("رقم هاتف نجوى")?.arguments?.get("query"),
        )
        assertEquals(
            "contacts.search",
            ToolCommandParser.parse("phone number of Mom")?.toolId,
        )
        assertNull(ToolCommandParser.parse("رقم 12345"))
    }

    @Test
    fun `a daily agenda routine parses apart from the weather one`() {
        val call = ToolCommandParser.parse("قولي لي أجندتي كل صباح على 7")
        assertEquals("routine.daily_agenda", call?.toolId)
        assertEquals("7", call?.arguments?.get("hour"))
        assertEquals(
            "routine.daily_agenda",
            ToolCommandParser.parse("my agenda every morning")?.toolId,
        )
    }

    @Test
    fun `a morning briefing routine parses apart from weather and agenda`() {
        val call = ToolCommandParser.parse("عطيني ملخصي الصباحي كل يوم على 7")
        assertEquals("routine.morning_briefing", call?.toolId)
        assertEquals("7", call?.arguments?.get("hour"))
        assertEquals(
            "routine.morning_briefing",
            ToolCommandParser.parse("give me a morning briefing every day at 6")?.toolId,
        )
        // A briefing that mentions the weather is still the
        // briefing routine — it composes the weather in.
        assertEquals(
            "routine.morning_briefing",
            ToolCommandParser.parse("ملخص الطقس كل صباح")?.toolId,
        )
        // A one-off summary request without a recurring
        // phrase is not a routine at all.
        assertEquals(
            null,
            ToolCommandParser.parse("عطيني ملخص هاد المقال")?.toolId,
        )
    }

    @Test
    fun `notifications and expenses parse in Darija and English`() {
        assertEquals(
            "notifications.recent",
            ToolCommandParser.parse("شنو وصلني اليوم؟")?.toolId,
        )
        assertEquals(
            "notifications.recent",
            ToolCommandParser.parse("what did I miss?")?.toolId,
        )
        assertEquals(
            "expenses.summary",
            ToolCommandParser.parse("شحال صرفت هاد الشهر؟")?.toolId,
        )
        assertEquals(
            "expenses.summary",
            ToolCommandParser.parse("how much did I spend this month?")?.toolId,
        )
    }

    @Test
    fun `screen read tap and scroll parse in Darija and English`() {
        assertEquals(
            "screen.read",
            ToolCommandParser.parse("شنو كاين في الشاشة؟")?.toolId,
        )
        assertEquals(
            "screen.read",
            ToolCommandParser.parse("what is on my screen?")?.toolId,
        )
        val tap = ToolCommandParser.parse("اضغط على الإعدادات")
        assertEquals("screen.tap", tap?.toolId)
        assertEquals("الإعدادات", tap?.arguments?.get("target"))
        val tapEn = ToolCommandParser.parse("tap Wi-Fi")
        assertEquals("screen.tap", tapEn?.toolId)
        assertEquals("Wi-Fi", tapEn?.arguments?.get("target"))
        assertEquals(
            "down",
            ToolCommandParser.parse("مرر لتحت")?.arguments?.get("direction"),
        )
        assertEquals(
            "up",
            ToolCommandParser.parse("scroll up")?.arguments?.get("direction"),
        )
    }

    @Test
    fun `a daily weather routine parses with its hour`() {
        val call = ToolCommandParser.parse("قولي لي الطقس كل صباح على 7")
        assertEquals("routine.daily_weather", call?.toolId)
        assertEquals("7", call?.arguments?.get("hour"))
        val defaulted = ToolCommandParser.parse("weather every morning")
        assertEquals("routine.daily_weather", defaulted?.toolId)
        assertEquals("8", defaulted?.arguments?.get("hour"))
        // A one-off forecast is not a routine.
        assertEquals(
            "info.weather",
            ToolCommandParser.parse("الطقس في فاس")?.toolId,
        )
    }
}
