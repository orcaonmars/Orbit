package com.hydrogen.ai.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatConnectionPreferenceCaptureTest {
    @get:org.junit.Rule val emulatorHost = EmulatorHostRule()
    private val global = RelayConfig(baseUrl = "https://relay.example", modelId = "g", openRouterReasoningModels = setOf("g"))

    private fun decode(json: String) = Json.decodeFromString<ChatConnectionPreference>(json)

    @Test fun unconfiguredAndOfflineRoutesAreNeverCaptured() {
        assertNull(ChatConnectionPreference.capture(RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "m")))
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "", modelId = "m")))
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = "  ")))
    }

    @Test fun modelIdIsTrimmedAndBoundedAt300Characters() {
        val padded = ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = "  m  "))!!
        assertEquals("m", padded.modelId)
        val atLimit = "m".repeat(300)
        assertEquals(atLimit, ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = atLimit))!!.modelId)
        assertEquals(atLimit, ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = " $atLimit "))!!.modelId)
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = "m".repeat(301))))
    }

    @Test fun modelIdWithInnerControlCharactersIsRejected() {
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = "a\nb")))
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = "a\tb")))
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://a.example", modelId = "a\u0000b")))
    }

    @Test fun baseUrlIsBoundedAt500CharactersAfterTrailingSlashIsDropped() {
        val prefix = "https://a.example/" // 18 characters
        val atLimit = prefix + "p".repeat(482)
        assertEquals(500, atLimit.length)
        assertEquals(atLimit, ChatConnectionPreference.capture(RelayConfig(baseUrl = "$atLimit/", modelId = "m"))!!.baseUrl)
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = prefix + "p".repeat(483), modelId = "m")))
    }

    @Test fun malformedOrHostlessUrlsAreRejected() {
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "https://bad host.example", modelId = "m")))
        assertNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "https:///path", modelId = "m")))
    }

    @Test fun plainHttpIsAllowedOnlyForThePrivateRelayServer() {
        val usb = ChatConnectionPreference.capture(RelayConfig(baseUrl = "http://127.0.0.1:1234/v1/", modelId = "local"))!!
        assertEquals("http://127.0.0.1:1234/v1", usb.baseUrl)
        assertEquals(ProviderRoute.GEMINI_HYDROGEN_RELAY, usb.route)
        assertNotNull(ChatConnectionPreference.capture(RelayConfig(baseUrl = "http://localhost:11434", modelId = "local")))
        // The same loopback address on the Anthropic-format route is not treated as private.
        assertNull(ChatConnectionPreference.capture(
            RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = "http://127.0.0.1:1234", modelId = "m")
        ))
    }

    @Test fun persistedLocalServerChoiceStillApplies() {
        val applied = decode("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"http://10.0.2.2:11434","modelId":"llama"}""")
            .applyTo(global)!!
        assertEquals("http://10.0.2.2:11434", applied.effectiveBaseUrl)
        assertEquals("llama", applied.modelId)
        assertTrue(applied.openRouterReasoningModels.isEmpty())
        assertNull(decode("""{"route":"GEMINI_HYDROGEN_RELAY","baseUrl":"http://public.example","modelId":"m"}""").applyTo(global))
    }

    @Test fun anthropicRouteFallsBackToOfficialHostAndAlwaysUsesChatCompletions() {
        val config = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = "claude-x", openAiProtocol = OpenAiProtocol.RESPONSES)
        val saved = ChatConnectionPreference.capture(config)!!
        assertEquals(HydrogenDefaults.ANTHROPIC_BASE_URL, saved.baseUrl)
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, saved.openAiProtocol)
        val applied = saved.applyTo(global)!!
        assertEquals(ProviderRoute.ANTHROPIC_MESSAGES, applied.route)
        assertEquals(HydrogenDefaults.ANTHROPIC_BASE_URL, applied.effectiveBaseUrl)
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, applied.openAiProtocol)
        assertTrue(applied.openRouterReasoningModels.isEmpty())
    }

    @Test fun persistedResponsesProtocolOnANonRelayRouteIsRejected() {
        val tampered = decode(
            """{"route":"ANTHROPIC_MESSAGES","baseUrl":"https://api.anthropic.com","modelId":"m","openAiProtocol":"RESPONSES"}"""
        )
        assertNull(tampered.applyTo(global))
    }

    @Test fun googleRouteKeepsSearchForGeminiAndIgnoresAnyRelayUrl() {
        val config = RelayConfig(
            route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, baseUrl = "https://relay.example",
            modelId = "gemini-4-hydrogen", webSearchEnabled = true
        )
        val saved = ChatConnectionPreference.capture(config)!!
        assertEquals(HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL, saved.baseUrl)
        assertTrue(saved.webSearchEnabled)
        val applied = saved.applyTo(global)!!
        assertEquals(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, applied.route)
        assertEquals("gemini-4-hydrogen", applied.modelId)
        assertTrue(applied.webSearchEnabled)
        assertTrue(applied.openRouterReasoningModels.isEmpty())
    }

    @Test fun googleSearchIsNotCapturedForUnsupportedModels() {
        val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-1.5-pro", webSearchEnabled = true)
        assertFalse(ChatConnectionPreference.capture(config)!!.webSearchEnabled)
    }

    @Test fun staleGoogleSearchFlagOnGemmaKeepsTheModelWithSearchOff() {
        val stale = decode(
            """{"route":"GOOGLE_AI_STUDIO_DIRECT","baseUrl":"${HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL}","modelId":"gemma-3-27b-it","webSearchEnabled":true}"""
        )
        val applied = stale.applyTo(global)!!
        assertEquals(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, applied.route)
        assertEquals("gemma-3-27b-it", applied.modelId)
        assertFalse(applied.webSearchEnabled)
    }

    @Test fun googlePreferenceWithForeignBaseUrlIsRejected() {
        val foreign = decode("""{"route":"GOOGLE_AI_STUDIO_DIRECT","baseUrl":"https://other.example","modelId":"gemini-4-hydrogen"}""")
        assertNull(foreign.applyTo(global))
    }

    @Test fun openAiSearchNeedsTheResponsesProtocol() {
        val responses = RelayConfig(
            baseUrl = "https://api.openai.com/v1", modelId = "gpt-5",
            openAiProtocol = OpenAiProtocol.RESPONSES, webSearchEnabled = true
        )
        val saved = ChatConnectionPreference.capture(responses)!!
        assertTrue(saved.webSearchEnabled)
        assertEquals("https://api.openai.com/v1", saved.baseUrl)
        val applied = saved.applyTo(global)!!
        assertTrue(applied.webSearchEnabled)
        assertEquals(OpenAiProtocol.RESPONSES, applied.openAiProtocol)

        val completions = responses.copy(openAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS)
        assertFalse(ChatConnectionPreference.capture(completions)!!.webSearchEnabled)
    }

    @Test fun captureThenApplyToTheSameConfigIsIdentity() {
        val config = RelayConfig(
            baseUrl = "https://a.example/v1", modelId = "m", reasoningMode = ReasoningMode.HIGH,
            openRouterReasoningModels = setOf("m"), streamingEnabled = false, maxImageBytes = 1234L
        )
        assertEquals(config, ChatConnectionPreference.capture(config)!!.applyTo(config))
    }

    @Test fun applyCarriesReasoningModeButKeepsGlobalNonRoutingSettings() {
        val saved = ChatConnectionPreference.capture(
            RelayConfig(baseUrl = "https://a.example", modelId = "m", reasoningMode = ReasoningMode.ULTRA)
        )!!
        val target = global.copy(
            reasoningMode = ReasoningMode.LOW, streamingEnabled = false, maxImageBytes = 99L, rememberTokenInKeystore = true
        )
        val applied = saved.applyTo(target)!!
        assertEquals(ReasoningMode.ULTRA, applied.reasoningMode)
        assertFalse(applied.streamingEnabled)
        assertEquals(99L, applied.maxImageBytes)
        assertTrue(applied.rememberTokenInKeystore)
    }
}
