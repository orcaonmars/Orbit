package com.hydrogen.ai.data

import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * A saved key is scoped by [CredentialBinding], but requests are opened with java.net.URL. If the two parsers ever
 * disagreed about the host, a key saved for one service could be sent to another. Every address that gets a
 * binding must name the same host on the wire; addresses the binding can't read safely get no key at all.
 */
class CredentialBindingWireHostTest {

    private val tricky = listOf(
        "https://api.openai.com", "https://api.openai.com/v1", "https://API.openai.com.", "https://api.openai.com:443",
        "HTTPS://api.openai.com", "https://api.openai.com/./../", "https://api.openai.com:0443", " https://api.openai.com",
        "https://api.openai.com\\@evil.example", "https://evil.example\\@api.openai.com",
        "https://api.openai.com%2f@evil.example", "https://evil.example%23@api.openai.com",
        "https://api.openai.com;@evil.example", "https://evil.example;api.openai.com", "https://api.openai.com /evil.example",
        "https://api.openai.com:443@evil.example", "https://evil.example:443\\api.openai.com",
        "https://evil.example?x=@api.openai.com", "https://evil.example#@api.openai.com",
        "https://evil.example。api.openai.com", "https://api.openai.com\u0000.evil.example",
        "https://api_openai.com", "https://api.openai.com:", "https://0x7f.1", "https://[::1]",
        "http://192.168.1.20:8080", "http://localhost:1234/v1", "http://10.0.2.2:11434"
    )

    @Test
    fun everyBoundAddressNamesTheSameHostOnTheWire() {
        for (route in ProviderRoute.values()) {
            for (raw in tricky) {
                val config = RelayConfig(route = route, baseUrl = raw)
                val binding = runCatching { CredentialBinding.forConfig(config) }.getOrNull() ?: continue
                val boundHost = binding.split('|')[1].substringAfter("://").substringBeforeLast(':')
                val wireHost = URL(ProviderPresets.openAiEndpoint(config.effectiveBaseUrl, "chat/completions"))
                    .host.lowercase()
                assertEquals("route=$route address=[$raw]", boundHost, wireHost)
            }
        }
    }

    @Test
    fun addressesThatHideAHostGetNoKey() {
        for (raw in listOf(
            "https://user@api.openai.com", "https://api.openai.com:443@evil.example",
            "https://evil.example?x=@api.openai.com", "https://evil.example#@api.openai.com",
            "http://192.168.1.20:8080", "http://api.openai.com"
        )) {
            assertNull(raw, CredentialBinding.forConfig(RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = raw)))
        }
    }
}
