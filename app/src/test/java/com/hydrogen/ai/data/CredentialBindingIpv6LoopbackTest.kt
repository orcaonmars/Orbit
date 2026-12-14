package com.hydrogen.ai.data

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CredentialBindingIpv6LoopbackTest {
    private fun config(url: String) =
        RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "test-model")

    @Test fun plain_http_ipv6_loopback_gets_a_binding() {
        val binding = CredentialBinding.forConfig(config("http://[::1]:8080"))
        assertNotNull(binding)
        assertEquals(binding, CredentialBinding.forConfig(config("http://[::1]:8080/")))
    }

    @Test fun plain_http_ipv6_non_loopback_still_gets_no_binding() {
        assertNull(CredentialBinding.forConfig(config("http://[2001:db8::1]:8080")))
        assertNull(CredentialBinding.forConfig(config("http://[fe80::1]:8080")))
    }
}
