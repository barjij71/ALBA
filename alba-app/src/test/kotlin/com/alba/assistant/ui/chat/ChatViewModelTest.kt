package com.alba.assistant.ui.chat

import com.alba.memory.MessageAuthor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatViewModelTest {

    @Test
    fun `sending a message appends the user message and the honest reply`() {
        val viewModel = ChatViewModel()
        viewModel.send("hello", "engine not connected", "needs approval")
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
        viewModel.send("   ", "engine not connected", "needs approval")
        assertTrue(viewModel.messages.value.isEmpty())
    }

    @Test
    fun `conversation accumulates in order`() {
        val viewModel = ChatViewModel()
        viewModel.send("one", "reply", "needs approval")
        viewModel.send("two", "reply", "needs approval")
        assertEquals(
            listOf("one", "reply", "two", "reply"),
            viewModel.messages.value.map { it.text },
        )
    }
}
