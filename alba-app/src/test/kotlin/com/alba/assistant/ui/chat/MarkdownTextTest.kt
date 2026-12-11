package com.alba.assistant.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTextTest {

    @Test
    fun `bold and inline code are segmented, words preserved`() {
        val segments = MarkdownText.parse("Say **hello** and run `ls -la` now")
        assertEquals(
            listOf(
                MarkdownText.Segment(MarkdownText.Kind.PLAIN, "Say "),
                MarkdownText.Segment(MarkdownText.Kind.BOLD, "hello"),
                MarkdownText.Segment(MarkdownText.Kind.PLAIN, " and run "),
                MarkdownText.Segment(MarkdownText.Kind.CODE, "ls -la"),
                MarkdownText.Segment(MarkdownText.Kind.PLAIN, " now"),
            ),
            segments,
        )
    }

    @Test
    fun `headings bullets and code blocks parse`() {
        val segments = MarkdownText.parse("# Title\n- one\n- two\n```\ncode line\n```")
        assertTrue(segments.any { it.kind == MarkdownText.Kind.HEADING && it.text == "Title" })
        assertEquals(2, segments.count { it.kind == MarkdownText.Kind.BULLET })
        assertTrue(segments.any { it.kind == MarkdownText.Kind.CODE_BLOCK && it.text == "code line" })
    }

    @Test
    fun `unclosed markers stay literal`() {
        val segments = MarkdownText.parse("a **broken and `open")
        assertEquals("a **broken and `open", segments.joinToString("") { it.text })
    }
}
