package com.alba.assistant.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsTest {

    @Test
    fun `the log keeps entries in order and flattens newlines`() {
        AlbaLog.clear()
        AlbaLog.info("App", "started")
        AlbaLog.error("Voice", "first line\nsecond line")
        val entries = AlbaLog.entries()
        assertEquals(2, entries.size)
        assertTrue(entries[0].contains("INFO App: started"))
        assertTrue(entries[1].contains("ERROR Voice: first line second line"))
        assertTrue(AlbaLog.snapshot().contains("INFO App: started"))
        AlbaLog.clear()
        assertTrue(AlbaLog.entries().isEmpty())
    }

    @Test
    fun `the log is a capped ring — the oldest entries fall off`() {
        AlbaLog.clear()
        repeat(AlbaLog.MAX_ENTRIES + 25) { i -> AlbaLog.info("T", "entry $i") }
        val entries = AlbaLog.entries()
        assertEquals(AlbaLog.MAX_ENTRIES, entries.size)
        assertTrue(entries.first().contains("entry 25"))
        assertTrue(entries.last().contains("entry ${AlbaLog.MAX_ENTRIES + 24}"))
        AlbaLog.clear()
    }

    @Test
    fun `a crash formats as class, message and top frames on one line`() {
        val boom = try {
            throw IllegalStateException("picker died")
        } catch (e: IllegalStateException) {
            e
        }
        val line = AlbaLog.formatCrash(boom)
        assertTrue(line.startsWith("java.lang.IllegalStateException: picker died @ "))
        assertTrue(!line.contains("\n"))
    }


    @Test
    fun `doctor creates focused prompts for failed checks without inventing missing-key faults`() {
        val report = Doctor.Report(
            time = "2026-12-11 01:00:00",
            appVersion = "0.1.0",
            device = "OnePlus",
            android = "16 (SDK 36)",
            micGranted = false,
            notificationsGranted = true,
            calendarGranted = true,
            engines = listOf(
                Doctor.EngineLine("NVIDIA", true, "nemotron", "probe error: DNS lookup failed"),
                Doctor.EngineLine("OpenAI", false, null, "not probed (no key)"),
            ),
            activeEngine = "no provider passed the live probe",
            recognitionTag = "ar-MA",
            wakeEnabled = true,
            readAloudEnabled = false,
            appLockEnabled = false,
            language = "ar",
            conversations = 1,
            messages = 2,
            facts = 0,
            dailyWeatherHour = null,
            recentErrors = listOf("[2026-12-11 00:59:00] ERROR Provider: DNS failed"),
            termuxInstalled = true,
            termuxPermissionGranted = false,
        )

        val prompts = Doctor.repairPrompts(report)
        assertTrue(prompts.any { it.first == "Provider: NVIDIA" && it.second.contains("DNS lookup failed") })
        assertTrue(prompts.any { it.first == "No active AI provider" })
        assertTrue(prompts.any { it.first == "Microphone permission" })
        assertTrue(prompts.any { it.first == "Wake listener stopped" })

        assertTrue(prompts.any { it.first == "Termux bridge permission" })
        val offlineReport = report.copy(
            networkAvailable = false,
            termuxInstalled = false,
            termuxPermissionGranted = false,
        )
        val offlinePrompts = Doctor.repairPrompts(offlineReport)
        assertTrue(offlinePrompts.any { it.first == "No validated network connection" })
        assertFalse(offlinePrompts.any { it.first == "Termux is not installed" })
        assertFalse(offlinePrompts.any { it.first == "Termux bridge permission" })
        assertTrue(prompts.any { it.first.startsWith("Recent logged error") })
        assertFalse(prompts.any { it.first == "Provider: OpenAI" })
        assertTrue(Doctor.format(report).contains("Detected issues and targeted repair prompts"))
    }


    @Test
    fun `provider probes time out instead of hanging the self-diagnostic`() {
        val engine = object : com.alba.ai.AiEngine {
            override val id = "slow"
            override val displayName = "Slow provider"
            override suspend fun probe(): Boolean {
                kotlinx.coroutines.delay(250)
                return true
            }
        }

        val result = kotlinx.coroutines.runBlocking {
            Doctor.probeEngine(engine, timeoutMs = 20)
        }
        assertEquals("probe timed out after 20ms", result)
    }


    @Test
    fun `doctor preserves provider-specific probe errors`() {
        val engine = object : com.alba.ai.AiEngine {
            override val id = "nvidia"
            override val displayName = "NVIDIA"
            override suspend fun probe(): Boolean = false
            override suspend fun probeDiagnostic(): String = "probe error: DNS lookup failed"
        }
        val result = kotlinx.coroutines.runBlocking {
            Doctor.probeEngine(engine, timeoutMs = 1_000)
        }
        assertEquals("probe error: DNS lookup failed", result)
    }

    @Test
    fun `the doctor report carries the facts he sends to Muse`() {
        val report = Doctor.Report(
            time = "2026-12-09 03:00:00",
            appVersion = "0.1.0",
            device = "OnePlus CPH2585",
            android = "15 (SDK 35)",
            micGranted = true,
            notificationsGranted = false,
            calendarGranted = true,
            engines = listOf(
                Doctor.EngineLine("Gemini", hasKey = true, model = "gemini-3.6-flash", probe = "answers ✓"),
                Doctor.EngineLine("OpenAI", hasKey = false, model = null, probe = "not probed (no key)"),
            ),
            activeEngine = "connected: gemini",
            recognitionTag = "ar-MA",
            wakeEnabled = false,
            readAloudEnabled = true,
            appLockEnabled = false,
            language = "ar",
            conversations = 3,
            messages = 41,
            facts = 5,
            dailyWeatherHour = 8,
            recentErrors = listOf("[2026-12-09 02:41:00] ERROR Voice: quota reached"),
        )
        val text = Doctor.format(report)
        assertTrue(text.contains("OnePlus CPH2585"))
        assertTrue(text.contains("Gemini: key ✓ · model gemini-3.6-flash — answers ✓"))
        assertTrue(text.contains("OpenAI: no key"))
        assertTrue(text.contains("3 conversations · 41 messages · 5 remembered facts"))
        assertTrue(text.contains("daily weather at 8:00"))
        assertTrue(text.contains("ERROR Voice: quota reached"))
    }
}
