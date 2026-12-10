package com.alba.assistant.ui.chat

import com.alba.core.session.SessionManager
import com.alba.memory.InMemoryConversationStore
import com.alba.memory.MessageAuthor
import com.alba.voice.speech.ReplyProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private companion object {
        val STRINGS = ChatStrings(
            notConnected = "engine not connected",
            approval = "needs approval",
            rateLimited = "rate limited",
            searchNeedsGemini = "search needs gemini",
            visionNeedsEngine = "vision needs gemini",
            emptyReply = "empty reply",
        )
    }

    // The view model shares its messages through viewModelScope
    // (Dispatchers.Main); the test JVM has no Android Main, so
    // it runs unconfined here instead.
    @Before
    fun setMain() {
        Dispatchers.setMain(Dispatchers.Unconfined)
    }

    @After
    fun resetMain() {
        Dispatchers.resetMain()
    }

    @Test
    fun `sending a message appends the user message and the honest reply`() {
        val viewModel = ChatViewModel()
        viewModel.send("hello", STRINGS)
        val messages = viewModel.messages.value
        assertEquals(2, messages.size)
        assertEquals(MessageAuthor.USER, messages[0].author)
        assertEquals("hello", messages[0].text)
        assertEquals(MessageAuthor.ALBA, messages[1].author)
        assertEquals("engine not connected", messages[1].text)
    }

    @Test
    fun `blank messages are ignored`() {
        val viewModel = ChatViewModel()
        viewModel.send("   ", STRINGS)
        assertTrue(viewModel.messages.value.isEmpty())
    }

    @Test
    fun `a rate limited engine becomes the short human sentence`() {
        val viewModel = ChatViewModel(
            replyProvider = com.alba.voice.speech.ReplyProvider {
                throw com.alba.ai.EngineException(com.alba.ai.RateLimits.RATE_LIMITED)
            },
        )
        viewModel.send("hello", STRINGS)
        val messages = viewModel.messages.value
        assertEquals(2, messages.size)
        assertEquals("rate limited", messages[1].text)
    }

    @Test
    fun `a failed reply is retryable and the retry replaces it`() {
        var attempts = 0
        val viewModel = ChatViewModel(
            replyProvider = com.alba.voice.speech.ReplyProvider {
                attempts++
                if (attempts == 1) {
                    throw com.alba.ai.EngineException("network is unreachable")
                }
                "real answer"
            },
        )
        viewModel.send("question", STRINGS)
        var messages = viewModel.messages.value
        assertEquals(2, messages.size)
        assertEquals("network is unreachable", messages[1].text)
        assertEquals(setOf(messages[1].id), viewModel.failedMessageIds.value)

        viewModel.retryFailed(messages[1].id, STRINGS)

        messages = viewModel.messages.value
        assertEquals(2, messages.size)
        assertEquals("question", messages[0].text)
        assertEquals("real answer", messages[1].text)
        assertTrue(viewModel.failedMessageIds.value.isEmpty())
        assertEquals(2, attempts)
    }

    @Test
    fun `an attachment send shows the file name and returns the provider answer`() {
        val sessionManager = SessionManager()
        val store = InMemoryConversationStore()
        var seen: PendingAttachment? = null
        val viewModel = ChatViewModel(
            sessionManager = sessionManager,
            conversationStore = store,
            replyProvider = ReplyProvider { "unused" },
            attachmentProvider = { attachment ->
                seen = attachment
                "I see a cat"
            },
        )
        sessionManager.resumeSession("s1")

        viewModel.sendWithAttachment(
            "شنو هذا؟",
            PendingAttachment.BinaryFile("cat.png", "image/png", "QUJD"),
            STRINGS,
        )

        val messages = store.messages("s1")
        assertEquals(2, messages.size)
        assertEquals("شنو هذا؟\n📎 cat.png", messages[0].text)
        assertEquals("I see a cat", messages[1].text)
        assertEquals("cat.png", seen?.name)
    }

    @Test
    fun `a streamed reply fills one bubble progressively`() {
        val sessionManager = SessionManager()
        val store = InMemoryConversationStore()
        val viewModel = ChatViewModel(
            sessionManager = sessionManager,
            conversationStore = store,
            replyProvider = ReplyProvider { "unused" },
            streamingProvider = { onText ->
                onText("Hel")
                onText("Hello")
                true
            },
        )
        sessionManager.resumeSession("s1")

        viewModel.send("hi", STRINGS)

        val messages = store.messages("s1")
        assertEquals(2, messages.size)
        assertEquals("Hello", messages[1].text)
        assertTrue(viewModel.failedMessageIds.value.isEmpty())
    }

    @Test
    fun `when streaming declines the whole reply fills the same bubble`() {
        val sessionManager = SessionManager()
        val store = InMemoryConversationStore()
        val viewModel = ChatViewModel(
            sessionManager = sessionManager,
            conversationStore = store,
            replyProvider = ReplyProvider { "whole answer" },
            streamingProvider = { false },
        )
        sessionManager.resumeSession("s1")

        viewModel.send("hi", STRINGS)

        val messages = store.messages("s1")
        assertEquals(2, messages.size)
        assertEquals("whole answer", messages[1].text)
    }

    @Test
    fun `conversation accumulates in order`() {
        val viewModel = ChatViewModel()
        viewModel.send("one", STRINGS.copy(notConnected = "reply"))
        viewModel.send("two", STRINGS.copy(notConnected = "reply"))
        assertEquals(
            listOf("one", "reply", "two", "reply"),
            viewModel.messages.value.map { it.text },
        )
    }

    @Test
    fun `an approval decision reaches the broker on the view model scope`() = runBlocking {
        // The 2026-12-10 dead-buttons bug: decisions were
        // launched on the chat screen's composition scope,
        // which dies on first navigation while this view
        // model lives on — every later Approve/Deny silently
        // did nothing. With the broker wired, the decision
        // must land through viewModelScope alone.
        val broker = com.alba.core.approval.ApprovalBroker()
        val vm = ChatViewModel(
            sessionManager = SessionManager(),
            conversationStore = InMemoryConversationStore(),
            pendingApprovals = broker.pending,
            approvalBroker = broker,
        )
        val decision = async {
            broker.request("task-1", "Daily weather routine", "every day at 07:00")
        }
        // Let the request register, then decide through the VM.
        var pending = broker.pending.value
        var guard = 0
        while (pending.isEmpty() && guard++ < 100) {
            delay(10)
            pending = broker.pending.value
        }
        assertEquals(1, pending.size)
        vm.decideApproval(pending.single().id, approved = true)
        assertEquals(
            com.alba.core.approval.ApprovalDecision.APPROVED,
            withTimeout(5_000) { decision.await() },
        )
    }
}
