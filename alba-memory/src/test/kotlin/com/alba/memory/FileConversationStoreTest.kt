package com.alba.memory

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileConversationStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun message(id: String, session: String, text: String, author: MessageAuthor = MessageAuthor.USER) =
        ChatMessage(
            id = id,
            sessionId = session,
            author = author,
            text = text,
            timestampEpochMs = 1_700_000_000_000L,
        )

    @Test
    fun `messages survive a new store over the same directory`() {
        val dir = folder.newFolder("conversations")
        val first = FileConversationStore(dir)
        first.append(message("1", "s1", "hello"))
        first.append(message("2", "s1", "مرحبا بالدارجة", MessageAuthor.ALBA))

        val second = FileConversationStore(dir)
        val loaded = second.messages("s1")
        assertEquals(listOf("1", "2"), loaded.map { it.id })
        assertEquals("مرحبا بالدارجة", loaded[1].text)
        assertEquals(MessageAuthor.ALBA, loaded[1].author)
    }

    @Test
    fun `removeMessage deletes one message and the removal survives reload`() {
        val dir = folder.newFolder("conversations")
        val store = FileConversationStore(dir)
        store.append(message("1", "s1", "question"))
        store.append(message("2", "s1", "failed reply", MessageAuthor.ALBA))
        store.append(message("3", "s1", "later", MessageAuthor.ALBA))

        store.removeMessage("s1", "2")
        assertEquals(listOf("1", "3"), store.messages("s1").map { it.id })

        val reloaded = FileConversationStore(dir)
        assertEquals(listOf("1", "3"), reloaded.messages("s1").map { it.id })

        // Removing an unknown id changes nothing.
        store.removeMessage("s1", "nope")
        assertEquals(listOf("1", "3"), store.messages("s1").map { it.id })
    }

    @Test
    fun `tabs newlines and backslashes round-trip exactly`() {
        val dir = folder.newFolder("conversations")
        val tricky = "a\tb\nc\\d\r\ne"
        FileConversationStore(dir).append(message("1", "s1", tricky))
        val loaded = FileConversationStore(dir).messages("s1")
        assertEquals(tricky, loaded.single().text)
    }

    @Test
    fun `sessions are isolated and listed`() {
        val dir = folder.newFolder("conversations")
        val store = FileConversationStore(dir)
        store.append(message("1", "alpha", "one"))
        store.append(message("2", "beta", "two"))
        assertEquals(listOf("one"), store.messages("alpha").map { it.text })
        assertEquals(listOf("alpha", "beta"), store.listSessions())
    }

    @Test
    fun `clear deletes the log and the session reloads empty`() {
        val dir = folder.newFolder("conversations")
        val store = FileConversationStore(dir)
        store.append(message("1", "s1", "gone soon"))
        store.clear("s1")
        assertTrue(store.messages("s1").isEmpty())
        assertTrue(FileConversationStore(dir).messages("s1").isEmpty())
        assertTrue(store.listSessions().isEmpty())
    }

    @Test
    fun `a corrupt line is skipped and the rest still loads`() {
        val dir = folder.newFolder("conversations")
        val store = FileConversationStore(dir)
        store.append(message("1", "s1", "good one"))
        File(dir, "s1.chatlog").appendText("not a valid line\n")
        store.append(message("2", "s1", "good two"))

        val loaded = FileConversationStore(dir).messages("s1")
        assertEquals(listOf("good one", "good two"), loaded.map { it.text })
    }

    @Test
    fun `observe emits appended messages in order`() {
        val dir = folder.newFolder("conversations")
        val store = FileConversationStore(dir)
        store.append(message("1", "s1", "first"))
        store.append(message("2", "s1", "second"))
        assertEquals(
            listOf("first", "second"),
            store.observe("s1").value.map { it.text },
        )
    }
}
