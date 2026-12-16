package com.hydrogen.ai.ui

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which reasoning levels the settings sheet offers for a service and model, and how a saved choice is cleaned up. */
class ReasoningUiPolicyTest {

    private val autoOnly = listOf(ReasoningMode.AUTO)
    private val upToHigh = listOf(ReasoningMode.AUTO, ReasoningMode.LOW, ReasoningMode.MEDIUM, ReasoningMode.HIGH)
    private val upToExtraHigh = upToHigh + ReasoningMode.EXTRA_HIGH

    @Test fun aLocalModelOnlyOffersAutomatic() {
        assertEquals(autoOnly, reasoningOptions(ProviderRoute.LOCAL_OFFLINE, "", "any-model"))
        assertFalse(reasoningOptions(ProviderRoute.LOCAL_OFFLINE, "", "any-model").size > 1)
    }

    @Test fun googleOffersThreeLevelsOnlyForKnownModels() {
        assertEquals(upToHigh, reasoningOptions(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "", "gemini-4-hydrogen"))
        assertEquals(upToHigh, reasoningOptions(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "", "models/gemini-3.8-flash"))
        assertEquals(autoOnly, reasoningOptions(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "", "gemini-unknown"))
        assertTrue(reasoningOptions(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "", "gemini-4-hydrogen").size > 1)
        assertFalse(reasoningOptions(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "", "gemini-unknown").size > 1)
    }

    @Test fun automaticIsAlwaysFirst() {
        val options = reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, "https://api.anthropic.com", "claude-opus-5-5")
        assertEquals(ReasoningMode.AUTO, options.first())
        assertEquals(ReasoningMode.entries.toList(), options)
    }

    @Test fun anthropicOlderModelsGetMaxButNotExtraHigh() {
        assertEquals(upToHigh + ReasoningMode.ULTRA,
            reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, "https://api.anthropic.com", "claude-sonnet-4-6"))
    }

    @Test fun anthropicModelsWithoutAdaptiveThinkingOnlyOfferAutomatic() {
        assertEquals(autoOnly,
            reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, "https://api.anthropic.com", "claude-sonnet-4-5"))
        assertEquals(autoOnly,
            reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, "https://api.anthropic.com", "claude-3-7-sonnet"))
    }

    @Test fun anthropicFormatElsewhereOnlyOffersAutomatic() {
        assertEquals(autoOnly,
            reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, "https://api.example.com", "claude-opus-5-5"))
    }

    @Test fun openAiOffersExtraHighOnlyForModelsThatDocumentIt() {
        val route = ProviderRoute.GEMINI_HYDROGEN_RELAY
        assertEquals(upToExtraHigh, reasoningOptions(route, "https://api.openai.com/v1", "gpt-5.5"))
        assertEquals(upToHigh, reasoningOptions(route, "https://api.openai.com/v1", "gpt-5"))
        assertEquals(autoOnly, reasoningOptions(route, "https://api.openai.com/v1", "gpt-5-codex"))
    }

    @Test fun plainHttpOrALookAlikeHostIsNotTreatedAsOpenAi() {
        val route = ProviderRoute.GEMINI_HYDROGEN_RELAY
        assertEquals(autoOnly, reasoningOptions(route, "http://api.openai.com/v1", "gpt-5.5"))
        assertEquals(autoOnly, reasoningOptions(route, "https://api.openai.com.example/v1", "gpt-5.5"))
    }

    @Test fun cleanApisOffersEveryBudgetOnceAModelIsChosen() {
        val route = ProviderRoute.GEMINI_HYDROGEN_RELAY
        assertEquals(ReasoningMode.entries.toList(), reasoningOptions(route, "https://cleanapis.com/v1", "some-model"))
        assertEquals(autoOnly, reasoningOptions(route, "https://cleanapis.com/v1", ""))
        assertEquals(autoOnly, reasoningOptions(route, "https://cleanapis.com/v1", "   "))
    }

    @Test fun openRouterUsesKnownModelsAndTheCatalog() {
        val route = ProviderRoute.GEMINI_HYDROGEN_RELAY
        val url = "https://openrouter.ai/api/v1"
        assertEquals(upToExtraHigh, reasoningOptions(route, url, "anthropic/claude-opus-5.5"))
        assertEquals(autoOnly, reasoningOptions(route, url, "vendor/model-x"))
        assertEquals(upToHigh, reasoningOptions(route, url, "vendor/model-x", setOf(" Vendor/Model-X ")))
        assertEquals(autoOnly, reasoningOptions(route, url, "openrouter/auto", setOf("openrouter/auto")))
    }

    @Test fun groqOffersTheLevelsEachModelDocuments() {
        val route = ProviderRoute.GEMINI_HYDROGEN_RELAY
        val url = "https://api.groq.com/openai/v1"
        assertEquals(upToHigh, reasoningOptions(route, url, "openai/gpt-oss-20b"))
        assertEquals(upToExtraHigh, reasoningOptions(route, url, "meta-models/muse-spark-open"))
        assertEquals(autoOnly, reasoningOptions(route, url, "llama-other"))
    }

    @Test fun detailUsesTheModeDescriptionOutsideCleanApis() {
        ReasoningMode.entries.forEach { mode ->
            assertEquals(mode.description, reasoningDetail(mode, cleanApisBudget = false))
        }
    }

    @Test fun detailNamesTheTokenBudgetOnCleanApis() {
        assertEquals("Provider default (8,192 tokens)", reasoningDetail(ReasoningMode.AUTO, cleanApisBudget = true))
        assertEquals("Up to 2048 tokens per reply", reasoningDetail(ReasoningMode.LOW, cleanApisBudget = true))
        assertEquals("Up to 8192 tokens per reply", reasoningDetail(ReasoningMode.MEDIUM, cleanApisBudget = true))
        assertEquals("Up to 64000 tokens per reply", reasoningDetail(ReasoningMode.ULTRA, cleanApisBudget = true))
    }

    @Test fun normalizeKeepsASupportedChoiceUnchanged() {
        val config = RelayConfig(
            route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
            modelId = "gemini-4-hydrogen",
            reasoningMode = ReasoningMode.HIGH
        )
        assertSame(config, normalizeReasoning(config))
    }

    @Test fun normalizeResetsAnUnsupportedChoiceToAutomatic() {
        val config = RelayConfig(
            route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
            modelId = "gemini-4-hydrogen",
            reasoningMode = ReasoningMode.ULTRA
        )
        val normalized = normalizeReasoning(config)
        assertEquals(ReasoningMode.AUTO, normalized.reasoningMode)
        assertEquals(config.copy(reasoningMode = ReasoningMode.AUTO), normalized)

        val local = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, reasoningMode = ReasoningMode.LOW)
        assertEquals(ReasoningMode.AUTO, normalizeReasoning(local).reasoningMode)
    }

    @Test fun normalizeUsesTheSavedOpenRouterCatalogAndTrimmedUrl() {
        val listed = RelayConfig(
            route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
            baseUrl = "https://openrouter.ai/api/v1/",
            modelId = "vendor/model-x",
            reasoningMode = ReasoningMode.HIGH,
            openRouterReasoningModels = setOf("vendor/model-x")
        )
        assertEquals(ReasoningMode.HIGH, normalizeReasoning(listed).reasoningMode)

        val unlisted = listed.copy(openRouterReasoningModels = emptySet())
        assertEquals(ReasoningMode.AUTO, normalizeReasoning(unlisted).reasoningMode)
    }
}
