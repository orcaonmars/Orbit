package com.hydrogen.ai.network

import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenRouterAppHeadersTest {
    @Test fun onlyOpenRouterGetsOrbitsAttribution() {
        assertEquals(
            mapOf("HTTP-Referer" to "https://github.com/orcaonmars/Orbit", "X-Title" to "Pagoda"),
            openRouterAppHeaders(URL("https://openrouter.ai/api/v1/chat/completions"))
        )
        for (other in listOf("https://api.openai.com/v1/models", "https://openrouter.ai.evil.example/api/v1",
            "http://openrouter.ai/api/v1", "http://127.0.0.1:1234/v1")) {
            assertTrue(other, openRouterAppHeaders(URL(other)).isEmpty())
        }
    }
}
