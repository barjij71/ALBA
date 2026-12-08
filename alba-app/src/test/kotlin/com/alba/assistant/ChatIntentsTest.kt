package com.alba.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 2 intents: web search and link summarization are
 * recognized in his words — Darija first — and never from a
 * bare link or a plain statement.
 */
class ChatIntentsTest {

    @Test
    fun `search requests are recognized across his languages`() {
        assertTrue(ChatIntents.isSearchRequest("ابحث لي عن آخر أخبار الذكاء الاصطناعي"))
        assertTrue(ChatIntents.isSearchRequest("دور على موعد المباراة"))
        assertTrue(ChatIntents.isSearchRequest("search for the match date"))
        assertTrue(ChatIntents.isSearchRequest("cherche les horaires du train"))
    }

    @Test
    fun `plain conversation is not a search`() {
        assertFalse(ChatIntents.isSearchRequest("كيفاش نهارك اليوم؟"))
        assertFalse(ChatIntents.isSearchRequest("أنا غادي نخرج دابا"))
    }

    @Test
    fun `a summary request yields its url`() {
        assertEquals(
            "https://example.com/article",
            ChatIntents.summarizeTarget("لخص لي هاد الرابط https://example.com/article"),
        )
        assertEquals(
            "https://example.com/x",
            ChatIntents.summarizeTarget("summarize https://example.com/x."),
        )
    }

    @Test
    fun `a bare link or a summaryless ask yields nothing`() {
        assertNull(ChatIntents.summarizeTarget("https://example.com/article"))
        assertNull(ChatIntents.summarizeTarget("لخص لي الدرس"))
    }
}
