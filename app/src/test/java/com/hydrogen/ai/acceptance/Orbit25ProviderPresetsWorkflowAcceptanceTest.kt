package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.PresetGroup
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit25ProviderPresetsWorkflowAcceptanceTest {

    private val relayHostedCards: List<ProviderPreset> =
        ProviderPresets.inGroup(PresetGroup.HOSTED).filter { it.route == ProviderRoute.GEMINI_HYDROGEN_RELAY }

    private fun cardsMatching(query: String): List<ProviderPreset> =
        ProviderPreset.entries.filter { SettingsSearch.matches(query, it.title, it.subtitle) }

    private fun cardsMatchingWithSection(query: String): List<ProviderPreset> =
        ProviderPreset.entries.filter { SettingsSearch.matches(query, it.title, it.subtitle, it.group.label) }

    @Test
    fun sectionLabelSearchReturnsExactlyThatGroupsCards() {
        assertEquals(ProviderPresets.inGroup(PresetGroup.HOSTED), cardsMatchingWithSection("Online services"))
        assertEquals(ProviderPresets.inGroup(PresetGroup.PC), cardsMatchingWithSection("pc"))
        assertEquals(ProviderPresets.inGroup(PresetGroup.OTHER), cardsMatchingWithSection("CUSTOM"))
    }

    @Test
    fun compactOrFullwidthSpellingOfATitleFindsOnlyThatCard() {
        assertEquals(listOf(ProviderPreset.LM_STUDIO), cardsMatching("lmstudio"))
        assertEquals(listOf(ProviderPreset.HUGGING_FACE), cardsMatching("huggingface"))
        assertEquals(listOf(ProviderPreset.GROQ), cardsMatching("\uFF27\uFF32\uFF2F\uFF31"))
    }

    @Test
    fun openModelsQueryListsMatchingCardsInCatalogOrder() {
        assertEquals(
            listOf(
                ProviderPreset.OPENAI,
                ProviderPreset.OPENROUTER,
                ProviderPreset.GROQ,
                ProviderPreset.TOGETHER,
                ProviderPreset.FIREWORKS,
                ProviderPreset.CEREBRAS,
                ProviderPreset.SAMBANOVA
            ),
            cardsMatching("open models")
        )
    }

    @Test
    fun claudeQueryFindsHostedClaudeCardsAndFormatQueryFindsOnlyTheCustomAnthropicCard() {
        val claudeCards = cardsMatching("claude")
        assertEquals(listOf(ProviderPreset.ANTHROPIC, ProviderPreset.CLEAN_APIS), claudeCards)
        assertTrue(claudeCards.all { it.isHosted && it.hostLabel.isNotEmpty() })

        val formatCards = cardsMatching("anthropic format")
        assertEquals(listOf(ProviderPreset.CUSTOM_ANTHROPIC), formatCards)
        assertFalse(formatCards.single().isHosted)
        assertEquals("", formatCards.single().hostLabel)
    }

    @Test
    fun suggestedModelSearchNarrowsAnthropicChips() {
        val chips = ProviderPreset.ANTHROPIC.suggestedModels
        assertEquals(listOf("claude-sonnet-5-5"), chips.filter { SettingsSearch.matches("Sonnet", it) })
        assertEquals(listOf("claude-haiku-5-5"), chips.filter { SettingsSearch.matches("haiku 5", it) })
        assertEquals(chips, chips.filter { SettingsSearch.matches("  ", it) })
        assertEquals(emptyList<String>(), chips.filter { SettingsSearch.matches("gpt", it) })
    }

    @Test
    fun openRouterFreeViewNarrowedBySearchKeepsListingOrder() {
        val listing = listOf("meta/llama-3:free", "vendor/paid-model", "Qwen/QWEN-2:free", "openrouter/free")
        val freeView = ProviderPresets.openRouterModels(listing, freeOnly = true)
        assertEquals(listOf("openrouter/free", "meta/llama-3:free", "Qwen/QWEN-2:free"), freeView)

        assertEquals(listOf("Qwen/QWEN-2:free"), freeView.filter { SettingsSearch.matches("qwen", it) })
        assertEquals(listOf("meta/llama-3:free"), freeView.filter { SettingsSearch.matches("llama 3", it) })
        assertEquals(freeView, freeView.filter { SettingsSearch.matches("free", it) })
        assertEquals(freeView, freeView.filter { SettingsSearch.matches("", it) })
    }

    @Test
    fun textMatchOnFreeDoesNotAdmitPaidModelsIntoFreeView() {
        val listing = listOf("vendor/free-model", "vendor/paid-model", "vendor/tiny:free")

        val allView = ProviderPresets.openRouterModels(listing, freeOnly = false)
        assertEquals(
            listOf("vendor/free-model", "vendor/tiny:free"),
            allView.filter { SettingsSearch.matches("free", it) }
        )

        val freeView = ProviderPresets.openRouterModels(listing, freeOnly = true)
        assertEquals(listOf("openrouter/free", "vendor/tiny:free"), freeView)
        assertFalse(ProviderPresets.isOpenRouterFreeModel("vendor/free-model"))
        assertFalse("vendor/free-model" in freeView.filter { SettingsSearch.matches("free", it) })
    }

    @Test
    fun freeOnlyFirstChoiceIsSaveableOnTheOpenRouterCard() {
        val firstChoice = ProviderPresets.openRouterModels(emptyList(), freeOnly = true).first()
        assertEquals(ProviderPreset.OPENROUTER.defaultModelId, firstChoice)
        assertNull(ProviderPresets.validate(ProviderPreset.OPENROUTER, "", firstChoice))
    }

    @Test
    fun hostedRelayCardsWithoutDefaultModelAskToPickOneBeforeSaving() {
        relayHostedCards.forEach { card ->
            val message = ProviderPresets.validate(card, "", card.defaultModelId)
            if (card.defaultModelId.isBlank()) {
                assertEquals(card.name, "Pick a model (tap Find models) or type its name.", message)
            } else {
                assertNull(card.name, message)
            }
        }
        assertEquals(
            listOf(ProviderPreset.OPENROUTER),
            relayHostedCards.filter { it.defaultModelId.isNotBlank() }
        )
    }

    @Test
    fun detectedHostedCardTitleMatchesMessageServiceName() {
        relayHostedCards.forEach { card ->
            val pasted = card.defaultBaseUrl + "/v1"
            val config = RelayConfig(route = card.route, baseUrl = pasted, modelId = "synthetic-model")
            val detected = ProviderPresets.detect(config)
            assertEquals(card.name, card, detected)
            assertEquals(card.name, detected.title, ProviderPresets.serviceNameFor(card.route, pasted))
        }
    }

    @Test
    fun anotherServiceCardNamesTheOfficialServiceForAHostedHost() {
        val proxied = "https://api.openai.com/synthetic-proxy"
        val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = proxied, modelId = "synthetic-model")
        assertEquals(ProviderPreset.CUSTOM, ProviderPresets.detect(config))
        assertEquals("Another service", ProviderPreset.CUSTOM.title)
        assertEquals(ProviderPreset.OPENAI.title, ProviderPresets.serviceNameFor(ProviderRoute.GEMINI_HYDROGEN_RELAY, proxied))
        assertNull(ProviderPresets.serviceNameFor(ProviderRoute.GEMINI_HYDROGEN_RELAY, "https://api.example.com/v1"))
    }

    @Test
    fun hostLabelMatchesTheOriginHostForRelayHostedCards() {
        relayHostedCards.forEach { card ->
            assertTrue(card.name, card.hostLabel.isNotEmpty())
            assertEquals(card.name, "https://${card.hostLabel}:443", ProviderPresets.originOf(card.defaultBaseUrl))
        }
    }
}
