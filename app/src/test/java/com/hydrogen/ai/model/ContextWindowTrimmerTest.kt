package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ContextWindowTrimmerTest {

    private fun msg(id: String, role: MessageRole, chars: Int, images: Int = 0) = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = "x".repeat(chars),
        createdAtEpochMs = 1L,
        attachments = List(images) { n ->
            AttachmentManifestItem(
                id = "$id-img$n",
                displayName = "p.png",
                mimeType = "image/png",
                sizeBytes = 1L,
                localUri = "file:///p.png"
            )
        }
    )

    @Test
    fun shortChatIsReturnedUnchanged() {
        val history = listOf(msg("u1", MessageRole.USER, 10), msg("a1", MessageRole.ASSISTANT, 20))
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 1_000))
    }

    @Test
    fun longChatKeepsNewestTurnsAndSystemMessages() {
        val history = listOf(
            msg("s", MessageRole.SYSTEM, 50),
            msg("u1", MessageRole.USER, 400),
            msg("a1", MessageRole.ASSISTANT, 400),
            msg("u2", MessageRole.USER, 100),
            msg("a2", MessageRole.ASSISTANT, 100),
            msg("u3", MessageRole.USER, 100)
        )
        val trimmed = ContextWindowTrimmer.trim(history, systemPrompt = "x".repeat(50), emptySet(), budgetChars = 500)
        // Reserve 100 for system text; 100+100+100 fits, a1 (400) does not.
        assertEquals(listOf("s", "u2", "a2", "u3"), trimmed.map { it.id })
    }

    @Test
    fun imagesCountUnlessOmitted() {
        val history = listOf(
            msg("u1", MessageRole.USER, 10, images = 1),
            msg("a1", MessageRole.ASSISTANT, 10),
            msg("u2", MessageRole.USER, 10)
        )
        val budget = 1_000
        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(history, "", emptySet(), budget).map { it.id })
        assertSame(history, ContextWindowTrimmer.trim(history, "", setOf("u1-img0"), budget))
    }

    @Test
    fun hostedGeminiGetsLargerBudget() {
        assertEquals(ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS, ContextWindowTrimmer.budgetFor(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT))
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, ContextWindowTrimmer.budgetFor(ProviderRoute.GEMINI_HYDROGEN_RELAY))
    }

    @Test
    fun hostedServicesKeepHistoryWhenAMessageCarriesManyPhotos() {
        fun relay(url: String) = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url)
        val openRouter = ContextWindowTrimmer.budgetFor(relay("https://openrouter.ai/api/v1"))
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, openRouter)
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, ContextWindowTrimmer.budgetFor(relay("http://10.0.2.2:1234/v1")))
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, ContextWindowTrimmer.budgetFor(relay("https://notopenai.com/v1")))
        assertEquals(
            ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS,
            ContextWindowTrimmer.budgetFor(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT))
        )
        // Ten photos used to cost more than the whole 24k default, so every earlier turn was dropped.
        val history = listOf(
            msg("u1", MessageRole.USER, 2000),
            msg("a1", MessageRole.ASSISTANT, 4000),
            msg("u2", MessageRole.USER, 200, images = 10)
        )
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), openRouter))
        assertEquals(
            listOf("u2"),
            ContextWindowTrimmer.trim(history, "", emptySet(), ContextWindowPolicy.DEFAULT_BUDGET_CHARS).map { it.id }
        )
    }
    @Test
    fun trimmingPreservesPositionOfRetainedSystemInstructions() {
        val history = listOf(
            msg("old", MessageRole.USER, 1000),
            msg("u", MessageRole.USER, 100),
            msg("s", MessageRole.SYSTEM, 50),
            msg("a", MessageRole.ASSISTANT, 100),
            msg("next", MessageRole.USER, 100)
        )
        assertEquals(listOf("u", "s", "a", "next"),
            ContextWindowTrimmer.trim(history, "", emptySet(), 400).map { it.id })
    }

    @Test
    fun currentRequestCanReincludePreviouslyOmittedAttachments() {
        val old = msg("old", MessageRole.USER, 10, images = 1)
        val omitted = old.copy(attachments = old.attachments.map { it.copy(omittedFromRemote = true) })
        val history = listOf(omitted, msg("a", MessageRole.ASSISTANT, 10), msg("next", MessageRole.USER, 10))
        assertEquals(listOf("next"), ContextWindowTrimmer.trim(history, "", emptyList(), 1000).map { it.id })
        assertSame(history, ContextWindowTrimmer.trim(history, "", listOf("old-img0"), 1000))
    }

    @Test
    fun longCjkChatTrimsOldestTurnsWhilePreservingLatestRequest() {
        fun cjk(id: String, role: MessageRole, chars: Int) = ChatMessage(
            id = id,
            correlationId = id,
            role = role,
            content = "中".repeat(chars),
            createdAtEpochMs = 1L
        )
        val history = listOf(
            cjk("u1", MessageRole.USER, 50),
            cjk("a1", MessageRole.ASSISTANT, 50),
            cjk("u2", MessageRole.USER, 40),
            cjk("a2", MessageRole.ASSISTANT, 40),
            cjk("u3", MessageRole.USER, 20)
        )
        // Raw length is 200, but weighted CJK cost is 800; budget 400 keeps u2 (160) + a2 (160) + u3 (80).
        val trimmed = ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 400)
        assertEquals(listOf("u2", "a2", "u3"), trimmed.map { it.id })
    }

    @Test
    fun oversizedCjkLatestRequestStillPreserved() {
        val u1 = msg("u1", MessageRole.USER, 20).copy(content = "中".repeat(20))
        val u2 = msg("u2", MessageRole.USER, 60).copy(content = "中".repeat(60))
        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(listOf(u1, u2), "", emptySet(), budgetChars = 200).map { it.id })
    }

    @Test
    fun historyWithOnlySystemMessagesIsNeverTrimmed() {
        val empty = emptyList<ChatMessage>()
        assertSame(empty, ContextWindowTrimmer.trim(empty, "x".repeat(10_000), emptySet(), budgetChars = 0))
        val systemOnly = listOf(msg("s1", MessageRole.SYSTEM, 5_000), msg("s2", MessageRole.SYSTEM, 5_000))
        // No user/assistant turns exist to drop, so oversized system text is returned as-is even with a zero budget.
        assertSame(systemOnly, ContextWindowTrimmer.trim(systemOnly, "x".repeat(10_000), emptySet(), budgetChars = 0))
    }

    @Test
    fun malformedAnthropicCompatibleEndpointsUseConservativeBudget() {
        for (url in listOf("localhost:8080/v1", "192.168.1.20:8080/v1", "https://", "https://api.anthropic.com.invalid/v1", "http://localhost:8080/v1", "http://[::1]:8080/v1")) {
            assertEquals(url, ContextWindowPolicy.DEFAULT_BUDGET_CHARS,
                ContextWindowTrimmer.budgetFor(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = url)))
        }
    }

    @Test
    fun defaultAndOfficialAnthropicEndpointsRetainLargeBudget() {
        for (url in listOf("", "   ", "https://api.anthropic.com/v1")) {
            assertEquals(url, ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS,
                ContextWindowTrimmer.budgetFor(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = url)))
        }
    }
}
