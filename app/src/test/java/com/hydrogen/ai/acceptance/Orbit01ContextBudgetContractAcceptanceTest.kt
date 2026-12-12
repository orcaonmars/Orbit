package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ContextMeter
import com.hydrogen.ai.model.ContextUsage
import com.hydrogen.ai.model.ContextWindowPolicy
import com.hydrogen.ai.model.ContextWindowPolicy.Item
import com.hydrogen.ai.model.ContextWindowPolicy.Plan
import com.hydrogen.ai.model.ContextWindowTrimmer
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit01ContextBudgetContractAcceptanceTest {

    private val route = ProviderRoute.LOCAL_OFFLINE

    private fun msg(
        id: String,
        role: MessageRole,
        chars: Int,
        images: Int = 0,
        content: String = "x".repeat(chars)
    ): ChatMessage = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = content,
        createdAtEpochMs = 1L,
        attachments = List(images) { n ->
            AttachmentManifestItem(
                id = "$id-img$n",
                displayName = "p$n.png",
                mimeType = "image/png",
                sizeBytes = 1L,
                localUri = "file:///synthetic/p$n.png"
            )
        },
        status = MessageStatus.COMPLETED
    )

    @Test
    fun exactBudgetEqualityKeepsAllAndOneCharLessTriggersAssistantSkip() {
        val items = listOf(
            Item(role = "user", chars = 300),
            Item(role = "assistant", chars = 300),
            Item(role = "user", chars = 400)
        )
        assertEquals(
            Plan(keepFromIndex = 0, droppedCount = 0, usedChars = 1_000, overBudget = false),
            ContextWindowPolicy.plan(items, budgetChars = 1_000, systemPromptChars = 0)
        )
        // 400 + 300 = 700 fits, + 300 = 1000 > 999; leading assistant at index 1 is then skipped.
        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 400, overBudget = false),
            ContextWindowPolicy.plan(items, budgetChars = 999, systemPromptChars = 0)
        )
        // A single reserved system char has the same effect at budget 1000.
        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 401, overBudget = false),
            ContextWindowPolicy.plan(items, budgetChars = 1_000, systemPromptChars = 1)
        )
    }

    @Test
    fun imageOnlyItemsCostExactlyImageCostAtTheBudgetEdge() {
        val photoOnly = listOf(Item(role = "user", chars = 0, imageCount = 1))
        val cost = ContextWindowPolicy.IMAGE_COST_CHARS
        assertEquals(
            Plan(keepFromIndex = 0, droppedCount = 0, usedChars = cost, overBudget = false),
            ContextWindowPolicy.plan(photoOnly, budgetChars = cost)
        )
        assertEquals(
            Plan(keepFromIndex = 0, droppedCount = 0, usedChars = cost, overBudget = true),
            ContextWindowPolicy.plan(photoOnly, budgetChars = cost - 1)
        )

        val textThenPhoto = listOf(
            Item(role = "user", chars = 1_000),
            Item(role = "user", chars = 0, imageCount = 1)
        )
        assertEquals(
            Plan(keepFromIndex = 0, droppedCount = 0, usedChars = cost + 1_000, overBudget = false),
            ContextWindowPolicy.plan(textThenPhoto, budgetChars = cost + 1_000)
        )
        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = cost, overBudget = false),
            ContextWindowPolicy.plan(textThenPhoto, budgetChars = cost + 999)
        )
    }

    @Test
    fun growingConversationTrimsDeterministicallyAndMeterAgreesAtEveryStep() {
        val budget = 450
        val u1 = msg("u1", MessageRole.USER, 100)
        val a1 = msg("a1", MessageRole.ASSISTANT, 100)
        val u2 = msg("u2", MessageRole.USER, 100)
        val a2 = msg("a2", MessageRole.ASSISTANT, 100)
        val u3 = msg("u3", MessageRole.USER, 100)
        val a3 = msg("a3", MessageRole.ASSISTANT, 100)
        val u4 = msg("u4", MessageRole.USER, 100)

        val step1 = listOf(u1, a1, u2, a2)
        assertSame(step1, ContextWindowTrimmer.trim(step1, "", emptySet(), budget))
        val usage1 = ContextMeter.measure(step1, "", route, budgetChars = budget)
        assertEquals(ContextUsage(400L, budget, 0, overLimit = false), usage1)
        assertEquals(88, usage1.percent)
        assertEquals(ContextUsage.Level.NEAR, usage1.level)

        val step2 = step1 + u3
        val trimmed2 = ContextWindowTrimmer.trim(step2, "", emptySet(), budget)
        assertEquals(listOf("u2", "a2", "u3"), trimmed2.map { it.id })
        val usage2 = ContextMeter.measure(step2, "", route, budgetChars = budget)
        assertEquals(ContextUsage(500L, budget, 2, overLimit = false), usage2)
        assertEquals("Long chat: the oldest 2 messages aren't sent to this model. They stay in the chat", usage2.label)

        val step3 = step2 + a3
        val trimmed3 = ContextWindowTrimmer.trim(step3, "", emptySet(), budget)
        assertEquals(listOf("u2", "a2", "u3", "a3"), trimmed3.map { it.id })
        val usage3 = ContextMeter.measure(step3, "", route, budgetChars = budget)
        assertEquals(ContextUsage(600L, budget, 2, overLimit = false), usage3)

        val step4 = step3 + u4
        val trimmed4 = ContextWindowTrimmer.trim(step4, "", emptySet(), budget)
        assertEquals(listOf("u3", "a3", "u4"), trimmed4.map { it.id })
        val usage4 = ContextMeter.measure(step4, "", route, budgetChars = budget)
        assertEquals(ContextUsage(700L, budget, 4, overLimit = false), usage4)
        assertEquals(step4.size - trimmed4.size, usage4.droppedMessages)
        assertEquals(ContextUsage.Level.TRIMMED, usage4.level)
    }

    @Test
    fun systemMessageAndWeightedPromptShareReservationUntilPromptAloneOverflows() {
        val history = listOf(
            msg("s", MessageRole.SYSTEM, 50),
            msg("u1", MessageRole.USER, 200),
            msg("a1", MessageRole.ASSISTANT, 100),
            msg("u2", MessageRole.USER, 100)
        )
        val budget = 450
        val promptFits = "\u4E2D".repeat(25)
        assertEquals(100, ContextWindowPolicy.estimatedChars(promptFits))

        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 250, overBudget = false),
            ContextWindowPolicy.plan(
                listOf(Item("user", 200), Item("assistant", 100), Item("user", 100)),
                budgetChars = budget,
                systemPromptChars = 150
            )
        )
        assertEquals(listOf("s", "u2"), ContextWindowTrimmer.trim(history, promptFits, emptySet(), budget).map { it.id })
        val fitting = ContextMeter.measure(history, promptFits, route, budgetChars = budget)
        assertEquals(ContextUsage(550L, budget, 2, overLimit = false), fitting)
        assertEquals(ContextUsage.Level.TRIMMED, fitting.level)

        val promptOverflows = "\u4E2D".repeat(100)
        assertEquals(listOf("s", "u2"), ContextWindowTrimmer.trim(history, promptOverflows, emptySet(), budget).map { it.id })
        val overflowing = ContextMeter.measure(history, promptOverflows, route, budgetChars = budget)
        assertEquals(ContextUsage(850L, budget, 2, overLimit = true), overflowing)
        assertEquals(ContextUsage.Level.OVER_LIMIT, overflowing.level)
        assertEquals("Current prompt or instructions may be too large for this model", overflowing.label)
    }

    @Test
    fun partialAttachmentOmissionRestoresHistoryForTrimmerAndMeter() {
        val u1 = msg("u1", MessageRole.USER, 10, images = 2)
        val history = listOf(u1, msg("a1", MessageRole.ASSISTANT, 10), msg("u2", MessageRole.USER, 10))
        val budget = 3_100

        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(history, "", emptySet(), budget).map { it.id })
        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(history, "", setOf("unrelated-id"), budget).map { it.id })
        assertSame(history, ContextWindowTrimmer.trim(history, "", setOf("u1-img1"), budget))
        assertSame(history, ContextWindowTrimmer.trim(history, "", setOf("u1-img0", "u1-img1"), budget))

        val full = ContextMeter.measure(history, "", route, budgetChars = budget)
        assertEquals(ContextUsage(6_030L, budget, 2, overLimit = false), full)

        val oneFlagged = u1.copy(
            attachments = u1.attachments.mapIndexed { i, a -> if (i == 1) a.copy(omittedFromRemote = true) else a }
        )
        val partial = ContextMeter.measure(listOf(oneFlagged) + history.drop(1), "", route, budgetChars = budget)
        assertEquals(ContextUsage(3_030L, budget, 0, overLimit = false), partial)
        assertEquals(97, partial.percent)
        assertEquals("This chat is 97% full. Older messages may be left out", partial.label)
    }

    @Test
    fun mixedScriptDraftWeightingMatchesExplicitCharsAndTrimsAfterSend() {
        val draft = "Hello, \u4E16\u754C! \uD83D\uDE80"
        val fullwidth = "\uFF28\uFF45\uFF4C\uFF4C\uFF4F\u3000\u4E16\u754C\u3002"
        assertEquals(19, ContextWindowPolicy.estimatedChars(draft))
        assertEquals(36, ContextWindowPolicy.estimatedChars(fullwidth))

        val byText = ContextMeter.measure(emptyList(), "", route, draftText = draft, budgetChars = 100)
        val byChars = ContextMeter.measure(emptyList(), "", route, draftChars = 19, budgetChars = 100)
        assertEquals(ContextUsage(19L, 100, 0, overLimit = false), byText)
        assertEquals(byChars, byText)

        val history = listOf(msg("u1", MessageRole.USER, 0, content = fullwidth))
        val beforeSend = ContextMeter.measure(history, "", route, draftText = draft, budgetChars = 50)
        assertEquals(ContextUsage(55L, 50, 1, overLimit = false), beforeSend)
        assertEquals(ContextUsage.Level.TRIMMED, beforeSend.level)

        val afterSend = history + msg("u2", MessageRole.USER, 0, content = draft)
        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(afterSend, "", emptySet(), 50).map { it.id })
        assertEquals(beforeSend, ContextMeter.measure(afterSend, "", route, budgetChars = 50))
    }

    @Test
    fun nonPositiveTrimBudgetFallsBackToDefaultAtExactBoundary() {
        val default = ContextWindowPolicy.DEFAULT_BUDGET_CHARS
        val overByOne = listOf(
            msg("u1", MessageRole.USER, 100),
            msg("a1", MessageRole.ASSISTANT, default - 100),
            msg("u2", MessageRole.USER, 1)
        )
        for (budget in intArrayOf(0, -5, default)) {
            assertEquals(
                "budget=$budget",
                listOf("u2"),
                ContextWindowTrimmer.trim(overByOne, "", emptySet(), budget).map { it.id }
            )
        }

        val exactFit = listOf(
            msg("u1", MessageRole.USER, 99),
            msg("a1", MessageRole.ASSISTANT, default - 100),
            msg("u2", MessageRole.USER, 1)
        )
        assertSame(exactFit, ContextWindowTrimmer.trim(exactFit, "", emptySet(), 0))

        val usage = ContextMeter.measure(overByOne, "", route, budgetChars = 0)
        assertEquals(2, usage.droppedMessages)
        assertEquals(default, usage.budgetChars)
        assertEquals(100, usage.percent)
        assertEquals(ContextMeter.measure(overByOne, "", route, budgetChars = default), usage)
        assertEquals(ContextMeter.measure(overByOne, "", route, budgetChars = -5), usage)
        assertEquals(ContextUsage.Level.TRIMMED, usage.level)
    }

    @Test
    fun draftGrowthCrossesEveryMeterLevelAtExactPercentBoundaries() {
        val budget = ContextWindowPolicy.DEFAULT_BUDGET_CHARS
        fun at(chars: Int) = ContextMeter.measure(emptyList(), "", route, draftChars = chars, budgetChars = budget)

        assertEquals(49, at(11_999).percent)
        assertEquals(ContextUsage.Level.HIDDEN, at(11_999).level)
        assertEquals("", at(11_999).label)

        val half = at(12_000)
        assertEquals(ContextUsage.Level.NOTICE, half.level)
        assertEquals("This chat is 50% full", half.label)
        assertEquals(0.5f, half.fraction, 0f)
        assertEquals(3_000L, half.approxTokens)
        assertEquals(6_000L, half.budgetTokens)

        assertEquals(84, at(20_399).percent)
        assertEquals(ContextUsage.Level.NOTICE, at(20_399).level)
        assertEquals(ContextUsage.Level.NEAR, at(20_400).level)

        val full = at(budget)
        assertEquals("This chat is 100% full. Older messages may be left out", full.label)
        assertFalse(full.overLimit)

        val over = at(budget + 1)
        assertEquals(ContextUsage(budget + 1L, budget, 0, overLimit = true), over)
        assertEquals(100, over.percent)
        assertEquals(6_001L, over.approxTokens)
        assertEquals(ContextUsage.Level.OVER_LIMIT, over.level)
    }

    @Test
    fun compactLabelsAtFormatterCutoversAndNegativeInputs() {
        assertEquals("0", ContextMeter.compact(Long.MIN_VALUE))
        assertEquals("0", ContextMeter.compact(-1L))
        assertEquals("0", ContextMeter.compact(0L))
        assertEquals("999", ContextMeter.compact(999L))
        assertEquals("1k", ContextMeter.compact(1_000L))
        assertEquals("1.5k", ContextMeter.compact(1_500L))
        assertEquals("9.9k", ContextMeter.compact(9_949L))
        assertEquals("10k", ContextMeter.compact(9_950L))
        assertEquals("10k", ContextMeter.compact(10_499L))
        assertEquals("11k", ContextMeter.compact(10_500L))
    }

    @Test
    fun hostedBudgetResolutionUsesExactDomainSuffixesAndDrivesTrimming() {
        fun relay(url: String) = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url)
        val default = ContextWindowPolicy.DEFAULT_BUDGET_CHARS
        val hosted = ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS

        assertEquals(default, ContextWindowTrimmer.budgetFor(ProviderRoute.LOCAL_OFFLINE))
        assertEquals(
            default,
            ContextWindowTrimmer.budgetFor(RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, baseUrl = "https://api.openai.com/v1"))
        )
        assertEquals(hosted, ContextWindowTrimmer.budgetFor(relay("https://api.groq.com/openai/v1")))
        assertEquals(hosted, ContextWindowTrimmer.budgetFor(relay("https://API.MISTRAL.AI/v1")))
        val lookalike = ContextWindowTrimmer.budgetFor(relay("https://openai.com.attacker.example/v1"))
        assertEquals(default, lookalike)

        val history = listOf(
            msg("u1", MessageRole.USER, 20_000),
            msg("a1", MessageRole.ASSISTANT, 5_000),
            msg("u2", MessageRole.USER, 100)
        )
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), hosted))
        val trimmed = ContextWindowTrimmer.trim(history, "", emptySet(), lookalike)
        assertEquals(listOf("u2"), trimmed.map { it.id })
        assertTrue(ContextMeter.measure(history, "", route, budgetChars = lookalike).droppedMessages == 2)
    }
}
