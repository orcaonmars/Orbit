package com.hydrogen.ai.data

import com.hydrogen.ai.model.EmulatorHostRule
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exact shape of a credential binding and of the preference key derived from it. */
class CredentialBindingFormatTest {
    @get:org.junit.Rule val emulatorHost = EmulatorHostRule()

    private fun relay(url: String) =
        RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "test-model")

    private fun bind(url: String) = CredentialBinding.forConfig(relay(url))

    @Test
    fun bindingIsRouteOriginAndPath() {
        assertEquals("GEMINI_HYDROGEN_RELAY|https://api.example.com:443|/tenant", bind("https://api.example.com/tenant/"))
        assertEquals("GEMINI_HYDROGEN_RELAY|https://api.example.com:8443|/x", bind("https://api.example.com:8443/x"))
        assertEquals("GEMINI_HYDROGEN_RELAY|https://api.example.com:443|", bind("https://api.example.com"))
    }

    @Test
    fun copiedEndpointsAndVersionSuffixesBindLikeTheBaseAddress() {
        val base = bind("https://api.example.com")
        assertEquals(base, bind("https://api.example.com/v1"))
        assertEquals(base, bind("https://api.example.com/v1/chat/completions"))
        assertEquals(base, bind("https://api.example.com/v1/responses/"))
        assertEquals("GEMINI_HYDROGEN_RELAY|https://api.example.com:443|/tenant", bind("https://api.example.com/tenant/v1"))
    }

    @Test
    fun schemeAndHostCaseDoNotMatterButPathCaseDoes() {
        assertEquals(bind("https://api.example.com/tenant"), bind("HTTPS://API.EXAMPLE.COM/tenant"))
        assertNotEquals(bind("https://api.example.com/tenant"), bind("https://api.example.com/Tenant"))
    }

    @Test
    fun dotSegmentsAreResolvedInThePath() {
        assertEquals("GEMINI_HYDROGEN_RELAY|https://api.example.com:443|/b", bind("https://api.example.com/a/../b"))
    }

    @Test
    fun fixedRoutesIgnoreTheTypedAddress() {
        val google = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, baseUrl = "http://evil.example")
        assertEquals(
            "GOOGLE_AI_STUDIO_DIRECT|https://generativelanguage.googleapis.com:443|/v1beta",
            CredentialBinding.forConfig(google)
        )
        val anthropic = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = "")
        assertEquals("ANTHROPIC_MESSAGES|https://api.anthropic.com:443|", CredentialBinding.forConfig(anthropic))
    }

    @Test
    fun plainHttpIsBoundOnlyForThisDeviceAndTheEmulatorHost() {
        assertEquals("GEMINI_HYDROGEN_RELAY|http://localhost:11434|", bind("http://localhost:11434"))
        assertEquals("GEMINI_HYDROGEN_RELAY|http://localhost:80|", bind("http://localhost"))
        assertEquals("GEMINI_HYDROGEN_RELAY|http://10.0.2.2:1234|", bind("http://10.0.2.2:1234/v1"))
        assertNull(bind("http://192.168.1.20:1234"))
        assertNull(bind("http://10.0.2.3:1234"))
    }

    @Test
    fun otherSchemesAndMalformedAddressesAreNotBound() {
        assertNull(bind("ftp://api.example.com"))
        assertNull(bind("api.example.com"))
        assertNull(bind("https://api.example.com/a b"))
    }

    @Test
    fun preferenceKeyIsAPrefixedLowercaseSha256() {
        assertEquals(
            "enc_scope_ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            CredentialBinding.preferenceKey("abc")
        )
        val key = CredentialBinding.preferenceKey(bind("https://api.example.com")!!)
        assertTrue(key.startsWith("enc_scope_"))
        assertEquals(10 + 64, key.length)
        assertTrue(key.removePrefix("enc_scope_").all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(key, CredentialBinding.preferenceKey(bind("https://api.example.com/v1")!!))
        assertNotEquals(key, CredentialBinding.preferenceKey(bind("https://api.example.com/tenant")!!))
    }
}
