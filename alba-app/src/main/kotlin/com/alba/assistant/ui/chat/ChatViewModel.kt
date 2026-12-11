package com.alba.assistant.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alba.ai.EngineException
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
/** A file he attached to a chat message, loaded and ready. */
sealed interface PendingAttachment {
    val name: String

    /** A readable text file; rides as context for any engine. */
    data class TextFile(
        override val name: String,
        val content: String,
    ) : PendingAttachment

    /** An image or PDF; goes to Gemini's eyes as inline data. */
    data class BinaryFile(
        override val name: String,
        val mimeType: String,
        val base64: String,
    ) : PendingAttachment
}

/** The localized sentences the chat flow needs from the UI. */
data class ChatStrings(
    val notConnected: String,
    val approval: String,
    val rateLimited: String,
    val searchNeedsGemini: String,
    val visionNeedsEngine: String,
    val emptyReply: String,
)

class ChatViewModel(
    private val sessionManager: SessionManager = SessionManager(),
    private val conversationStore: ConversationStore = InMemoryConversationStore(),
    private val replyProvider: ReplyProvider? = null,
    private val attachmentProvider: (suspend (PendingAttachment) -> String)? = null,
    private val streamingProvider: (suspend (suspend (String) -> Unit) -> Boolean)? = null,
    private val replySpeaker: (suspend (String) -> Unit)? = null,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clock: () -> Long = { System.currentTimeMillis() },
    /** ALBA's approval boundary, surfaced as cards in this chat. */
    val pendingApprovals: StateFlow<List<com.alba.core.approval.PendingApproval>> =
        MutableStateFlow(emptyList()),
    private val onApprovalDecision: (String, Boolean) -> Unit = { _, _ -> },
    /**
     * The broker itself, when wired: decisions are launched
     * on viewModelScope — NEVER on a composition scope. The
     * old wiring captured the chat screen's
     * rememberCoroutineScope in this view model's factory;
     * that scope dies the first time he navigates away, while
     * this view model (kept by the back stack) lives on — so
     * every Approve/Deny after any navigation silently
     * launched into a cancelled scope and the card never
     * resolved (his phone, 2026-12-10 01:24; reproduced on
     * the rig the same night: first visit approves, revisit
     * is dead).
     */
    private val approvalBroker: com.alba.core.approval.ApprovalBroker? = null,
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
                            // A failed approved task must say so in
                            // chat with its real reason — silence
                            // after approval read as a hang on
                            // Hassan's phone (2026-12-11, Termux).
                            com.alba.core.task.TaskState.FAILED -> {
                                reported.add(task.id)
                                append(
                                    task.sessionId,
                                    MessageAuthor.ALBA,
                                    task.detail ?: task.resultText
                                        ?: approvalDeniedReply,
                                )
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
        val broker = approvalBroker
        if (broker != null) {
            viewModelScope.launch {
                broker.decide(
                    approvalId,
                    if (approved) {
                        com.alba.core.approval.ApprovalDecision.APPROVED
                    } else {
                        com.alba.core.approval.ApprovalDecision.DENIED
                    },
                )
            }
        } else {
            onApprovalDecision(approvalId, approved)
        }
    }

    private val _failedMessageIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Replies that landed as failures (no engine, rate limit,
     * provider error) — the UI offers a retry on exactly these.
     * A parked-for-approval reply is NOT a failure.
     */
    val failedMessageIds: StateFlow<Set<String>> = _failedMessageIds.asStateFlow()

    private val _isGenerating = MutableStateFlow(false)

    /** True while her reply is being generated (Master Prompt P1). */
    val isGenerating: StateFlow<Boolean> = _isGenerating.asStateFlow()

    private var replyJob: kotlinx.coroutines.Job? = null

    /**
     * Stops generation for real: the reply coroutine is
     * cancelled, the streaming placeholder is removed by its
     * own cancellation path, and nothing is written as her
     * answer. A task already parked at approval is untouched
     * — it still awaits his decision.
     */
    fun stopGeneration() {
        replyJob?.cancel()
        replyJob = null
        _isGenerating.value = false
    }

    private fun launchReply(block: suspend () -> Unit) {
        replyJob?.cancel()
        _isGenerating.value = true
        replyJob = viewModelScope.launch {
            try {
                block()
            } finally {
                _isGenerating.value = false
            }
        }
    }

    /**
     * Retries a failed reply: the error bubble is removed and
     * his last message is answered again. If it fails again,
     * the new error bubble is itself retryable.
     */
    fun retryFailed(messageId: String, strings: ChatStrings) {
        val provider = replyProvider ?: return
        val message = messages.value.firstOrNull { it.id == messageId } ?: return
        if (message.id !in _failedMessageIds.value) return
        val sessionId = message.sessionId
        conversationStore.removeMessage(sessionId, messageId)
        _failedMessageIds.value = _failedMessageIds.value - messageId
        launchReply {
            val (reply, failed) = answerOrFailure(strings) { provider.replyTo("") }
            val appended = append(sessionId, MessageAuthor.ALBA, reply)
            if (failed) {
                _failedMessageIds.value = _failedMessageIds.value + appended.id
            } else {
                speakReply(reply)
            }
        }
    }

    /**
     * Regenerates her last reply (Phase 9 §8): the reply is
     * removed and his last message is answered again, through
     * the same whole-reply path retry uses. Failed replies
     * keep their own retry; user messages never regenerate.
     */
    fun regenerateLast(strings: ChatStrings) {
        val provider = replyProvider ?: return
        val sessionId = sessionManager.requireCurrentSession().id
        val last = messages.value.lastOrNull { it.sessionId == sessionId } ?: return
        if (last.author != MessageAuthor.ALBA) return
        if (last.id in _failedMessageIds.value) return
        conversationStore.removeMessage(sessionId, last.id)
        launchReply {
            val (reply, failed) = answerOrFailure(strings) { provider.replyTo("") }
            val appended = append(sessionId, MessageAuthor.ALBA, reply)
            if (failed) {
                _failedMessageIds.value = _failedMessageIds.value + appended.id
            } else {
                speakReply(reply)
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
                probe().also { status ->
                    // Into her black box: the next log he sends
                    // shows WHICH engine was answering, so a
                    // silent fall to a slow engine is visible.
                    when (status) {
                        is EngineStatus.Connected ->
                            com.alba.assistant.diag.AlbaLog.info(
                                "Engine",
                                "answering with ${status.engineId}",
                            )
                        EngineStatus.NoEngineConnected ->
                            com.alba.assistant.diag.AlbaLog.warn(
                                "Engine",
                                "no engine connected",
                            )
                    }
                }
            } catch (e: Exception) {
                EngineStatus.NoEngineConnected
            }
        }
    }

    fun send(text: String, strings: ChatStrings) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val sessionId = sessionManager.requireCurrentSession().id
        append(sessionId, MessageAuthor.USER, trimmed)
        val provider = replyProvider
        if (provider == null) {
            append(sessionId, MessageAuthor.ALBA, strings.notConnected)
            return
        }
        launchReply {
            val streamer = streamingProvider
            if (streamer != null) {
                streamIntoPlaceholder(sessionId, trimmed, strings, streamer)
            } else {
                val (reply, failed) = answerOrFailure(strings) { provider.replyTo(trimmed) }
                val appended = append(sessionId, MessageAuthor.ALBA, reply)
                if (failed) {
                    _failedMessageIds.value = _failedMessageIds.value + appended.id
                } else {
                    speakReply(reply)
                }
            }
        }
    }

    /**
     * Streams her reply into a placeholder bubble that fills
     * as she generates. When the streaming path declines (a
     * non-streaming engine is routed), the placeholder is
     * filled by the whole-reply path instead — same bubble,
     * same failure mapping, nothing lost.
     */
    private suspend fun streamIntoPlaceholder(
        sessionId: String,
        trimmed: String,
        strings: ChatStrings,
        streamer: suspend (suspend (String) -> Unit) -> Boolean,
    ) {
        val placeholder = append(sessionId, MessageAuthor.ALBA, "")
        var finalText = ""
        try {
            val handled = streamer { text ->
                finalText = text
                conversationStore.updateMessageText(sessionId, placeholder.id, text)
            }
            if (!handled) {
                val provider = replyProvider ?: throw EngineException(AppGraph.NO_ENGINE_CONNECTED)
                finalText = provider.replyTo(trimmed)
                conversationStore.updateMessageText(sessionId, placeholder.id, finalText)
            }
            if (finalText.isBlank()) {
                // Same honesty as the whole-reply path: an
                // empty stream is a failed turn with the
                // retry offered — never a bare bubble, and
                // never the "not connected" sentence (the
                // engine IS connected; it answered nothing).
                com.alba.assistant.diag.AlbaLog.warn("Chat", "engine returned an empty reply")
                conversationStore.updateMessageText(sessionId, placeholder.id, strings.emptyReply)
                _failedMessageIds.value = _failedMessageIds.value + placeholder.id
            } else {
                speakReply(finalText)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A cancelled turn is never written into the
            // conversation — and that now includes the empty
            // placeholder: it is persisted the moment it is
            // appended, so a process death while a tool sat
            // parked at the approval gate left a permanent
            // empty bubble on his phone (2026-12-10, 01:24).
            // Remove it on the way out; the task itself still
            // reports its real outcome when decided.
            conversationStore.removeMessage(sessionId, placeholder.id)
            throw e
        } catch (e: Exception) {
            val (mapped, failed) = failureText(e, strings)
            conversationStore.updateMessageText(sessionId, placeholder.id, mapped)
            if (failed) {
                _failedMessageIds.value = _failedMessageIds.value + placeholder.id
            }
        }
    }

    /**
     * Sends his words with a file attached. His stored message
     * shows the attachment's name, so the conversation reads
     * honestly later; the file itself rides to the provider.
     */
    fun sendWithAttachment(text: String, attachment: PendingAttachment, strings: ChatStrings) {
        val provider = attachmentProvider ?: return
        val sessionId = sessionManager.requireCurrentSession().id
        val trimmed = text.trim()
        val shown = if (trimmed.isEmpty()) {
            "📎 ${attachment.name}"
        } else {
            "$trimmed\n📎 ${attachment.name}"
        }
        append(sessionId, MessageAuthor.USER, shown)
        launchReply {
            val (reply, failed) = answerOrFailure(strings) { provider(attachment) }
            val appended = append(sessionId, MessageAuthor.ALBA, reply)
            if (failed) {
                _failedMessageIds.value = _failedMessageIds.value + appended.id
            } else {
                speakReply(reply)
            }
        }
    }

    /**
     * Runs one answer call and maps its failure to the honest
     * localized sentence — a parked approval is a state, not
     * a failure; everything else is retryable.
     */
    private suspend fun answerOrFailure(
        strings: ChatStrings,
        call: suspend () -> String,
    ): Pair<String, Boolean> = try {
        val reply = call()
        if (reply.isBlank()) {
            // An engine that answers with NOTHING (an empty
            // candidate happens — his phone showed a bare
            // timestamp bubble, 2026-12-09) is a failed turn,
            // not a message: say so honestly, offer the retry,
            // and leave the evidence in her log.
            com.alba.assistant.diag.AlbaLog.warn("Chat", "engine returned an empty reply")
            strings.emptyReply to true
        } else {
            reply to false
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        // A cancelled turn (leaving the screen mid-reply) is
        // not an answer — never write it into the conversation.
        throw e
    } catch (e: Exception) {
        // Into her black box before it becomes a sentence:
        // a parked approval is routine; anything else is a
        // failure Muse will want to see verbatim.
        if (e.message == AppGraph.TOOL_APPROVAL_REQUIRED) {
            com.alba.assistant.diag.AlbaLog.info("Chat", "a tool parked for approval")
        } else {
            com.alba.assistant.diag.AlbaLog.error("Chat", "reply failed", e)
        }
        failureText(e, strings)
    }

    /** Maps one failure to its honest sentence + retryable flag. */
    private fun failureText(e: Exception, strings: ChatStrings): Pair<String, Boolean> =
        when {
            e.message == AppGraph.TOOL_APPROVAL_REQUIRED -> strings.approval to false
            e.message == AppGraph.NO_ENGINE_CONNECTED -> strings.notConnected to true
            e.message == AppGraph.SEARCH_NEEDS_GEMINI -> strings.searchNeedsGemini to true
            e.message == AppGraph.VISION_NEEDS_ENGINE -> strings.visionNeedsEngine to true
            e.message == com.alba.ai.RateLimits.RATE_LIMITED -> strings.rateLimited to true
            // A provider's raw "…API key is not configured"
            // must never reach his screen as an English error
            // dump (his phone, 2026-12-09, on an attached
            // image): the honest sentence names the remedy —
            // the key, in Settings, Providers.
            e.message?.endsWith("API key is not configured") == true ->
                strings.visionNeedsEngine to true
            else -> (e.message ?: strings.notConnected) to true
        }

    /** Speaks a finished reply when the read-aloud voice is wired. */
    private fun speakReply(text: String) {
        val speaker = replySpeaker ?: return
        viewModelScope.launch {
            try {
                speaker(text)
            } catch (e: Exception) {
                // A voice failure never touches the written reply.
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
