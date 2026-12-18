package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderPreset
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class FirstRunLocalModelsTest {
    @Test fun onlyChecksTwoFixedPortsWithoutCredentials() = runTest {
        val seen = mutableSetOf<String>()
        val hit = FirstRunLocalModels.detect { config, token ->
            assertNull(token)
            seen += config.baseUrl
            if (config.baseUrl.endsWith(":11434")) ModelListResult.Success(listOf("local-chat"))
            else ModelListResult.Failure("Not running")
        }
        assertEquals(setOf("http://127.0.0.1:1234", "http://127.0.0.1:11434"), seen)
        assertEquals(ProviderPreset.OLLAMA, hit)
    }
    @Test fun emptyOrStalledCatalogDoesNotOfferAModel() = runTest {
        val result = FirstRunLocalModels.detect { config, _ ->
            if (config.baseUrl.endsWith(":1234")) kotlinx.coroutines.delay(5000)
            ModelListResult.Success(emptyList())
        }
        assertNull(result)
    }
}
