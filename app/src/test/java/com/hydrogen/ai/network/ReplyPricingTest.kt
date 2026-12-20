package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ReplyPricingTest {
    private val direct = RelayConfig(baseUrl = ProviderPreset.OPENAI.defaultBaseUrl, modelId = "gpt-6.2-sol")
    private val usage = TokenUsage(1000, 100, cachedInputTokens = 400, cacheWriteTokens = 300, extendedWriteTokens = 100)
    private val messages = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = "claude-sonnet-5-5")

    private fun price(config: RelayConfig, counts: TokenUsage? = usage, model: String = config.modelId, now: Long = 0L) =
        ReplyPricing.capture(config, ChatDispatchResult.Success("Private answer", model, usage = counts), now)

    @Test fun theTotalUsesTheMeasuredReadAndBothWriteLifetimes() {
        val answer = price(direct)
        assertEquals("OpenAI", answer.service)
        assertEquals(2_640_000L, answer.estimatedNanoUsd)
        assertEquals(360_000L, answer.estimatedSavingNanoUsd)
        assertNull(answer.reportedNanoCredits)
        assertNull(price(direct, usage.copy(extendedWriteTokens = null)).estimatedNanoUsd)
        assertNull(price(direct, usage.copy(cacheWriteTokens = null)).estimatedNanoUsd)
        assertNull(price(direct, usage.copy(cacheWriteTokens = 700)).estimatedNanoUsd)
        assertNull(price(direct, usage.copy(extendedWriteTokens = 301)).estimatedNanoUsd)
    }

    @Test fun nativeCountsMayShowANetPremiumAndAMissingBreakdownIsNotZero() {
        val counts = TokenUsage(1000, 0, cachedInputTokens = 0, cacheWriteTokens = 800, extendedWriteTokens = 800)
        val answer = price(messages, counts)
        assertEquals("Anthropic", answer.service)
        assertEquals(3_600_000L, answer.estimatedNanoUsd)
        assertEquals(-1_600_000L, answer.estimatedSavingNanoUsd)
        assertNull(price(messages, counts.copy(cachedInputTokens = null)).estimatedNanoUsd)
        assertNull(price(messages.copy(baseUrl = "https://other.example"), counts).estimatedNanoUsd)
        val discounted = price(messages.copy(modelId = "claude-fable-5-2"))
        assertEquals(10_080_000L, discounted.estimatedNanoUsd)
        assertEquals(1_920_000L, discounted.estimatedSavingNanoUsd)
    }

    @Test fun missingUsageTierBoundariesAndOtherModelsNeverProduceAnInventedAmount() {
        for (candidate in listOf(
            price(direct, null), price(direct, TokenUsage(inputTokens = 1)),
            price(direct, usage.copy(inputTokens = 100_001)), price(direct, usage.copy(standardTier = false)),
            price(direct, model = "gpt-5.4"), price(direct.copy(modelId = "gpt-5.4-unverified")),
            price(direct.copy(webSearchEnabled = true)), price(direct.copy(baseUrl = direct.baseUrl + "/other"))
        )) {
            assertNull(candidate.estimatedNanoUsd)
            assertNull(candidate.estimatedSavingNanoUsd)
        }
        val old = direct.copy(modelId = "gpt-4o-mini")
        assertEquals(750L, price(old, TokenUsage(1, 1)).estimatedNanoUsd)
        assertNull(price(old, TokenUsage(1, 1)).estimatedSavingNanoUsd)
        assertEquals(0L, price(old, TokenUsage(1, 1, cachedInputTokens = 0)).estimatedSavingNanoUsd)
    }

    @Test fun theFixedDirectRouteHonorsScheduledChangesAndDoesNotPriceAProxy() {
        val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "models/gemini-4-hydrogen")
        val counts = TokenUsage(100, 8, cachedInputTokens = 50)
        assertEquals(138_750L, price(config, counts, now = 1_799_711_999_999L).estimatedNanoUsd)
        assertNull(price(config, counts, now = 1_799_712_000_000L).estimatedNanoUsd)
        val other = direct.copy(baseUrl = "https://custom.example", modelId = config.modelId)
        assertNull(price(other, counts).estimatedNanoUsd)
    }

    @Test fun onlyTheExactGatewayMayReportCreditsIncludingAnExplicitZero() {
        val gateway = RelayConfig(baseUrl = ProviderPreset.OPENROUTER.defaultBaseUrl, modelId = "request")
        val reported = TokenUsage(reportedNanoCredits = 0)
        val receipt = price(gateway, reported, "chosen")
        assertEquals("OpenRouter", receipt.service)
        assertEquals(0L, receipt.reportedNanoCredits)
        assertNull(receipt.estimatedNanoUsd)
        assertNull(price(gateway.copy(baseUrl = gateway.baseUrl + "/custom"), reported).reportedNanoCredits)
        assertNull(price(direct, reported).reportedNanoCredits)
    }

    @Test fun onlyFixedServiceNamesAndNumbersEnterAReceipt() {
        val config = RelayConfig(baseUrl = "https://private.example/model", modelId = "private-model")
        val receipt = price(config)
        assertEquals("Custom provider", receipt.service)
        val json = Json.encodeToString(receipt)
        assertFalse(json.contains("private", ignoreCase = true))
        assertFalse(json.contains("answer"))
        assertEquals("Local server", price(config.copy(baseUrl = "http://127.0.0.1:11434")).service)
    }

    @Test fun ratesAheadOfASendUseTheChosenModel() {
        assertEquals(2_000L to 10_000L, ReplyPricing.rates(direct, 0L))
        assertEquals(2_000L to 10_000L, ReplyPricing.rates(messages, 0L))
        assertNull(ReplyPricing.rates(direct.copy(modelId = "unknown-model"), 0L))
        assertNull(ReplyPricing.rates(messages.copy(baseUrl = "https://other.example"), 0L))
    }
}
