package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.ReasoningPolicy
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit27PromptCompositionRegressionAcceptanceTest {

    private fun userMessage(id: String = "u-1", content: String = "synthetic question") = ChatMessage(
        id = id,
        correlationId = id,
        role = MessageRole.USER,
        content = content,
        createdAtEpochMs = 1_000L
    )

    private fun staleChatPrompt(content: String = "old synthetic rules") = ChatMessage(
        id = SystemPromptPolicy.MESSAGE_ID,
        correlationId = SystemPromptPolicy.MESSAGE_ID,
        role = MessageRole.SYSTEM,
        content = content,
        createdAtEpochMs = 9_000L
    )

    @Test
    fun normalizeLeavesPromptOfExactlyMaxLengthUnchanged() {
        val exact = "a".repeat(SystemPromptPolicy.MAX_LENGTH)
        assertEquals(exact, SystemPromptPolicy.normalize(exact))
    }

    @Test
    fun capLandingJustAfterWhitespaceDispatchesPromptWithoutTrailingSpace() {
        val body = "z".repeat(SystemPromptPolicy.MAX_LENGTH - 1)
        val raw = "$body b"
        assertEquals(body, SystemPromptPolicy.normalize(raw))

        val dispatched = SystemPromptPolicy.applyTo(listOf(userMessage()), raw, 7L)
        assertEquals(body, dispatched[0].content)
        assertTrue(dispatched[0].content.last() != ' ')
    }

    @Test
    fun replacingStaleEntryWithPaddedPromptUsesTrimmedTextAndNewTimestamp() {
        val user = userMessage()
        val result = SystemPromptPolicy.applyTo(listOf(staleChatPrompt(), user), "  new synthetic rules \n", 42L)

        assertEquals(2, result.size)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, result[0].id)
        assertEquals(MessageRole.SYSTEM, result[0].role)
        assertEquals("new synthetic rules", result[0].content)
        assertEquals(42L, result[0].createdAtEpochMs)
        assertSame(user, result[1])
    }

    @Test
    fun replacementPathLeavesInputListUntouched() {
        val stale = staleChatPrompt()
        val user = userMessage()
        val input = listOf(stale, user)

        val result = SystemPromptPolicy.applyTo(input, "fresh synthetic rules", 5L)

        assertNotSame(input, result)
        assertEquals(2, input.size)
        assertSame(stale, input[0])
        assertSame(user, input[1])
        assertEquals("old synthetic rules", input[0].content)
    }

    @Test
    fun effortWireValuesFollowDisplayOrder() {
        assertEquals(
            listOf(null, "low", "medium", "high", "xhigh", "max"),
            ReasoningMode.entries.map { it.effort }
        )
    }

    @Test
    fun reasoningDescriptionsAreNonBlankAndDistinct() {
        val descriptions = ReasoningMode.entries.map { it.description }
        descriptions.forEach { assertTrue("blank description", it.isNotBlank()) }
        assertEquals(descriptions.size, descriptions.toSet().size)
    }

    @Test
    fun googleLevelMirrorsStandardEffortsAndHidesExtendedOptions() {
        for (mode in ReasoningMode.entries) {
            val expected = if (mode.isExtended) null else mode.effort?.uppercase()
            assertEquals(mode.name, expected, ReasoningPolicy.googleLevel("  MODELS/Gemini-4-Argon ", mode))
        }
    }

    @Test
    fun cleanApisBudgetGrowsWithDisplayOrder() {
        val host = "https://cleanapis.com/v1"
        assertNull(ReasoningPolicy.cleanApisBudget(host, ReasoningMode.AUTO))

        val budgets = ReasoningMode.entries.filter { it != ReasoningMode.AUTO }
            .map { ReasoningPolicy.cleanApisBudget(host, it)!! }
        assertEquals(listOf(2048, 8192, 16000, 32000, 64000), budgets)
        budgets.zipWithNext().forEach { (a, b) -> assertTrue(a < b) }

        assertEquals(16000, ReasoningPolicy.cleanApisBudget("https://www.cleanapis.com", ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.cleanApisBudget("http://cleanapis.com", ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.cleanApisBudget("https://cleanapis.com.evil.test", ReasoningMode.HIGH))
    }

    @Test
    fun groqCompatibleEffortSplitsExtraHighByModelAndRejectsUserInfoAndPort() {
        val groq = "https://api.groq.com/openai/v1"
        val muse = "Meta-Models/Muse-Spark-Open"

        assertEquals("xhigh", ReasoningPolicy.compatibleEffort(groq, muse, ReasoningMode.EXTRA_HIGH))
        assertNull(ReasoningPolicy.compatibleEffort(groq, muse, ReasoningMode.ULTRA))
        assertEquals("high", ReasoningPolicy.compatibleEffort(groq, "openai/gpt-oss-120b", ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.compatibleEffort(groq, "openai/gpt-oss-120b", ReasoningMode.EXTRA_HIGH))
        assertNull(ReasoningPolicy.compatibleEffort(groq, "synthetic/unlisted-model", ReasoningMode.HIGH))

        assertEquals("high", ReasoningPolicy.compatibleEffort("https://api.groq.com:443/openai/v1", muse, ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.compatibleEffort("https://user@api.groq.com/openai/v1", muse, ReasoningMode.HIGH))
        assertNull(ReasoningPolicy.compatibleEffort("https://api.groq.com:8443/openai/v1", muse, ReasoningMode.HIGH))
    }
}
