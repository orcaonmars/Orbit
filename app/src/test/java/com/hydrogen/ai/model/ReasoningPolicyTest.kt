package com.hydrogen.ai.model

import org.junit.Assert.*
import org.junit.Test

class ReasoningPolicyTest {
    @Test fun defaultsAreBackwardCompatible() {
        assertEquals(ReasoningMode.AUTO, ReasoningMode.fromStored("bogus"))
        assertEquals(ReasoningMode.AUTO, ReasoningMode.fromStored(null))
        assertNull(ReasoningPolicy.googleLevel("gemini-4-hydrogen", ReasoningMode.AUTO))
        assertNull(ReasoningPolicy.openAiEffort("https://api.openai.com", "gpt-5", ReasoningMode.AUTO))
    }
    @Test fun googleUsesOnlyKnownModels() {
        assertEquals("HIGH", ReasoningPolicy.googleLevel("models/gemini-4-hydrogen", ReasoningMode.HIGH))
        assertEquals("MEDIUM", ReasoningPolicy.googleLevel("gemini-3.8-flash", ReasoningMode.MEDIUM))
        assertNull(ReasoningPolicy.googleLevel("gemma-4", ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.googleLevel("unknown", ReasoningMode.LOW))
    }
    @Test fun openAiUsesOnlyOfficialHostAndReasoningModels() {
        assertEquals("low", ReasoningPolicy.openAiEffort("https://api.openai.com/v1", "gpt-6.2-sol", ReasoningMode.LOW))
        assertNull(ReasoningPolicy.openAiEffort("https://api.openai.com.evil.test", "gpt-5", ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.openAiEffort("http://api.openai.com", "gpt-5", ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.openAiEffort("https://api.openai.com", "gpt-4o", ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.openAiEffort("https://openrouter.ai/api", "openrouter/free", ReasoningMode.HIGH))
    }
    @Test fun anthropicEnforcesOfficialHostAndNonBlankModel() {
        val modes = listOf(
            ReasoningMode.LOW,
            ReasoningMode.MEDIUM,
            ReasoningMode.HIGH,
            ReasoningMode.EXTRA_HIGH,
            ReasoningMode.ULTRA,
        )
        for (mode in modes) {
            assertNull(ReasoningPolicy.anthropicEffort("http://api.anthropic.com", "claude-sonnet-5-5", mode))
            assertNull(ReasoningPolicy.anthropicEffort("https://api.anthropic.com.evil.test", "claude-sonnet-5-5", mode))
            assertNull(ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "   ", mode))
        }
        assertNull(ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "claude-sonnet-5-5", ReasoningMode.AUTO))
        assertEquals("low", ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "claude-sonnet-5-5", ReasoningMode.LOW))
        assertEquals("medium", ReasoningPolicy.anthropicEffort("HTTPS://api.anthropic.com", "claude-sonnet-5-5", ReasoningMode.MEDIUM))
        assertEquals("high", ReasoningPolicy.anthropicEffort("https://api.anthropic.com/v1", "claude-sonnet-5-5", ReasoningMode.HIGH))
        assertEquals("xhigh", ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "claude-sonnet-5.5", ReasoningMode.EXTRA_HIGH))
        assertEquals("max", ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "claude-opus-4.6", ReasoningMode.ULTRA))
        assertNull(ReasoningPolicy.anthropicEffort("https://api.anthropic.com", "claude-opus-4.6", ReasoningMode.EXTRA_HIGH))
    }
    @Test fun openRouterNormalizesCatalogEntriesAndBlocksDisallowedModels() {
        val catalog = setOf("OpenAI/o3", " deepseek/deepseek-r1 ")
        assertEquals("high", ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openai/o3", ReasoningMode.HIGH, catalog))
        assertEquals("medium", ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "DEEPSEEK/DEEPSEEK-R1", ReasoningMode.MEDIUM, catalog))
        assertNull(ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openai/o3", ReasoningMode.EXTRA_HIGH, catalog))
        assertNull(ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openai/o3", ReasoningMode.ULTRA, catalog))
        assertNull(ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openrouter/free", ReasoningMode.HIGH, setOf("openrouter/free")))
        assertNull(ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openrouter/auto", ReasoningMode.HIGH, setOf("openrouter/auto")))
        assertEquals("xhigh", ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openai/gpt-5.4", ReasoningMode.EXTRA_HIGH, emptySet()))
        assertNull(ReasoningPolicy.openRouterEffort("https://openrouter.ai/api/v1", "openai/gpt-5.4", ReasoningMode.ULTRA, emptySet()))
    }
}
