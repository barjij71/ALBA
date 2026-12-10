package com.alba.assistant.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class InstructionsStoreTest {

    @Test
    fun `instructions round-trip through storage encoding`() {
        val instructions = listOf(
            "جاوبيني دائمًا بالدارجة",
            "Keep answers under five lines",
            "Quote prices in dirhams: 100 DH",
        )
        assertEquals(
            instructions,
            InstructionsStore.decode(InstructionsStore.encode(instructions)),
        )
    }

    @Test
    fun `corrupt or empty storage reads as no instructions`() {
        assertEquals(emptyList<String>(), InstructionsStore.decode(null))
        assertEquals(emptyList<String>(), InstructionsStore.decode(""))
        assertEquals(emptyList<String>(), InstructionsStore.decode("not json"))
        assertEquals(emptyList<String>(), InstructionsStore.decode("{\"a\":1}"))
    }
}
