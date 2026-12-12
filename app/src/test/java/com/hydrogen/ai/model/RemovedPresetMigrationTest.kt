package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Presets that were removed from the picker (Clean APIs and the other niche services) must not break a setup that
 * already points at them. Saved connections store the route, address and model, not the preset, so those setups keep
 * working and open on the custom card with the host shown as the label.
 */
class RemovedPresetMigrationTest {

    private val removedHosts = listOf(
        "https://cleanapis.com",
        "https://api.together.xyz",
        "https://api.fireworks.ai/inference",
        "https://api.cerebras.ai",
        "https://router.huggingface.co",
        "https://integrate.api.nvidia.com",
        "https://api.moonshot.ai",
        "https://dashscope-intl.aliyuncs.com/compatible-mode",
        "https://api.sambanova.ai",
        "https://api.cohere.ai/compatibility"
    )

    @Test
    fun removedPresetsAreNoLongerListed() {
        val names = ProviderPreset.entries.map { it.name }
        listOf("CLEAN_APIS", "TOGETHER", "FIREWORKS", "CEREBRAS", "HUGGING_FACE", "NVIDIA", "MOONSHOT", "QWEN", "SAMBANOVA", "COHERE")
            .forEach { assertFalse("$it should be gone", it in names) }
    }

    @Test
    fun keptHostedPresetsAreTheGeneralOnes() {
        val hosted = ProviderPresets.FEATURED_HOSTED.map { it.title }
        assertEquals(listOf("Google Gemini", "Anthropic", "OpenAI", "OpenRouter", "Groq", "Mistral"), hosted)
        val all = ProviderPreset.entries.filter { it.isHosted }.map { it.title }.toSet()
        assertEquals(setOf("Google Gemini", "Anthropic", "OpenAI", "OpenRouter", "Groq", "Mistral", "DeepSeek", "xAI"), all)
    }

    @Test
    fun savedSetupForRemovedServiceOpensOnCustomCard() {
        removedHosts.forEach { url ->
            val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "model-x")
            assertEquals("detect for $url", ProviderPreset.CUSTOM, ProviderPresets.detect(config))
        }
    }

    @Test
    fun savedSetupForRemovedServiceKeepsItsRouteAddressAndModel() {
        val url = "https://cleanapis.com"
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = "model-x")
        val saved = SavedConnections.from(config, hasKey = true, nowEpochMs = 1L)!!
        val reloaded = SavedConnections.decode(SavedConnections.encode(listOf(saved)))
        assertEquals(1, reloaded.size)
        assertEquals(ProviderRoute.GEMINI_HYDROGEN_RELAY, reloaded[0].route)
        assertEquals(url, reloaded[0].baseUrl)
        assertEquals("model-x", reloaded[0].modelId)
    }

    @Test
    fun savedSetupForRemovedServiceIsLabelledByHostNotByOldName() {
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://cleanapis.com", modelId = "model-x")
        val saved = SavedConnections.from(config, hasKey = true, nowEpochMs = 1L)!!
        assertEquals("cleanapis.com", SavedConnections.serverLabel(saved))
    }

    @Test
    fun hostedPresetsHaveAHostLabel() {
        ProviderPreset.entries.filter { it.isHosted }.forEach { preset ->
            assertFalse("hostLabel for ${preset.name}", preset.hostLabel.isEmpty())
        }
    }
}
