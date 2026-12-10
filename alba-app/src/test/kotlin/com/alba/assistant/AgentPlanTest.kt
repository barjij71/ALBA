package com.alba.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class AgentPlanTest {

    // 2026-12-09 12:00 UTC in epoch ms.
    private val nowMs = 1765368000000L

    @Test
    fun `multi-step detection needs two families or an explicit ask`() {
        assertTrue(AgentPlan.looksMultiStep("شنو الطقس في فاس وذكرني غدا نشري الخبز"))
        assertTrue(AgentPlan.looksMultiStep("what is the weather and what time is it"))
        assertTrue(AgentPlan.looksMultiStep("خطط لي هاد المهام"))
        assertFalse(AgentPlan.looksMultiStep("شنو الطقس في فاس"))
        assertFalse(AgentPlan.looksMultiStep("hello, how are you"))
    }

    @Test
    fun `a clean plan parses into steps`() {
        val steps = AgentPlan.parsePlan(
            """{"steps":[{"tool":"info.weather","args":{"city":"Fes"}},{"tool":"device.battery","args":{}}]}""",
            nowMs,
        )
        assertNotNull(steps)
        assertEquals(2, steps!!.size)
        assertEquals("info.weather", steps[0].toolId)
        assertEquals("Fes", steps[0].args["city"])
        assertEquals("device.battery", steps[1].toolId)
    }

    @Test
    fun `prose around the json still parses, unknown tools never do`() {
        val wrapped = AgentPlan.parsePlan(
            "Here is the plan: {\"steps\":[{\"tool\":\"device.time\",\"args\":{}}]} done",
            nowMs,
        )
        assertNotNull(wrapped)
        val unknown = AgentPlan.parsePlan(
            """{"steps":[{"tool":"system.shutdown","args":{}}]}""",
            nowMs,
        )
        assertNull(unknown)
        assertNull(AgentPlan.parsePlan("no json at all", nowMs))
    }

    @Test
    fun `reminder steps convert day and hour into a future epoch`() {
        val steps = AgentPlan.parsePlan(
            """{"steps":[{"tool":"calendar.remind","args":{"title":"call mom","dayOffset":1,"hour":9,"minute":30}}]}""",
            nowMs,
        )
        assertNotNull(steps)
        val atMs = steps!![0].args["atEpochMs"]!!.toLong()
        val expected = java.time.Instant.ofEpochMilli(nowMs).atZone(ZoneId.systemDefault())
            .toLocalDate().plusDays(1).atTime(9, 30)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(expected, atMs)
        assertTrue(steps[0].args["detail"]!!.contains("call mom"))
    }

    @Test
    fun `Termux commands are accepted as explicit plan steps`() {
        val steps = AgentPlan.parsePlan(
            """{"steps":[{"tool":"termux.run","args":{"command":"pwd","workdir":"~/"}}]}""",
            nowMs,
        )
        assertNotNull(steps)
        assertEquals("termux.run", steps!![0].toolId)
        assertEquals("pwd", steps[0].args["command"])
        assertEquals("~/", steps[0].args["workdir"])
    }

    @Test
    fun `plans are capped and an empty plan is a valid no-op`() {
        val six = (1..6).joinToString(",") { """{"tool":"device.battery","args":{}}""" }
        assertNull(AgentPlan.parsePlan("""{"steps":[$six]}""", nowMs))
        assertEquals(0, AgentPlan.parsePlan("""{"steps":[]}""", nowMs)!!.size)
    }
}
