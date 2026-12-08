package com.alba.assistant.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alba.ai.EngineStatus
import com.alba.assistant.AppGraph
import com.alba.core.session.SessionManager
import com.alba.memory.ChatMessage
import com.alba.memory.ConversationStore
import com.alba.memory.InMemoryConversationStore
import com.alba.memory.MessageAuthor
import com.alba.voice.speech.ReplyProvider
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Chat state.
 *
 * Sending appends the user's message at once. When a
 * [replyProvider] is wired (the app's engine graph), ALBA's
 * reply is the engine's real answer; a provider failure lands
 * in the conversation as itself — the not-connected text only
 * when no engine truly answers, the provider's own error
 * otherwise. With no provider wired, the honest not-connected
 * reply is appended synchronously, exactly as Phase 0 behaved.
 *
 * The visible conversation follows the SessionManager's
 * current session, so resuming an earlier conversation from
 * the history list rebinds this screen to it at once.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ChatViewModel(
    private val sessionManager: SessionManager = SessionManager(),
    private val conversationStore: ConversationStore = InMemoryConversationStore(),
    private val replyProvider: ReplyProvider? = null,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** ALBA's approval boundary, surfaced as cards in this chat. */
    val pendingApprovals: StateFlow<List<com.alba.core.approval.PendingApproval>> =
        MutableStateFlow(emptyList()),
    private val onApprovalDecision: (String, Boolean) -> Unit = { _, _ -> },
    /** The management engine's tasks, watched for approved results. */
    private val taskStates: StateFlow<List<com.alba.core.task.AlbaTask>> =
        MutableStateFlow(emptyList()),
    private val approvalDeniedReply: String = "approval denied",
) : ViewModel() {

    /** The current session's messages; rebinds on session switches. */
    val messages: StateFlow<List<ChatMessage>> = sessionManager.currentSession
        .filterNotNull()
        .flatMapLatest { session -> conversationStore.observe(session.id) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        // A task that parked at the approval gate and then ran
        // (or was denied) reports its outcome INTO the
        // conversation it was asked in — even if he has since
        // switched to another one.
        viewModelScope.launch {
            val awaiting = mutableSetOf<String>()
            val reported = mutableSetOf<String>()
            taskStates.collect { tasks ->
                for (task in tasks) {
                    if (task.state == com.alba.core.task.TaskState.WAITING_APPROVAL) {
                        awaiting.add(task.id)
                    }
                    if (task.id in awaiting && task.id !in reported) {
                        when (task.state) {
                            com.alba.core.task.TaskState.COMPLETED -> {
                                reported.add(task.id)
                                task.resultText?.let {
                                    append(task.sessionId, MessageAuthor.ALBA, it)
                                }
                            }
                            com.alba.core.task.TaskState.CANCELLED -> {
                                reported.add(task.id)
                                append(task.sessionId, MessageAuthor.ALBA, approvalDeniedReply)
                            }
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

    /** The user's decision on one approval card. */
    fun decideApproval(approvalId: String, approved: Boolean) {
        onApprovalDecision(approvalId, approved)
    }

    private val _failedMessageIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Replies that landed as failures (no engine, rate limit,
     * provider error) — the UI offers a retry on exactly these.
     * A parked-for-approval reply is NOT a failure.
     */
    val failedMessageIds: StateFlow<Set<String>> = _failedMessageIds.asStateFlow()

    /**
     * Retries a failed reply: the error bubble is removed and
     * his last message is answered again. If it fails again,
     * the new error bubble is itself retryable.
     */
    fun retryFailed(
        messageId: String,
        engineNotConnectedReply: String,
        rateLimitedReply: String,
    ) {
        val provider = replyProvider ?: return
        val message = messages.value.firstOrNull { it.id == messageId } ?: return
        if (message.id !in _failedMessageIds.value) return
        val sessionId = message.sessionId
        conversationStore.removeMessage(sessionId, messageId)
        _failedMessageIds.value = _failedMessageIds.value - messageId
        viewModelScope.launch {
            var failed = false
            val reply = try {
                provider.replyTo("")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                when (e.message) {
                    AppGraph.NO_ENGINE_CONNECTED -> engineNotConnectedReply
                    com.alba.ai.RateLimits.RATE_LIMITED -> rateLimitedReply
                    else -> e.message ?: engineNotConnectedReply
                }
            }
            val appended = append(sessionId, MessageAuthor.ALBA, reply)
            if (failed) {
                _failedMessageIds.value = _failedMessageIds.value + appended.id
            }
        }
    }

    private val _engineStatus = MutableStateFlow<EngineStatus>(EngineStatus.NoEngineConnected)

    /** Last probed engine status; the header shows this, not a claim. */
    val engineStatus: StateFlow<EngineStatus> = _engineStatus.asStateFlow()

    /** Re-probes the engines (via the caller's router status) on demand. */
    fun refreshEngineStatus(probe: suspend () -> EngineStatus) {
        viewModelScope.launch {
            _engineStatus.value = try {
                probe()
            } catch (e: Exception) {
                EngineStatus.NoEngineConnected
            }
        }
    }

    fun send(
        text: String,
        engineNotConnectedReply: String,
        toolApprovalReply: String,
        rateLimitedReply: String,
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val sessionId = sessionManager.requireCurrentSession().id
        append(sessionId, MessageAuthor.USER, trimmed)
        val provider = replyProvider
        if (provider == null) {
            append(sessionId, MessageAuthor.ALBA, engineNotConnectedReply)
            return
        }
        viewModelScope.launch {
            var failed = false
            val reply = try {
                provider.replyTo(trimmed)
            } catch (e: kotlinx.coroutines.CancellationException) {
                // A cancelled turn (leaving the screen mid-reply)
                // is not an answer — never write it into the
                // conversation as one.
                throw e
            } catch (e: Exception) {
                when (e.message) {
                    AppGraph.TOOL_APPROVAL_REQUIRED -> toolApprovalReply
                    AppGraph.NO_ENGINE_CONNECTED -> {
                        failed = true
                        engineNotConnectedReply
                    }
                    com.alba.ai.RateLimits.RATE_LIMITED -> {
                        failed = true
                        rateLimitedReply
                    }
                    else -> {
                        failed = true
                        e.message ?: engineNotConnectedReply
                    }
                }
            }
            val appended = append(sessionId, MessageAuthor.ALBA, reply)
            if (failed) {
                _failedMessageIds.value = _failedMessageIds.value + appended.id
            }
        }
    }

    private fun append(sessionId: String, author: MessageAuthor, text: String): ChatMessage {
        val message = ChatMessage(
            id = idGenerator(),
            sessionId = sessionId,
            author = author,
            text = text,
            timestampEpochMs = clock(),
        )
        conversationStore.append(message)
        return message
    }
}
