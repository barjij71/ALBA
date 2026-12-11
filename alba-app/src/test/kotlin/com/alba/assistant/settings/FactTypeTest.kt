package com.alba.assistant.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class FactTypeTest {

    @Test
    fun `classifies by transparent keywords`() {
        assertEquals(FactType.IMPORTANT, FactType.classify("عيد ميلاد نجوى مهم"))
        assertEquals(FactType.PREFERENCE, FactType.classify("حسن يحب القهوة"))
        assertEquals(FactType.PERSONAL, FactType.classify("حسن يسكن في فاس"))
        assertEquals(FactType.GENERAL, FactType.classify("السماء زرقاء"))
        assertEquals(FactType.PREFERENCE, FactType.classify("He loves tea"))
    }
}
