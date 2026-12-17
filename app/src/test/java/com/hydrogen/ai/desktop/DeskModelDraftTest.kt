package com.hydrogen.ai.desktop

import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskModelDraftTest {
    @Test fun onlyCanonicalHomeNetworkAddressesProduceKeylessModelDrafts() {
        for (host in listOf("192.168.1.12", "172.28.2.1", "10.1.2.3")) {
            val choices = DeskModelDraft.choices(host)
            assertEquals(listOf(ProviderPreset.LM_STUDIO, ProviderPreset.OLLAMA), choices.map { it.preset })
            assertEquals(listOf("http://$host:1234", "http://$host:11434"), choices.map { it.baseUrl })
            for (choice in choices) {
                assertEquals(host, choice.host)
                assertNull(CredentialBinding.forConfig(RelayConfig(choice.preset.route, choice.baseUrl, "local")))
            }
        }
        for (host in listOf(null, "", "pc.example", "8.8.8.8", "127.0.0.1", "10.0.2.2",
            "169.254.1.8", "100.64.0.1", "192.168.256.2", "010.0.2.1", "10.0.1.2:81",
            "10.0.1.2/other", " 10.0.1.2", "http://10.0.1.2", "10.0.1.2?x=1")) {
            assertTrue("No suggestion for $host", DeskModelDraft.choices(host).isEmpty())
        }
    }
}
