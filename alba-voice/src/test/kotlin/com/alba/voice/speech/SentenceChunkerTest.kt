package com.alba.voice.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SentenceChunkerTest {

    @Test
    fun `first complete sentence is released before the reply ends`() {
        val chunker = SentenceChunker()
        assertEquals(
            emptyList<String>(),
            chunker.feed("أهلا يا حسن، أنا أسمعك"),
        )
        assertEquals(
            listOf("أهلا يا حسن، أنا أسمعك جيدا."),
            chunker.feed("أهلا يا حسن، أنا أسمعك جيدا. كيف أساعد"),
        )
        assertEquals(
            listOf("كيف أساعدك اليوم؟"),
            chunker.feed("أهلا يا حسن، أنا أسمعك جيدا. كيف أساعدك اليوم؟"),
        )
        assertNull(chunker.flush())
    }

    @Test
    fun `remainder without punctuation flushes at end`() {
        val chunker = SentenceChunker()
        chunker.feed("الجو اليوم جميل في فاس")
        assertEquals("الجو اليوم جميل في فاس", chunker.flush())
        assertNull(chunker.flush())
    }

    @Test
    fun `decimals and short shards do not split`() {
        val chunker = SentenceChunker()
        val text = "الحرارة 11.5 درجة. نعم."
        assertEquals(
            listOf("الحرارة 11.5 درجة."),
            chunker.feed(text),
        )
        assertEquals("نعم.", chunker.flush())
    }

    @Test
    fun `english sentences split on period and question mark`() {
        val chunker = SentenceChunker()
        assertEquals(
            listOf("Hello Hassan, I can hear you.", "How can I help?"),
            chunker.feed("Hello Hassan, I can hear you. How can I help?"),
        )
    }
}
