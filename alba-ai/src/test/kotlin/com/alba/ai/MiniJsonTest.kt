package com.alba.ai

import com.alba.ai.json.MiniJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniJsonTest {

    @Test
    fun `parses nested provider-shaped payloads`() {
        val root = MiniJson.parse(
            """{"choices":[{"message":{"content":"hi \"there\"\n"}}],"n":2,"ok":true,"none":null}""",
        ) as Map<*, *>
        val message = ((root["choices"] as List<*>)[0] as Map<*, *>)["message"] as Map<*, *>
        assertEquals("hi \"there\"\n", message["content"])
        assertEquals(2.0, root["n"])
        assertEquals(true, root["ok"])
        assertNull(root["none"])
    }

    @Test
    fun `stringify escapes and round-trips`() {
        val value = mapOf(
            "text" to "a\"b\\c\nd",
            "list" to listOf(1.0, "x", false, null),
        )
        val parsed = MiniJson.parse(MiniJson.stringify(value)) as Map<*, *>
        assertEquals("a\"b\\c\nd", parsed["text"])
        assertEquals(listOf(1.0, "x", false, null), parsed["list"])
    }

    @Test
    fun `arabic text passes through untouched`() {
        val parsed = MiniJson.parse("""{"t":"مرحبا بالدارجة"}""") as Map<*, *>
        assertEquals("مرحبا بالدارجة", parsed["t"])
        assertTrue(MiniJson.stringify(mapOf("t" to "مرحبا")).contains("مرحبا"))
    }

    @Test
    fun `malformed input throws instead of guessing`() {
        var threw = false
        try {
            MiniJson.parse("{not json")
        } catch (e: Exception) {
            threw = true
        }
        assertTrue(threw)
    }
}
