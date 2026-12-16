package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** Boundaries of the per-request image cap and the per-photo token estimate. */
class ImageLimitsTest {

    private fun relay(url: String, model: String = "m", images: Int = ImageLimits.AUTOMATIC, budget: Int = 120_000) =
        RelayConfig(
            route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
            baseUrl = url,
            modelId = model,
            maxImagesPerRequest = images,
            maxContextTokensBudget = budget
        )

    private fun anthropic(url: String = "", budget: Int = 120_000) = RelayConfig(
        route = ProviderRoute.ANTHROPIC_MESSAGES,
        baseUrl = url,
        modelId = "claude",
        maxContextTokensBudget = budget
    )

    @Test
    fun constantsMatchTheDocumentedSetting() {
        assertEquals(0, ImageLimits.AUTOMATIC)
        assertEquals(100, ImageLimits.MAX_SETTING)
        assertEquals(3_000, ImageLimits.MANY_IMAGES_MAX_EDGE_PX)
    }

    @Test
    fun onDeviceModelGetsNoImagesUnlessTheOwnerSetsANumber() {
        val local = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE)
        assertEquals(0, ImageLimits.providerCap(local))
        assertEquals(0, ImageLimits.effectiveCap(local))
        assertEquals(5, ImageLimits.effectiveCap(local.copy(maxImagesPerRequest = 5)))
    }

    @Test
    fun ownersNumberIsClampedOnlyAtTheTop() {
        assertEquals(1, ImageLimits.effectiveCap(relay("https://api.openai.com/v1", images = 1)))
        assertEquals(100, ImageLimits.effectiveCap(relay("https://api.mistral.ai/v1", images = 100)))
        assertEquals(100, ImageLimits.effectiveCap(relay("https://api.mistral.ai/v1", images = 101)))
        // A negative saved value is not a real choice, so the provider's own limit applies.
        assertEquals(8, ImageLimits.effectiveCap(relay("https://api.mistral.ai/v1", images = -1)))
    }

    @Test
    fun budgetScalingStepsAtEachSixThousandTokens() {
        assertEquals(20, ImageLimits.providerCap(anthropic(budget = 125_999)))
        assertEquals(21, ImageLimits.providerCap(anthropic(budget = 126_000)))
        assertEquals(59, ImageLimits.providerCap(anthropic(budget = 359_999)))
        assertEquals(60, ImageLimits.providerCap(anthropic(budget = 360_000)))
        assertEquals(60, ImageLimits.providerCap(anthropic(budget = 366_000)))
        // A tiny or zero budget still keeps the long-standing floor of 20.
        assertEquals(20, ImageLimits.providerCap(anthropic(budget = 0)))
        assertEquals(20, ImageLimits.providerCap(relay("https://api.openai.com/v1", budget = 0)))
        assertEquals(99, ImageLimits.providerCap(relay("https://api.openai.com/v1", budget = 599_999)))
        assertEquals(100, ImageLimits.providerCap(relay("https://api.openai.com/v1", budget = 600_000)))
    }

    @Test
    fun anthropicRouteTrustsOnlyAnthropicsOwnHosts() {
        assertEquals(50, ImageLimits.providerCap(anthropic("https://proxy.anthropic.com", 300_000)))
        assertEquals(50, ImageLimits.providerCap(anthropic("https://anthropic.com/", 300_000)))
        assertEquals(8, ImageLimits.providerCap(anthropic("https://evilanthropic.com", 300_000)))
        assertEquals(8, ImageLimits.providerCap(anthropic("https://anthropic.com.example.org", 300_000)))
    }

    @Test
    fun openAiCompatibleRouteRecognisesAnthropicAndGoogleHosts() {
        assertEquals(50, ImageLimits.providerCap(relay("https://api.anthropic.com/v1", budget = 300_000)))
        // Gemini shares one 20 MB request, whatever the budget.
        assertEquals(20, ImageLimits.providerCap(
            relay("https://generativelanguage.googleapis.com/v1beta/openai", budget = 1_000_000)
        ))
    }

    @Test
    fun hostMatchingIgnoresCaseAndAcceptsSubdomains() {
        assertEquals(50, ImageLimits.providerCap(relay("https://API.OpenAI.com/v1", budget = 300_000)))
        assertEquals(8, ImageLimits.providerCap(relay("https://eu.api.mistral.ai/v1")))
        assertEquals(20, ImageLimits.providerCap(relay("https://eu.openrouter.ai/api/v1", "openai/gpt-5")))
        assertEquals(8, ImageLimits.providerCap(relay("https://mistral.ai.example.net/v1")))
    }

    @Test
    fun unreadableOrBlankAddressesFallBackToTheCautiousDefault() {
        assertEquals(8, ImageLimits.providerCap(relay("")))
        assertEquals(8, ImageLimits.providerCap(relay("not a url")))
        assertEquals(8, ImageLimits.providerCap(relay("   ")))
    }

    @Test
    fun modelNamesAreTrimmedAndCaseFolded() {
        assertEquals(5, ImageLimits.providerCap(relay("https://api.groq.com/openai/v1", "  Meta-Llama/LLAMA-4-Maverick  ")))
        assertEquals(20, ImageLimits.providerCap(relay("https://openrouter.ai/api/v1", "OpenAI/GPT-5")))
        assertEquals(8, ImageLimits.providerCap(relay("https://openrouter.ai/api/v1", " MistralAI/Pixtral ")))
        assertEquals(8, ImageLimits.providerCap(relay("https://openrouter.ai/api/v1", "meta-llama/llama-4")))
    }

    @Test
    fun tokensPerPhotoCoversTheRemainingFamilies() {
        assertEquals(2_400, ImageLimits.tokensPerPhoto(RelayConfig(route = ProviderRoute.LOCAL_OFFLINE)))
        assertEquals(2_300, ImageLimits.tokensPerPhoto(relay("https://openrouter.ai/api/v1", "mistralai/pixtral")))
        assertEquals(2_400, ImageLimits.tokensPerPhoto(relay("https://openrouter.ai/api/v1", "anthropic/claude")))
        assertEquals(1_100, ImageLimits.tokensPerPhoto(relay("https://openrouter.ai/api/v1", "  Google/Gemini-3  ")))
        assertEquals(2_200, ImageLimits.tokensPerPhoto(relay("https://eu.api.openai.com/v1")))
        // The Anthropic route counts patches even when it points at another service.
        assertEquals(2_400, ImageLimits.tokensPerPhoto(anthropic("https://api.openai.com")))
        // The Google route always uses Gemini's tiles, whatever base address was typed.
        assertEquals(1_100, ImageLimits.tokensPerPhoto(
            RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, baseUrl = "https://api.openai.com")
        ))
        // A model prefix only matters on OpenRouter.
        assertEquals(2_400, ImageLimits.tokensPerPhoto(relay("https://api.example.com/v1", "openai/gpt-5")))
    }

    @Test fun smallerHeapsUseMorePartsWithoutOverridingALowerServiceOrOwnerLimit() {
        val unlimited = relay("https://orbit.invalid", images = ImageLimits.MAX_SETTING)
        val mib = 1_024L * 1_024
        for ((heap, cap) in listOf(64 to 1, 96 to 2, 128 to 4, 192 to 8, 256 to 12, 512 to 28)) {
            val actual = ImageLimits.batchCap(unlimited, heap * mib)
            assertEquals(cap, actual)
            val parts = PhotoReadingPlan.rounds(500, actual)
            assertEquals((0 until 500).toList(), parts.flatMap { it.toList() })
            org.junit.Assert.assertTrue(parts.all { it.count() <= cap * PhotoReadingPlan.READABLE_TILES })
        }
        assertEquals(100, ImageLimits.batchCap(unlimited, Long.MAX_VALUE))
        assertEquals(3, ImageLimits.batchCap(unlimited.copy(maxImagesPerRequest = 3), 256 * mib))
        assertEquals(8, ImageLimits.batchCap(relay("https://api.mistral.ai"), 512 * mib))
        assertEquals(0, ImageLimits.batchCap(RelayConfig(route = ProviderRoute.LOCAL_OFFLINE), 512 * mib))
    }
}
