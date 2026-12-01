package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ContextMeter
import com.hydrogen.ai.model.ContextUsage
import com.hydrogen.ai.model.ContextWindowPolicy
import com.hydrogen.ai.model.ContextWindowPolicy.IMAGE_COST_CHARS
import com.hydrogen.ai.model.ContextWindowPolicy.Item
import com.hydrogen.ai.model.ContextWindowPolicy.Plan
import com.hydrogen.ai.model.ContextWindowTrimmer
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit01ContextBudgetBoundaryAcceptanceTest {

    private val local = ProviderRoute.values().first { it != ProviderRoute.GOOGLE_AI_STUDIO_DIRECT }

    private fun message(id: String, role: MessageRole, content: String) = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = content,
        createdAtEpochMs = 1L,
        status = MessageStatus.COMPLETED
    )

    @Test
    fun nonCjkUnicodeCostsExactlyOneUnitPerUtf16CodeUnit() {
        val rocket = "\uD83D\uDE80"
        val zwjSequence = "\uD83D\uDC69\u200D\uD83D\uDCBB"
        assertEquals(2, ContextWindowPolicy.estimatedChars(rocket))
        assertEquals(5, ContextWindowPolicy.estimatedChars(zwjSequence))

        val samples = listOf(
            rocket,
            zwjSequence,
            "e\u0301",
            "\u041F\u0440\u0438\u0432\u0435\u0442",
            "\u0645\u0631\u062D\u0628\u0627",
            "\u0928\u092E\u0938\u094D\u0924\u0947",
            "\u0000\uFEFF\u200B",
            "\uD800"
        )
        for (sample in samples) {
            assertEquals(sample, sample.length, ContextWindowPolicy.estimatedChars(sample))
            assertEquals(sample, sample.length.toLong(), ContextWindowPolicy.estimatedCharsLong(sample))
        }
    }

    @Test
    fun weightedEstimateIsAdditiveAcrossMixedScriptConcatenation() {
        val pieces = listOf(
            "",
            "abc",
            "\u4E2D\u6587",
            "\u3042",
            "\uD83D\uDE80",
            "\uAC00",
            " ",
            "\uFF21"
        )
        for (a in pieces) {
            for (b in pieces) {
                assertEquals(
                    "[$a][$b]",
                    ContextWindowPolicy.estimatedChars(a) + ContextWindowPolicy.estimatedChars(b),
                    ContextWindowPolicy.estimatedChars(a + b)
                )
            }
        }
        // 0 + 3 + 8 + 4 + 2 + 4 + 1 + 4
        assertEquals(26, ContextWindowPolicy.estimatedChars(pieces.joinToString("")))
        assertEquals(26, ContextWindowPolicy.estimatedChars(pieces.reversed().joinToString("")))
    }

    @Test
    fun zeroCostItemsFitBehindSystemPromptThatExactlyFillsMaxBudget() {
        val zeroCost = listOf(
            Item(role = "assistant", chars = 0),
            Item(role = "user", chars = 0),
            Item(role = "assistant", chars = 0),
            Item(role = "user", chars = 0)
        )
        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = Int.MAX_VALUE, overBudget = false),
            ContextWindowPolicy.plan(zeroCost, budgetChars = Int.MAX_VALUE, systemPromptChars = Int.MAX_VALUE)
        )

        val oneCharOlder = listOf(Item(role = "user", chars = 1), Item(role = "user", chars = 0))
        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = Int.MAX_VALUE, overBudget = false),
            ContextWindowPolicy.plan(oneCharOlder, budgetChars = Int.MAX_VALUE, systemPromptChars = Int.MAX_VALUE)
        )
    }

    @Test
    fun budgetSweepKeepsMaximalSuffixAndNeverKeepsMoreWithLessBudget() {
        val costs = intArrayOf(7, 3, 11, 5, 2)
        val items = costs.map { Item(role = "user", chars = it) }
        val system = 4
        val total = system + costs.sum()
        var previousKeep = items.size
        for (budget in 1..total + 5) {
            val plan = ContextWindowPolicy.plan(items, budgetChars = budget, systemPromptChars = system)
            val keptCost = system + costs.drop(plan.keepFromIndex).sum()
            assertEquals("budget=$budget", keptCost, plan.usedChars)
            assertEquals("budget=$budget", plan.keepFromIndex, plan.droppedCount)
            assertEquals("budget=$budget", system + costs.last() > budget, plan.overBudget)
            if (plan.overBudget) {
                assertEquals("budget=$budget", items.lastIndex, plan.keepFromIndex)
            } else if (plan.keepFromIndex > 0) {
                assertTrue("budget=$budget", keptCost + costs[plan.keepFromIndex - 1] > budget)
            }
            assertTrue("budget=$budget", plan.keepFromIndex <= previousKeep)
            previousKeep = plan.keepFromIndex
        }
        assertEquals(0, ContextWindowPolicy.plan(items, budgetChars = total, systemPromptChars = system).keepFromIndex)
        assertEquals(1, ContextWindowPolicy.plan(items, budgetChars = total - 1, systemPromptChars = system).keepFromIndex)
    }

    @Test
    fun nearMissRoleNamesAreNotSkippedAtWindowStart() {
        fun window(role: String) = listOf(
            Item(role = "user", chars = 2_000),
            Item(role = role, chars = 100),
            Item(role = "user", chars = 100)
        )
        val nearMisses = listOf("", "   ", "user", "assistants", "tool_call", "fn", "\u0430ssistant", "as sistant")
        for (role in nearMisses) {
            assertEquals(
                "role=[$role]",
                Plan(keepFromIndex = 1, droppedCount = 1, usedChars = 200, overBudget = false),
                ContextWindowPolicy.plan(window(role), budgetChars = 500)
            )
        }
        assertEquals(
            Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 100, overBudget = false),
            ContextWindowPolicy.plan(window("assistant"), budgetChars = 500)
        )
    }

    @Test
    fun systemReservationOverflowDropsZeroCostTurnsExceptNewest() {
        val history = listOf(
            message("s", MessageRole.SYSTEM, "x".repeat(10)),
            message("u1", MessageRole.USER, ""),
            message("a1", MessageRole.ASSISTANT, ""),
            message("u2", MessageRole.USER, "")
        )
        val cjkPrompt = "\u4E2D".repeat(25)
        // Reserved = 25 * 4 + 10 = 110.
        assertSame(history, ContextWindowTrimmer.trim(history, cjkPrompt, emptySet(), budgetChars = 110))
        assertEquals(
            listOf("s", "u2"),
            ContextWindowTrimmer.trim(history, cjkPrompt, emptySet(), budgetChars = 109).map { it.id }
        )
    }

    @Test
    fun trimIsIdempotentAcrossBudgetSweepWithMixedScripts() {
        val history = listOf(
            message("s", MessageRole.SYSTEM, "rules"),
            message("u1", MessageRole.USER, "hello"),
            message("a1", MessageRole.ASSISTANT, "\u4E16\u754C"),
            message("u2", MessageRole.USER, "\uD83D\uDE80 go"),
            message("a2", MessageRole.ASSISTANT, "\u3053\u3093"),
            message("u3", MessageRole.USER, "ok")
        )
        val prompt = "Be brief."
        for (budget in 1..60) {
            val once = ContextWindowTrimmer.trim(history, prompt, emptySet(), budget)
            val twice = ContextWindowTrimmer.trim(once, prompt, emptySet(), budget)
            assertSame("budget=$budget", once, twice)
            assertEquals("budget=$budget", "s", once.first().id)
            assertEquals("budget=$budget", "u3", once.last().id)
            assertEquals(
                "budget=$budget",
                history.map { it.id }.takeLast(once.size - 1),
                once.drop(1).map { it.id }
            )
        }
    }

    @Test
    fun cjkRequestExactlyFillingLargeBudgetIsKeptAloneUntilTwentyMoreKeepsAll() {
        val history = listOf(
            message("u1", MessageRole.USER, "a".repeat(10)),
            message("a1", MessageRole.ASSISTANT, "b".repeat(10)),
            message("u2", MessageRole.USER, "\u4E2D".repeat(100_000))
        )
        val large = ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS
        assertEquals(large, ContextWindowPolicy.estimatedChars(history[2].content))

        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(history, "", emptySet(), large).map { it.id })
        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(history, "", emptySet(), large + 10).map { it.id })
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), large + 20))

        val exact = ContextMeter.measure(history, "", ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)
        assertEquals(ContextUsage(400_020L, large, 2, overLimit = false), exact)
        assertEquals(ContextUsage.Level.TRIMMED, exact.level)
        assertEquals(100, exact.percent)

        val roomy = ContextMeter.measure(history, "", ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, budgetChars = large + 20)
        assertEquals(ContextUsage(400_020L, large + 20, 0, overLimit = false), roomy)
        assertEquals(ContextUsage.Level.NEAR, roomy.level)
        assertEquals(100, roomy.percent)
    }

    @Test
    fun meterReportsUnsaturatedLongTotalWhilePlanSaturates() {
        val history = listOf(message("u1", MessageRole.USER, "x".repeat(10)))
        val usage = ContextMeter.measure(
            history, "", local,
            draftChars = Int.MAX_VALUE,
            draftImages = Int.MAX_VALUE,
            budgetChars = Int.MAX_VALUE
        )
        val draftCost = Int.MAX_VALUE.toLong() * (1L + IMAGE_COST_CHARS)
        assertEquals(10L + draftCost, usage.usedChars)
        assertEquals(1, usage.droppedMessages)
        assertTrue(usage.overLimit)
        assertEquals(ContextUsage.Level.OVER_LIMIT, usage.level)
        assertEquals(100, usage.percent)
        assertEquals((usage.usedChars + 3L) / 4L, usage.approxTokens)

        assertEquals(
            Plan(keepFromIndex = 1, droppedCount = 1, usedChars = Int.MAX_VALUE, overBudget = true),
            ContextWindowPolicy.plan(
                listOf(Item("user", 10), Item("user", Int.MAX_VALUE, Int.MAX_VALUE)),
                budgetChars = Int.MAX_VALUE,
                systemPromptChars = 0
            )
        )
    }

    @Test
    fun emptyInputsMeasureZeroOnEveryRoute() {
        for (route in ProviderRoute.values()) {
            val budget = ContextWindowTrimmer.budgetFor(route)
            val usage = ContextMeter.measure(emptyList(), "", route, draftText = "")
            assertEquals(route.name, ContextUsage(0L, budget, 0, overLimit = false), usage)
            assertEquals(route.name, ContextUsage.Level.HIDDEN, usage.level)
            assertEquals(route.name, "", usage.label)
            assertEquals(route.name, 0, usage.percent)
            assertEquals(route.name, 0f, usage.fraction, 0f)
            assertEquals(route.name, 0L, usage.approxTokens)
        }
    }

    @Test
    fun fractionThresholdConstantsAgreeWithPercentLevelsAcrossFullSweep() {
        for (used in 0..100) {
            val usage = ContextUsage(used.toLong(), 100, 0)
            assertEquals("used=$used", used, usage.percent)
            assertEquals(
                "used=$used",
                usage.fraction >= ContextUsage.NEAR_FRACTION,
                usage.level == ContextUsage.Level.NEAR
            )
            assertEquals(
                "used=$used",
                usage.fraction >= ContextUsage.SHOW_FRACTION,
                usage.level != ContextUsage.Level.HIDDEN
            )
        }
        val tripled = ContextUsage(300L, 100, 0)
        assertEquals(3.0f, tripled.fraction, 0f)
        assertEquals(100, tripled.percent)
        assertEquals(0f, ContextUsage(-5L, 100, 0).fraction, 0f)
        assertEquals(0f, ContextUsage(5L, 0, 0).fraction, 0f)
    }

    @Test
    fun budgetTokensFloorWhileApproxTokensCeilAtFullUsage() {
        val seven = ContextUsage(7L, 7, 0)
        assertEquals(100, seven.percent)
        assertEquals(2L, seven.approxTokens)
        assertEquals(1L, seven.budgetTokens)

        assertEquals(0L, ContextUsage(0L, 3, 0).budgetTokens)
        assertEquals(1L, ContextUsage(0L, 4, 0).budgetTokens)
        assertEquals(6_000L, ContextUsage(0L, ContextWindowPolicy.DEFAULT_BUDGET_CHARS, 0).budgetTokens)
        assertEquals(25_000L, ContextUsage(0L, ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, 0).budgetTokens)
        assertEquals(100_000L, ContextUsage(0L, ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS, 0).budgetTokens)
        assertEquals(536_870_911L, ContextUsage(0L, Int.MAX_VALUE, 0).budgetTokens)

        for (budget in 1..64) {
            val full = ContextUsage(budget.toLong(), budget, 0)
            val gap = full.approxTokens - full.budgetTokens
            assertTrue("budget=$budget", gap in 0L..1L)
            assertEquals("budget=$budget", budget % 4 == 0, gap == 0L)
        }
    }
}
