package com.hydrogen.ai.network

import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ConnectionProblem
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.MessageDestination
import com.hydrogen.ai.model.PrivacySummary
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnections
import java.io.IOException
import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayRouteSafetyTest {
    @Test fun unknownHardwareDefaultsToUsb() {
        assertEquals(LocalServerPresets.DEVICE_HOST, LocalServerPresets.pcHostFor(null))
        assertEquals(LocalServerPresets.DEVICE_HOST, LocalServerPresets.pcHostFor("generic"))
        assertEquals(LocalServerPresets.EMULATOR_HOST, LocalServerPresets.pcHostFor("ranchu"))
        assertEquals(LocalServerPresets.EMULATOR_HOST, LocalServerPresets.pcHostFor("goldfish"))
    }

    @Test fun emulatorAliasNeedsHttpsOnAPhoneEvenForPreviouslySavedCredentials() {
        val previous = LocalServerPresets.pcHost
        val url = "http://10.0.2.2:1234"
        val relay = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "model")
        val secure = relay.copy(baseUrl = "https://10.0.2.2:1234")
        try {
            LocalServerPresets.pcHost = LocalServerPresets.DEVICE_HOST
            assertFalse(LocalServerPresets.isLocalServer(url))
            assertFalse(LocalServerPresets.isWifiServer(url))
            assertEquals(ConnectionProblem.HTTPS_REQUIRED, ProviderPresets.validate(ProviderPreset.LM_STUDIO, url, "model"))
            assertNull(CredentialBinding.forConfig(relay))
            assertNull(ChatConnectionPreference.capture(relay))
            assertNull(SavedConnections.from(relay, hasKey = true, nowEpochMs = 1L))
            assertNotNull(HttpAnthropicMessagesBackend.preflight(url, "fake-key", null))
            assertEquals(MessageDestination.LOCAL_NETWORK, PrivacySummary.destinationOf(relay.route, url))
            // Direct requests must stop before opening a socket, even if setup was skipped.
            assertThrows(IOException::class.java) { providerConnection(URL("$url/v1/models")) }
            assertNotNull(CredentialBinding.forConfig(secure))
            assertNull(ProviderPresets.validate(ProviderPreset.LM_STUDIO, secure.baseUrl, "model"))
            assertNotNull(CredentialBinding.forConfig(relay.copy(baseUrl = "http://127.0.0.1:1234")))
            assertTrue(LocalServerPresets.isWifiServer("http://10.0.2.3:1234"))

            LocalServerPresets.pcHost = LocalServerPresets.EMULATOR_HOST
            assertTrue(LocalServerPresets.isLocalServer(url))
            assertNull(ProviderPresets.validate(ProviderPreset.LM_STUDIO, url, "model"))
            assertNotNull(CredentialBinding.forConfig(relay))
            assertNull(HttpAnthropicMessagesBackend.preflight(url, "fake-key", null))
            assertEquals(MessageDestination.EMULATOR_HOST, PrivacySummary.destinationOf(relay.route, url))
        } finally {
            LocalServerPresets.pcHost = previous
        }
    }

    @Test fun directGoogleModeNeverReusesRelayHostForApiKey() {
        val config = RelayConfig(
            route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
            baseUrl = "http://10.0.2.2:18757/v1",
            modelId = HydrogenDefaults.GOOGLE_AI_STUDIO_DEFAULT_MODEL
        )
        assertEquals(HydrogenDefaults.GOOGLE_AI_STUDIO_BASE_URL, config.effectiveBaseUrl)
    }

    @Test fun directGoogleModeCannotSendKeyToArbitraryEndpoint() {
        val config = RelayConfig(
            route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
            baseUrl = "https://untrusted.example.invalid/collect"
        )
        assertEquals("https://generativelanguage.googleapis.com/v1beta", config.effectiveBaseUrl)
    }

    @Test fun customHydrogenRelayRemainsConfigurable() {
        val config = RelayConfig(
            route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
            baseUrl = "http://10.0.2.2:18757/v1/"
        )
        assertEquals("http://10.0.2.2:18757/v1", config.effectiveBaseUrl)
    }
}
