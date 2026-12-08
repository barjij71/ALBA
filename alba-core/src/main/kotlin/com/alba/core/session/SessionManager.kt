package com.alba.core.session

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A single conversation session held by ALBA's management engine. */
data class Session(
    val id: String,
    val startedAtEpochMs: Long,
)

/**
 * Creates and holds the current conversation session.
 *
 * Phase 0 scope: exactly one active session at a time, created lazily on
 * first use or explicitly via [startNewSession]. Persistence arrives with
 * alba-memory's Phase 4 work; this class owns identity, not storage.
 */
class SessionManager(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val _currentSession = MutableStateFlow<Session?>(null)
    val currentSession: StateFlow<Session?> = _currentSession.asStateFlow()

    /** Starts a brand-new session, replacing any previous one, and returns it. */
    fun startNewSession(): Session {
        val session = Session(id = idGenerator(), startedAtEpochMs = clock())
        _currentSession.value = session
        return session
    }

    /** Returns the active session, creating one if none exists yet. */
    fun requireCurrentSession(): Session = _currentSession.value ?: startNewSession()

    /**
     * Makes an earlier session the current one again — the
     * history list's resume. The id is the identity; the stored
     * conversation under it is untouched.
     */
    fun resumeSession(id: String): Session {
        val session = Session(id = id, startedAtEpochMs = clock())
        _currentSession.value = session
        return session
    }

    /** Ends the active session, if any. */
    fun endCurrentSession() {
        _currentSession.value = null
    }
}
