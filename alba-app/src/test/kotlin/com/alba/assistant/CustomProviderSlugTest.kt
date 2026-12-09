package com.alba.assistant

import com.alba.assistant.settings.CustomProviderStore
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomProviderSlugTest {

    @Test
    fun `names become stable id-safe slugs`() {
        assertEquals("my-local-ai", CustomProviderStore.slugify("My Local AI!"))
        assertEquals("openrouter", CustomProviderStore.slugify("OpenRouter"))
        assertEquals("provider", CustomProviderStore.slugify("!!!"))
    }
}
