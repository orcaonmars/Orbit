package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.ui.reasoningOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnthropicDottedModelVersionTest {
    @Test fun dottedVersionTakesAdaptiveThinkingLikeTheDashForm() {
        listOf("claude-opus-5.5", "claude-sonnet-4.6", "claude-haiku-5.5", "Claude-Opus-4.7", "anthropic/claude-sonnet-5.5")
            .forEach { assertTrue(it, HttpAnthropicMessagesBackend.supportsAdaptiveThinking(it)) }
        listOf("claude-sonnet-4.5", "claude-haiku-4.5", "claude-opus-4.1")
            .forEach { assertFalse(it, HttpAnthropicMessagesBackend.supportsAdaptiveThinking(it)) }
    }

    @Test fun dottedVersionOffersTheSameReasoningLevelsAsTheDashForm() {
        val url = "https://api.anthropic.com"
        val dashed = reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, url, "claude-opus-5-5")
        assertEquals(ReasoningMode.entries.toList(), dashed)
        assertEquals(dashed, reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, url, "claude-opus-5.5"))
        assertTrue(ReasoningMode.HIGH in reasoningOptions(ProviderRoute.ANTHROPIC_MESSAGES, url, "claude-sonnet-4.6"))
    }
}
