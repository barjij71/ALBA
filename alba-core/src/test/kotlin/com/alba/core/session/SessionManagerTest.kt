package com.alba.core.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionManagerTest {

    @Test
    fun `no session exists before one is started`() {
        val manager = SessionManager(idGenerator = { "id-1" }, clock = { 1000L })
        assertNull(manager.currentSession.value)
    }

    @Test
    fun `startNewSession creates a session with the generated id and clock time`() {
        val manager = SessionManager(idGenerator = { "id-1" }, clock = { 1000L })
        val session = manager.startNewSession()
        assertEquals("id-1", session.id)
        assertEquals(1000L, session.startedAtEpochMs)
        assertEquals(session, manager.currentSession.value)
    }

    @Test
    fun `requireCurrentSession creates one session and then reuses it`() {
        var counter = 0
        val manager = SessionManager(idGenerator = { "id-${++counter}" }, clock = { 5L })
        val first = manager.requireCurrentSession()
        val second = manager.requireCurrentSession()
        assertEquals(first, second)
        assertEquals(1, counter)
    }

    @Test
    fun `starting a new session replaces the previous one with a different id`() {
        var counter = 0
        val manager = SessionManager(idGenerator = { "id-${++counter}" }, clock = { 5L })
        val first = manager.startNewSession()
        val second = manager.startNewSession()
        assertNotEquals(first.id, second.id)
        assertEquals(second, manager.currentSession.value)
    }

    @Test
    fun `endCurrentSession clears the active session`() {
        val manager = SessionManager(idGenerator = { "id-1" }, clock = { 5L })
        manager.startNewSession()
        manager.endCurrentSession()
        assertNull(manager.currentSession.value)
    }

    @Test
    fun `resuming an earlier session makes it current with its own id`() {
        val manager = SessionManager(idGenerator = { "generated" }, clock = { 99L })
        val resumed = manager.resumeSession("earlier-id")
        assertEquals("earlier-id", resumed.id)
        assertEquals("earlier-id", manager.requireCurrentSession().id)
        assertEquals("earlier-id", manager.currentSession.value?.id)
    }
}
