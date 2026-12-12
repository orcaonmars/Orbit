package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ContextMeter
import com.hydrogen.ai.model.ContextUsage
import com.hydrogen.ai.model.ContextWindowPolicy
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

class Orbit01ContextBudgetRegressionAcceptanceTest {

    private val local = ProviderRoute.LOCAL_OFFLINE

    private fun msg(
        id: String,
        role: MessageRole,
        content: String,
        images: Int = 0
    ): ChatMessage = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = content,
        createdAtEpochMs = 1L,
        status = MessageStatus.COMPLETED,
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

    private fun x(n: Int) = "x".repeat(n)

    @Test
    fun tenThousandTurnHistoryKeepsExactSuffixAndMeterReportsExactTotals() {
        val history = (0 until 10_000).map { i ->
            msg("t$i", if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT, x(10))
        }
        val budget = ContextWindowPolicy.DEFAULT_BUDGET_CHARS

        // 5 reserved + 2399 * 10 fits; 2400 * 10 does not. Window starts at t7601 (assistant), skipped to t7602.
        val trimmed = ContextWindowTrimmer.trim(history, x(5), emptySet(), budget)
        assertEquals(2_398, trimmed.size)
        assertEquals("t7602", trimmed.first().id)
        assertEquals("t9999", trimmed.last().id)

        val usage = ContextMeter.measure(history, x(5), local, budgetChars = budget)
        assertEquals(100_005L, usage.usedChars)
        assertEquals(7_602, usage.droppedMessages)
        assertEquals(history.size - trimmed.size, usage.droppedMessages)
        assertFalse(usage.overLimit)
        assertEquals(ContextUsage.Level.TRIMMED, usage.level)
        assertEquals("Long chat: the oldest 7602 messages aren't sent to this model. They stay in the chat", usage.label)
        assertEquals(25_002L, usage.approxTokens)
        assertEquals(100, usage.percent)
        assertEquals(4.166875f, usage.fraction, 1e-6f)

        // Without the reservation exactly 2400 turns fit and the window starts on a user turn.
        val noSystem = ContextWindowTrimmer.trim(history, "", emptySet(), budget)
        assertEquals(2_400, noSystem.size)
        assertEquals("t7600", noSystem.first().id)
        assertEquals(7_600, ContextMeter.measure(history, "", local, budgetChars = budget).droppedMessages)
    }

    @Test
    fun loneTurnAtAndPastBudgetIsSentUnchangedWhileMeterMovesNearToOverLimit() {
        val budget = ContextWindowPolicy.DEFAULT_BUDGET_CHARS

        for (content in listOf(x(budget), "中".repeat(budget / ContextWindowPolicy.CJK_CHAR_WEIGHT))) {
            val exact = listOf(msg("u", MessageRole.USER, content))
            assertSame(exact, ContextWindowTrimmer.trim(exact, "", emptySet(), budget))
            val atBudget = ContextMeter.measure(exact, "", local, budgetChars = budget)
            assertEquals(budget.toLong(), atBudget.usedChars)
            assertEquals(0, atBudget.droppedMessages)
            assertFalse(atBudget.overLimit)
            assertEquals(ContextUsage.Level.NEAR, atBudget.level)
            assertEquals("This chat is 100% full. Older messages may be left out", atBudget.label)

            // One reserved char pushes the only turn over; it is still sent and nothing is reported dropped.
            assertSame(exact, ContextWindowTrimmer.trim(exact, "x", emptySet(), budget))
            val over = ContextMeter.measure(exact, "x", local, budgetChars = budget)
            assertEquals(budget + 1L, over.usedChars)
            assertEquals(0, over.droppedMessages)
            assertTrue(over.overLimit)
            assertEquals(ContextUsage.Level.OVER_LIMIT, over.level)
            assertEquals(100, over.percent)
            assertEquals(6_001L, over.approxTokens)
        }
    }

    @Test
    fun nonPositiveMeterBudgetDropsAgreeWithTrimmerDefaultFallback() {
        val default = ContextWindowPolicy.DEFAULT_BUDGET_CHARS
        val exact = listOf(msg("u1", MessageRole.USER, x(1)), msg("u2", MessageRole.USER, x(default - 1)))
        val over = listOf(msg("u1", MessageRole.USER, x(2)), msg("u2", MessageRole.USER, x(default - 1)))

        for (budget in intArrayOf(0, -1, Int.MIN_VALUE)) {
            assertSame("budget=$budget", exact, ContextWindowTrimmer.trim(exact, "", emptySet(), budget))
            val exactUsage = ContextMeter.measure(exact, "", local, budgetChars = budget)
            assertEquals(default.toLong(), exactUsage.usedChars)
            assertEquals(0, exactUsage.droppedMessages)
            assertFalse(exactUsage.overLimit)

            val trimmed = ContextWindowTrimmer.trim(over, "", emptySet(), budget)
            assertEquals(listOf("u2"), trimmed.map { it.id })
            val overUsage = ContextMeter.measure(over, "", local, budgetChars = budget)
            assertEquals(default + 1L, overUsage.usedChars)
            assertEquals(over.size - trimmed.size, overUsage.droppedMessages)
            assertFalse(overUsage.overLimit)
            assertEquals(ContextUsage.Level.TRIMMED, overUsage.level)
            assertEquals("Long chat: the oldest message isn't sent to this model. It stays in the chat", overUsage.label)
        }
    }

    @Test
    fun interleavedAndTrailingSystemMessagesAllReserveBudgetAndKeepTheirPositions() {
        val history = listOf(
            msg("s1", MessageRole.SYSTEM, "中".repeat(25)), // 100
            msg("u1", MessageRole.USER, x(300)),
            msg("s2", MessageRole.SYSTEM, x(50)),
            msg("a1", MessageRole.ASSISTANT, x(300)),
            msg("u2", MessageRole.USER, x(200)),
            msg("s3", MessageRole.SYSTEM, "中".repeat(10)) // 40
        )
        val budget = 1_000

        // Reserved 10 + 100 + 50 + 40 = 200, turns 800: exactly 1000.
        assertSame(history, ContextWindowTrimmer.trim(history, x(10), emptySet(), budget))
        val exact = ContextMeter.measure(history, x(10), local, budgetChars = budget)
        assertEquals(1_000L, exact.usedChars)
        assertEquals(0, exact.droppedMessages)
        assertEquals(ContextUsage.Level.NEAR, exact.level)

        // One more reserved char: u1 no longer fits, a1 becomes leading and is skipped.
        val trimmed = ContextWindowTrimmer.trim(history, x(11), emptySet(), budget)
        assertEquals(listOf("s1", "s2", "u2", "s3"), trimmed.map { it.id })
        val over = ContextMeter.measure(history, x(11), local, budgetChars = budget)
        assertEquals(1_001L, over.usedChars)
        assertEquals(2, over.droppedMessages)
        assertFalse(over.overLimit)
        assertEquals("Long chat: the oldest 2 messages aren't sent to this model. They stay in the chat", over.label)
    }

    @Test
    fun anthropicRouteBudgetTiersFollowHostAndDriveTrimming() {
        fun anthropic(url: String) = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = url)
        val direct = ContextWindowTrimmer.budgetFor(anthropic("https://api.anthropic.com/v1"))
        val viaHosted = ContextWindowTrimmer.budgetFor(anthropic("https://openrouter.ai/api/v1"))
        val viaLan = ContextWindowTrimmer.budgetFor(anthropic("http://192.168.1.20:8080/v1"))
        val lookalike = ContextWindowTrimmer.budgetFor(anthropic("https://anthropic.com.example.net/v1"))
        assertEquals(ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS, direct)
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, viaHosted)
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, viaLan)
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, lookalike)

        val history = listOf(
            msg("u1", MessageRole.USER, x(150_000)),
            msg("a1", MessageRole.ASSISTANT, x(1_000)),
            msg("u2", MessageRole.USER, x(1_000))
        )
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), direct))
        assertEquals(0, ContextMeter.measure(history, "", ProviderRoute.ANTHROPIC_MESSAGES, budgetChars = direct).droppedMessages)
        for (budget in intArrayOf(viaHosted, viaLan)) {
            assertEquals(listOf("u2"), ContextWindowTrimmer.trim(history, "", emptySet(), budget).map { it.id })
            assertEquals(2, ContextMeter.measure(history, "", ProviderRoute.ANTHROPIC_MESSAGES, budgetChars = budget).droppedMessages)
        }
    }

    @Test
    fun omittedAttachmentIdsMatchExactlyRegardlessOfCollectionShape() {
        val history = listOf(
            msg("u1", MessageRole.USER, x(10), images = 1),
            msg("a1", MessageRole.ASSISTANT, x(10)),
            msg("u2", MessageRole.USER, x(10))
        )
        val budget = 1_000

        for (nonMatching in listOf(listOf("U1-IMG0"), listOf("u1-img0 "), setOf("u1-img"), emptyList())) {
            assertEquals(
                "omitted=$nonMatching",
                listOf("u2"),
                ContextWindowTrimmer.trim(history, "", nonMatching, budget).map { it.id }
            )
        }
        for (matching in listOf(listOf("u1-img0"), listOf("u1-img0", "u1-img0"), setOf("other", "u1-img0"))) {
            assertSame("omitted=$matching", history, ContextWindowTrimmer.trim(history, "", matching, budget))
        }
    }
}
