package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where each route sends requests, when it counts as set up, and what it can do. */
class RelayConfigBehaviorTest {

    @Test fun anOpenAiCompatibleUrlIsTrimmedOfSpacesAndTrailingSlashes() {
        val config = RelayConfig(baseUrl = "  https://example.test/v1///  ")
        assertEquals("https://example.test/v1", config.effectiveBaseUrl)
    }

    @Test fun googleAlwaysUsesItsOfficialEndpoint() {
        val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, baseUrl = "https://relay.example/v1")
        assertEquals(HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL, config.effectiveBaseUrl)
    }

    @Test fun aLocalModelHasNoEndpoint() {
        assertEquals("", RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, baseUrl = "https://x.example").effectiveBaseUrl)
    }

    @Test fun anthropicFallsBackToItsOwnHostWhenTheUrlIsBlank() {
        fun anthropic(url: String) = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = url)
        assertEquals(HydrogenDefaults.ANTHROPIC_BASE_URL, anthropic("").effectiveBaseUrl)
        assertEquals(HydrogenDefaults.ANTHROPIC_BASE_URL, anthropic("   ").effectiveBaseUrl)
        assertEquals(HydrogenDefaults.ANTHROPIC_BASE_URL, anthropic("///").effectiveBaseUrl)
        assertEquals("https://proxy.example", anthropic(" https://proxy.example/ ").effectiveBaseUrl)
    }

    @Test fun anOpenAiCompatibleServerNeedsBothAUrlAndAModel() {
        assertFalse(RelayConfig().isConfigured)
        assertTrue(RelayConfig(baseUrl = "https://example.test/v1").isConfigured)
        assertFalse(RelayConfig(baseUrl = "https://example.test/v1", modelId = "  ").isConfigured)
        assertFalse(RelayConfig(baseUrl = "   ", modelId = "m").isConfigured)
    }

    @Test fun googleAndAnthropicOnlyNeedAModel() {
        assertTrue(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "g").isConfigured)
        assertFalse(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "").isConfigured)
        assertTrue(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = "claude").isConfigured)
        assertFalse(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = " ").isConfigured)
    }

    @Test fun aLocalModelIsNeverConfigured() {
        val config = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, baseUrl = "https://x.example", modelId = "m")
        assertFalse(config.isConfigured)
    }

    @Test fun aLocalModelCanDoNothingEvenWithAnOwnersImageLimit() {
        val caps = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, maxImagesPerRequest = 7).capabilities()
        assertFalse(caps.supportsText)
        assertFalse(caps.supportsVision)
        assertFalse(caps.supportsStreaming)
        assertFalse(caps.supportsToolUse)
        assertFalse(caps.supportsThinking)
        assertEquals(0, caps.maxContextTokens)
        assertEquals(0, caps.maxImagesPerRequest)
    }

    @Test fun onlyGoogleSupportsTools() {
        fun tools(route: ProviderRoute) = RelayConfig(route = route).capabilities().supportsToolUse
        assertTrue(tools(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT))
        assertFalse(tools(ProviderRoute.GEMINI_HYDROGEN_RELAY))
        assertFalse(tools(ProviderRoute.ANTHROPIC_MESSAGES))
        assertFalse(tools(ProviderRoute.LOCAL_OFFLINE))
    }

    @Test fun remoteRoutesFollowTheChatsContextBudgetAndImageLimit() {
        listOf(ProviderRoute.GEMINI_HYDROGEN_RELAY, ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, ProviderRoute.ANTHROPIC_MESSAGES)
            .forEach { route ->
                val config = RelayConfig(route = route, baseUrl = "https://example.test/v1",
                    maxContextTokensBudget = 50_000, maxImagesPerRequest = 3)
                val caps = config.capabilities()
                assertEquals(route.name, 50_000, caps.maxContextTokens)
                assertEquals(route.name, 3, caps.maxImagesPerRequest)
                assertEquals(route.name, ImageLimits.effectiveCap(config), caps.maxImagesPerRequest)
                assertTrue(route.name, caps.supportsText && caps.supportsVision && caps.supportsStreaming)
                assertTrue(route.name, caps.supportsThinking)
            }
    }

    @Test fun anthropicExplainsWhoBills() {
        val caps = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES).capabilities()
        assertEquals("Limits and billing come from your account with this provider. Pagoda never pays for anything.",
            caps.sharedQuotaNote)
        assertEquals(ProviderCapabilities().sharedQuotaNote,
            RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY).capabilities().sharedQuotaNote)
    }

    @Test fun defaultsMatchTheDocumentedValues() {
        val config = RelayConfig()
        assertEquals(ProviderRoute.GEMINI_HYDROGEN_RELAY, config.route)
        assertEquals(HydrogenDefaults.PRIMARY_MODEL_ID, config.modelId)
        assertEquals(HydrogenDefaults.DEFAULT_CONTEXT_BUDGET_TOKENS, config.maxContextTokensBudget)
        assertEquals(ImageLimits.AUTOMATIC, config.maxImagesPerRequest)
        assertEquals(20L * 1024L * 1024L, config.maxImageBytes)
        assertEquals(ReasoningMode.AUTO, config.reasoningMode)
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, config.openAiProtocol)
        assertTrue(config.streamingEnabled)
        assertFalse(config.webSearchEnabled)
    }

    @Test fun storedProtocolNamesRoundTrip() {
        OpenAiProtocol.entries.forEach { assertEquals(it, OpenAiProtocol.fromStored(it.name)) }
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, OpenAiProtocol.fromStored("responses"))
    }
}
