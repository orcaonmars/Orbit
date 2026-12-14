package com.hydrogen.ai.network

import org.junit.Assert.assertEquals
import org.junit.Test

class AnthropicDottedMaxTokensTest {
    @Test fun dottedClaude3VersionGetsTheClaude3ReplyCap() {
        listOf("claude-3.5-sonnet", "anthropic/claude-3.5-haiku", "Claude-3.5-Sonnet-Latest")
            .forEach { assertEquals(it, 4_096, HttpAnthropicMessagesBackend.maxTokensFor(it)) }
    }

    @Test fun dottedVersionsOutsideTheCapKeepTheLargerBudget() {
        listOf("claude-3.7-sonnet", "anthropic/claude-3.7-sonnet", "claude-opus-5.5", "claude-sonnet-4.6")
            .forEach { assertEquals(it, 16_000, HttpAnthropicMessagesBackend.maxTokensFor(it)) }
    }
}
