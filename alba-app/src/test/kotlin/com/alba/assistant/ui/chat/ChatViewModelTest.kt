package com.alba.assistant.ui.chat

import com.alba.memory.MessageAuthor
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
        viewModel.send("hello", "engine not connected", "needs approval", "rate limited")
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
        viewModel.send("   ", "engine not connected", "needs approval", "rate limited")
        assertTrue(viewModel.messages.value.isEmpty())
    }

    @Test
    fun `a rate limited engine becomes the short human sentence`() {
        val viewModel = ChatViewModel(
            replyProvider = com.alba.voice.speech.ReplyProvider {
                throw com.alba.ai.EngineException(com.alba.ai.RateLimits.RATE_LIMITED)
            },
        )
        viewModel.send("hello", "engine not connected", "needs approval", "rate limited")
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
        viewModel.send("question", "engine not connected", "needs approval", "rate limited")
        var messages = viewModel.messages.value
        assertEquals(2, messages.size)
        assertEquals("network is unreachable", messages[1].text)
        assertEquals(setOf(messages[1].id), viewModel.failedMessageIds.value)

        viewModel.retryFailed(messages[1].id, "engine not connected", "rate limited")

        messages = viewModel.messages.value
        assertEquals(2, messages.size)
        assertEquals("question", messages[0].text)
        assertEquals("real answer", messages[1].text)
        assertTrue(viewModel.failedMessageIds.value.isEmpty())
        assertEquals(2, attempts)
    }

    @Test
    fun `conversation accumulates in order`() {
        val viewModel = ChatViewModel()
        viewModel.send("one", "reply", "needs approval", "rate limited")
        viewModel.send("two", "reply", "needs approval", "rate limited")
        assertEquals(
            listOf("one", "reply", "two", "reply"),
            viewModel.messages.value.map { it.text },
        )
    }
}
