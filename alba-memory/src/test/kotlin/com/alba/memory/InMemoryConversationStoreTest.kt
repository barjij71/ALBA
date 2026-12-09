package com.alba.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryConversationStoreTest {

    private fun message(id: String, sessionId: String, text: String) = ChatMessage(
        id = id,
        sessionId = sessionId,
        author = MessageAuthor.USER,
        text = text,
        timestampEpochMs = 0L,
    )

    @Test
    fun `a fresh session has no messages`() {
        val store = InMemoryConversationStore()
        assertTrue(store.messages("s1").isEmpty())
    }

    @Test
    fun `append preserves insertion order`() {
        val store = InMemoryConversationStore()
        store.append(message("1", "s1", "first"))
        store.append(message("2", "s1", "second"))
        assertEquals(listOf("first", "second"), store.messages("s1").map { it.text })
    }

    @Test
    fun `sessions are isolated from each other`() {
        val store = InMemoryConversationStore()
        store.append(message("1", "s1", "for one"))
        store.append(message("2", "s2", "for two"))
        assertEquals(listOf("for one"), store.messages("s1").map { it.text })
        assertEquals(listOf("for two"), store.messages("s2").map { it.text })
    }

    @Test
    fun `observe emits the current list and updates on append`() {
        val store = InMemoryConversationStore()
        val flow = store.observe("s1")
        assertTrue(flow.value.isEmpty())
        store.append(message("1", "s1", "hello"))
        assertEquals(listOf("hello"), flow.value.map { it.text })
    }

    @Test
    fun `updateMessageText rewrites one message in place`() {
        val store = InMemoryConversationStore()
        store.append(message("1", "s1", ""))
        store.append(message("2", "s1", "his"))
        store.updateMessageText("s1", "1", "Hello")
        assertEquals(listOf("Hello", "his"), store.messages("s1").map { it.text })
        // An unknown id changes nothing.
        store.updateMessageText("s1", "nope", "ghost")
        assertEquals(listOf("Hello", "his"), store.messages("s1").map { it.text })
    }

    @Test
    fun `clear removes only that session's messages`() {
        val store = InMemoryConversationStore()
        store.append(message("1", "s1", "a"))
        store.append(message("2", "s2", "b"))
        store.clear("s1")
        assertTrue(store.messages("s1").isEmpty())
        assertEquals(1, store.messages("s2").size)
    }
}
