package com.hydrogen.ai.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class ReplyRequestProfileTest {
    private val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
        baseUrl = "https://cleanapis.com", modelId = "opus", reasoningMode = ReasoningMode.ULTRA)

    @Test fun recordsRequestedBudgetWithoutRawEndpoint() {
        val profile = ReplyRequestProfile.from(config)
        assertEquals(64000, profile.completionBudget)
        assertEquals("Asked for a reply limit of 64000 tokens", profile.requestNote())
        assertFalse(profile.providerLabel.contains("cleanapis.com"))
        val encoded = Json.encodeToString(ReplyRequestProfile.serializer(), profile)
        assertFalse(encoded.contains("https://"))
        assertEquals(profile, Json.decodeFromString(ReplyRequestProfile.serializer(), encoded))
    }

    @Test fun differentEffortModelOrEndpointChangesRetryIdentity() {
        val original = ReplyRequestProfile.from(config)
        assertTrue(original.sameRequestTarget(ReplyRequestProfile.from(config)))
        assertFalse(original.sameRequestTarget(ReplyRequestProfile.from(config.copy(reasoningMode = ReasoningMode.HIGH))))
        assertFalse(original.sameRequestTarget(ReplyRequestProfile.from(config.copy(modelId = "another"))))
        assertFalse(original.sameRequestTarget(ReplyRequestProfile.from(config.copy(baseUrl = "https://example.com"))))
    }

    @Test fun webSearchChangesRequestIdentityForGoogleButNotAnUnsupportedRelay() {
        val direct = config.copy(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-2.5-flash", webSearchEnabled = false)
        val original = ReplyRequestProfile.from(direct)
        val searched = ReplyRequestProfile.from(direct.copy(webSearchEnabled = true))
        assertFalse(original.sameRequestTarget(searched))
        assertFalse(searched.sameRequestTarget(original))
        assertTrue(searched.sameRequestTarget(ReplyRequestProfile.from(direct.copy(webSearchEnabled = true))))
        val encoded = Json.encodeToString(ReplyRequestProfile.serializer(), searched)
        assertEquals(searched, Json.decodeFromString(ReplyRequestProfile.serializer(), encoded))

        val relay = ReplyRequestProfile.from(config.copy(webSearchEnabled = false))
        assertTrue(relay.sameRequestTarget(ReplyRequestProfile.from(config.copy(webSearchEnabled = true))))

        val full = Json { encodeDefaults = true }
            .encodeToJsonElement(ReplyRequestProfile.serializer(), original).jsonObject
        val legacy = JsonObject(full - "webSearchEnabled")
        assertEquals(original, Json.decodeFromJsonElement(ReplyRequestProfile.serializer(), legacy))
    }

    private fun sha256(text: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun fingerprint(url: String) = ReplyRequestProfile.from(config.copy(baseUrl = url)).endpointFingerprint

    @Test fun spellingsOfTheSameEndpointShareAFingerprint() {
        val canonical = fingerprint("https://api.example.com/v1")
        listOf(
            "HTTPS://API.EXAMPLE.COM/v1",
            "https://API.example.com/v1/",
            "https://api.example.com:443/v1",
            "Https://Api.Example.Com:443/v1/"
        ).forEach { assertEquals(it, canonical, fingerprint(it)) }
        assertEquals(fingerprint("http://local.test:8080/v1"), fingerprint("HTTP://Local.Test:8080/v1/"))
        assertEquals(fingerprint("http://local.test/v1"), fingerprint("http://local.test:80/v1"))
        val same = ReplyRequestProfile.from(config.copy(baseUrl = "https://api.example.com/v1"))
        assertTrue(same.sameRequestTarget(ReplyRequestProfile.from(config.copy(baseUrl = "https://API.example.com:443/v1/"))))
    }

    @Test fun pathCasePortAndQueryStillDistinguishEndpoints() {
        assertNotEquals(fingerprint("https://api.example.com/v1/Chat"), fingerprint("https://api.example.com/v1/chat"))
        assertNotEquals(fingerprint("https://api.example.com/v1"), fingerprint("https://api.example.com:8443/v1"))
        assertNotEquals(fingerprint("http://api.example.com/v1"), fingerprint("https://api.example.com/v1"))
        assertNotEquals(fingerprint("http://api.example.com:443/v1"), fingerprint("http://api.example.com/v1"))
        assertNotEquals(fingerprint("https://api.example.com/v1?team=A"), fingerprint("https://api.example.com/v1?team=a"))
    }

    @Test fun alreadyCanonicalOrUnparseableEndpointsKeepTheirStoredDigest() {
        // Records saved before canonicalization hashed the raw string; canonical URLs must still match them.
        listOf("https://cleanapis.com", "https://api.example.com/v1", "http://10.0.2.2:1234/v1", "https://h.test/Path?q=X")
            .forEach { assertEquals(it, sha256(it), fingerprint(it)) }
        assertEquals(sha256("not a url"), fingerprint("not a url"))
        val offline = ReplyRequestProfile.from(RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "m"))
        assertEquals(sha256(""), offline.endpointFingerprint)
    }

    @Test fun requestNoteIsUnchanged() {
        val profile = ReplyRequestProfile.from(config)
        assertEquals("Asked for a reply limit of 64000 tokens", profile.requestNote())
        assertEquals("Asked for high effort", profile.copy(reasoningMode = ReasoningMode.HIGH, completionBudget = null).requestNote())
        assertEquals("Asked for extra high effort",
            profile.copy(reasoningMode = ReasoningMode.EXTRA_HIGH, completionBudget = null).requestNote())
        assertNull(profile.copy(reasoningMode = ReasoningMode.AUTO, completionBudget = null).requestNote())
    }

    @Test fun recordsSavedBeforeProtocolFieldDecodeAsChatCompletions() {
        // Pre-0.3.5 history has no openAiProtocol key; it must still load and match a Chat Completions retry.
        val current = ReplyRequestProfile.from(config).copy(openAiProtocol = OpenAiProtocol.CHAT_COMPLETIONS)
        val full = Json { encodeDefaults = true }.encodeToJsonElement(ReplyRequestProfile.serializer(), current).jsonObject
        assertTrue(full.containsKey("openAiProtocol"))
        val legacy = JsonObject(full - "openAiProtocol")
        val decoded = Json.decodeFromJsonElement(ReplyRequestProfile.serializer(), legacy)
        assertEquals(OpenAiProtocol.CHAT_COMPLETIONS, decoded.openAiProtocol)
        assertEquals(current, decoded)
        assertTrue(decoded.sameRequestTarget(current))
    }
}
