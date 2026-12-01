package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.PresetGroup
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit25ProviderPresetsContractAcceptanceTest {

    private val hostedRelayPresets: List<ProviderPreset>
        get() = ProviderPreset.entries.filter { it.isHosted && it.route == ProviderRoute.GEMINI_HYDROGEN_RELAY }

    @Test
    fun presetGroupsPartitionCatalogInDeclarationOrderWithStableLabels() {
        assertEquals(
            listOf("Online services", "On your PC", "Custom providers"),
            PresetGroup.entries.map { it.label }
        )

        val hosted = ProviderPresets.inGroup(PresetGroup.HOSTED)
        val pc = ProviderPresets.inGroup(PresetGroup.PC)
        val other = ProviderPresets.inGroup(PresetGroup.OTHER)

        assertEquals(ProviderPreset.entries.toList(), hosted + pc + other)
        assertEquals(18, hosted.size)
        assertEquals(listOf(ProviderPreset.LM_STUDIO, ProviderPreset.OLLAMA, ProviderPreset.HYDROGEN_RELAY), pc)
        assertEquals(listOf(ProviderPreset.CUSTOM, ProviderPreset.CUSTOM_ANTHROPIC), other)

        ProviderPreset.entries.forEach { preset ->
            assertEquals("isHosted for ${preset.name}", preset.group == PresetGroup.HOSTED, preset.isHosted)
        }
    }

    @Test
    fun featuredHostedCardsPrecedeMoreServicesExpanderWithoutOverlap() {
        val featured = ProviderPresets.FEATURED_HOSTED
        val hosted = ProviderPresets.inGroup(PresetGroup.HOSTED)

        assertEquals(featured.size, featured.distinct().size)
        assertTrue(featured.all { it.isHosted })
        assertEquals(featured, hosted.take(featured.size))

        val moreServices = hosted.filterNot { it in featured }
        assertEquals(
            listOf(
                ProviderPreset.DEEPSEEK,
                ProviderPreset.XAI,
                ProviderPreset.TOGETHER,
                ProviderPreset.FIREWORKS,
                ProviderPreset.CEREBRAS,
                ProviderPreset.HUGGING_FACE,
                ProviderPreset.NVIDIA,
                ProviderPreset.MOONSHOT,
                ProviderPreset.QWEN,
                ProviderPreset.SAMBANOVA,
                ProviderPreset.COHERE
            ),
            moreServices
        )
        assertEquals(hosted.size, featured.size + moreServices.size)
    }

    @Test
    fun everyCardHasUniqueTitleAndNonBlankSubtitle() {
        val titles = ProviderPreset.entries.map { it.title }
        assertEquals(titles.size, titles.toSet().size)
        ProviderPreset.entries.forEach { preset ->
            assertTrue("title of ${preset.name}", preset.title.isNotBlank() && preset.title == preset.title.trim())
            assertTrue("subtitle of ${preset.name}", preset.subtitle.isNotBlank())
            assertTrue("keyLabel of ${preset.name}", preset.keyLabel.isNotBlank())
        }
        assertEquals("Another service", ProviderPreset.CUSTOM.title)
        assertEquals("Another service, Anthropic format", ProviderPreset.CUSTOM_ANTHROPIC.title)
    }

    @Test
    fun hostLabelShowsOfficialHostForHostedCardsAndNothingForCustomCards() {
        assertEquals("api.openai.com", ProviderPreset.OPENAI.hostLabel)
        assertEquals("openrouter.ai", ProviderPreset.OPENROUTER.hostLabel)
        assertEquals("cleanapis.com", ProviderPreset.CLEAN_APIS.hostLabel)
        assertEquals("api.groq.com", ProviderPreset.GROQ.hostLabel)
        assertEquals("api.fireworks.ai", ProviderPreset.FIREWORKS.hostLabel)
        assertEquals("router.huggingface.co", ProviderPreset.HUGGING_FACE.hostLabel)
        assertEquals("dashscope-intl.aliyuncs.com", ProviderPreset.QWEN.hostLabel)
        assertEquals("api.cohere.ai", ProviderPreset.COHERE.hostLabel)

        val hostedLabels = ProviderPresets.inGroup(PresetGroup.HOSTED).map { it.hostLabel }
        assertTrue(hostedLabels.all { it.isNotBlank() })
        assertEquals(hostedLabels.size, hostedLabels.toSet().size)

        assertEquals("", ProviderPreset.CUSTOM.hostLabel)
        assertEquals("", ProviderPreset.CUSTOM_ANTHROPIC.hostLabel)
    }

    @Test
    fun addressFieldOptionalKeyLabelAndKeyPageFollowGroupMetadata() {
        ProviderPreset.entries.forEach { preset ->
            assertEquals("showsBaseUrl for ${preset.name}", !preset.isHosted, preset.showsBaseUrl)
            if (!preset.keyRequired) {
                assertTrue("optional label for ${preset.name}", preset.keyLabel.contains("optional"))
            }
            preset.keyPage?.let { page ->
                assertTrue("keyPage of ${preset.name} is on a hosted card", preset.isHosted)
                assertTrue("keyPage of ${preset.name} uses https", page.startsWith("https://"))
            }
        }
        assertEquals(
            setOf(ProviderPreset.LM_STUDIO, ProviderPreset.OLLAMA),
            ProviderPreset.entries.filterNot { it.keyRequired }.toSet()
        )
    }

    @Test
    fun suggestedModelChipsStartWithTheCardDefaultAndAreClean() {
        val withSuggestions = ProviderPreset.entries.filter { it.suggestedModels.isNotEmpty() }
        assertEquals(setOf(ProviderPreset.ANTHROPIC, ProviderPreset.OPENROUTER), withSuggestions.toSet())

        withSuggestions.forEach { preset ->
            val chips = preset.suggestedModels
            assertEquals("first chip of ${preset.name}", preset.defaultModelId, chips.first())
            assertEquals(chips.size, chips.distinct().size)
            assertTrue(chips.all { it.isNotBlank() && it == it.trim() })
        }
        assertEquals(
            listOf("claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5", "claude-fable-5-2"),
            ProviderPreset.ANTHROPIC.suggestedModels
        )
        ProviderPreset.entries.forEach { preset ->
            assertEquals("defaultModelId of ${preset.name}", preset.defaultModelId.trim(), preset.defaultModelId)
        }
    }

    @Test
    fun openRouterFreeOnlyToggleWorkflowAcrossCatalogLoads() {
        val defaultModel = ProviderPreset.OPENROUTER.defaultModelId

        // Before the catalog loads, the free view still offers the zero-credit router.
        val beforeLoad = ProviderPresets.openRouterModels(emptyList(), freeOnly = true)
        assertEquals(listOf("openrouter/free"), beforeLoad)
        assertTrue(defaultModel in beforeLoad)

        // Catalog arrives with paid, free, a free-sounding paid id and a duplicate.
        val listing = listOf(
            "openai/gpt-x",
            "meta/llama-a:free",
            "openrouter/free",
            "vendor/free-model",
            "google/gem-b:free",
            "meta/llama-a:free"
        )
        val freeView = ProviderPresets.openRouterModels(listing, freeOnly = true)
        assertEquals(listOf("openrouter/free", "meta/llama-a:free", "google/gem-b:free"), freeView)
        assertFalse("openai/gpt-x" in freeView)
        assertFalse("vendor/free-model" in freeView)

        // Toggling "free only" off shows the listing exactly as loaded.
        assertEquals(listing, ProviderPresets.openRouterModels(listing, freeOnly = false))

        // Toggling it back on restores the same free view.
        assertEquals(freeView, ProviderPresets.openRouterModels(listing, freeOnly = true))
        assertTrue(defaultModel in freeView)
    }

    @Test
    fun openRouterFreeViewIsIdempotentAndMatchesSuffixCaseSensitively() {
        assertFalse(ProviderPresets.isOpenRouterFreeModel("vendor/x:FREE"))
        assertFalse(ProviderPresets.isOpenRouterFreeModel("vendor/y:free-trial"))
        assertFalse(ProviderPresets.isOpenRouterFreeModel("openrouter/free-tier"))
        assertTrue(ProviderPresets.isOpenRouterFreeModel("vendor/z:free"))

        val listing = listOf("vendor/x:FREE", "vendor/y:free-trial", "vendor/z:free", "openrouter/free-tier")
        val freeView = ProviderPresets.openRouterModels(listing, freeOnly = true)
        assertEquals(listOf("openrouter/free", "vendor/z:free"), freeView)
        assertTrue(freeView.all { ProviderPresets.isOpenRouterFreeModel(it) })
        assertEquals(freeView, ProviderPresets.openRouterModels(freeView, freeOnly = true))
    }

    @Test
    fun hostedCardLookupRoundTripsEachOfficialAddressIncludingPastedSuffixes() {
        assertEquals(16, hostedRelayPresets.size)
        hostedRelayPresets.forEach { preset ->
            val base = preset.defaultBaseUrl
            assertEquals("plain ${preset.name}", preset, ProviderPresets.hostedPresetFor(base))
            assertEquals("v1 ${preset.name}", preset, ProviderPresets.hostedPresetFor("$base/v1/"))
            assertEquals("models ${preset.name}", preset, ProviderPresets.hostedPresetFor(" $base/v1/models "))
        }
        assertNull(ProviderPresets.hostedPresetFor(ProviderPreset.GOOGLE_GEMINI.defaultBaseUrl))
        assertNull(ProviderPresets.hostedPresetFor(ProviderPreset.ANTHROPIC.defaultBaseUrl))
        assertNull(ProviderPresets.hostedPresetFor(ProviderPreset.CUSTOM.defaultBaseUrl))
        assertNull(ProviderPresets.hostedPresetFor("https://llm.example.invalid/v1"))
    }

    @Test
    fun serviceNameUsesTheHostedCardTitleForMessages() {
        hostedRelayPresets.forEach { preset ->
            assertEquals(
                "name for ${preset.name}",
                preset.title,
                ProviderPresets.serviceNameFor(ProviderRoute.GEMINI_HYDROGEN_RELAY, preset.defaultBaseUrl)
            )
        }
        assertEquals("Google", ProviderPresets.serviceNameFor(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, ""))
        assertEquals("Anthropic", ProviderPresets.serviceNameFor(ProviderRoute.ANTHROPIC_MESSAGES, ""))
        assertEquals(
            "Anthropic",
            ProviderPresets.serviceNameFor(ProviderRoute.ANTHROPIC_MESSAGES, ProviderPreset.ANTHROPIC.defaultBaseUrl)
        )

        val relay = ProviderRoute.GEMINI_HYDROGEN_RELAY
        assertEquals("OpenAI", ProviderPresets.serviceNameFor(relay, "https://API.openai.com/v1"))
        assertEquals("OpenRouter", ProviderPresets.serviceNameFor(relay, "https://openrouter.ai/api/v1/chat/completions"))
        assertNull(ProviderPresets.serviceNameFor(relay, "http://openrouter.ai/api"))
        assertNull(ProviderPresets.serviceNameFor(relay, "https://api.groq.com:8443/openai"))
        assertNull(ProviderPresets.serviceNameFor(relay, "https://llm.example.invalid/v1"))
    }

    @Test
    fun modelListingAddressForEachHostedRelayCardInsertsVersionOnce() {
        val expected = mapOf(
            ProviderPreset.OPENAI to "https://api.openai.com/v1/models",
            ProviderPreset.OPENROUTER to "https://openrouter.ai/api/v1/models",
            ProviderPreset.GROQ to "https://api.groq.com/openai/v1/models",
            ProviderPreset.MISTRAL to "https://api.mistral.ai/v1/models",
            ProviderPreset.FIREWORKS to "https://api.fireworks.ai/inference/v1/models",
            ProviderPreset.HUGGING_FACE to "https://router.huggingface.co/v1/models",
            ProviderPreset.QWEN to "https://dashscope-intl.aliyuncs.com/compatible-mode/v1/models",
            ProviderPreset.COHERE to "https://api.cohere.ai/compatibility/v1/models"
        )
        expected.forEach { (preset, url) ->
            assertEquals(preset.name, url, ProviderPresets.openAiEndpoint(preset.defaultBaseUrl, "models"))
        }
        hostedRelayPresets.forEach { preset ->
            val url = ProviderPresets.openAiEndpoint(preset.defaultBaseUrl, "models")
            assertEquals(preset.name, preset.defaultBaseUrl + "/v1/models", url)
            assertEquals(preset.name, 1, Regex("/v1/").findAll(url).count())
        }
    }
}
