package com.hydrogen.ai.model

import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextMeterTest {
    private val local = ProviderRoute.values().first { it != ProviderRoute.GOOGLE_AI_STUDIO_DIRECT }

    @Test
    fun aggregateSystemOverflowRemainsFlaggedAfterInterruptedDraftWorkflow() {
        val budget = Int.MAX_VALUE
        fun usage(messages: List<ChatMessage>, draft: String = "") =
            ContextMeter.measure(
                messages, "", local, draftText = draft, budgetChars = budget
            )

        assertEquals(ContextUsage(0L, budget, 0), usage(emptyList()))
        val request = msg(MessageRole.USER, 10)
        val partial = msg(MessageRole.ASSISTANT, 8, MessageStatus.STREAMING)
        val blank = msg(MessageRole.ASSISTANT, 0)
        val history = listOf(request, partial, blank)
        val original = history.toList()
        val baseline = ContextUsage(10L, budget, 0)
        assertEquals(baseline, usage(history))
        assertEquals(baseline, usage(history, ""))
        assertEquals(ContextUsage(14L, budget, 0), usage(history, "中"))
        assertEquals(baseline, usage(history, ""))

        val completed = history.map {
            if (it.id == partial.id) it.copy(status = MessageStatus.COMPLETED) else it
        }
        assertEquals(ContextUsage(18L, budget, 0), usage(completed))
        val failed = history.map {
            if (it.id == partial.id) it.copy(status = MessageStatus.FAILED) else it
        }
        assertEquals(baseline, usage(failed))

        val latest = msg(MessageRole.USER, 0)
        val interrupted = failed + latest
        val sendable = interrupted.filter(ContextMeter::isSent)
        assertEquals(listOf(request, latest), sendable)
        val retained = ContextWindowTrimmer.trim(sendable, "", emptySet(), budget)
        assertEquals(sendable, retained)
        assertEquals(retained, ContextWindowTrimmer.trim(retained, "", emptySet(), budget))
        assertEquals(
            ContextWindowPolicy.Plan(0, 0, 10, false),
            ContextWindowPolicy.plan(
                listOf(ContextWindowPolicy.Item("user", 10), ContextWindowPolicy.Item("user", 0)),
                budgetChars = budget
            )
        )

        // Shared bounded text: 2048 * 262144 * 4 = 2147483648 reserved characters.
        val instruction = msg(MessageRole.SYSTEM, 0).copy(content = "中".repeat(262_144))
        val systems = List(2_048) {
            instruction.copy(id = "s$it", correlationId = "s$it")
        }
        val finalHistory = systems + interrupted
        val finalUsage = usage(finalHistory)
        assertEquals(ContextUsage(2_147_483_658L, budget, 1, overLimit = true), finalUsage)
        assertEquals(ContextUsage.Level.OVER_LIMIT, finalUsage.level)
        assertEquals(536_870_915L, finalUsage.approxTokens)
        assertEquals(100, finalUsage.percent)
        assertEquals(
            systems + latest,
            ContextWindowTrimmer.trim(finalHistory.filter(ContextMeter::isSent), "", emptySet(), budget)
        )
        assertEquals(original, history)
    }

    @Test
    fun nonPositiveMeterBudgetFallsBackToDefault() {
        val history = listOf(msg(MessageRole.USER, 21_000))
        for (budget in intArrayOf(0, -1)) {
            val empty = ContextMeter.measure(emptyList(), "x", local, budgetChars = budget)
            assertEquals(ContextUsage(1L, 24_000, 0), empty)
            val draft = ContextMeter.measure(
                emptyList(), "x", local, draftChars = 1, budgetChars = budget
            )
            assertEquals(ContextUsage(2L, 24_000, 0), draft)
            assertEquals(
                draft,
                ContextMeter.measure(emptyList(), "x", local, draftText = "x", budgetChars = budget)
            )
            val usage = ContextMeter.measure(history, "", local, budgetChars = budget)
            assertEquals(ContextUsage(21_000L, 24_000, 0), usage)
            assertEquals(87, usage.percent)
            assertEquals(ContextUsage.Level.NEAR, usage.level)
        }
    }

    @Test
    fun exactWholePercentAndLevelsAtLargeBudgetBoundaries() {
        val budget = Int.MAX_VALUE
        val justBelowHalf = budget.toLong() / 2L
        val justBelowNear = budget.toLong() * 85L / 100L
        val belowHalf = ContextUsage(justBelowHalf, budget, 0)
        val belowNear = ContextUsage(justBelowNear, budget, 0)
        assertEquals(99, ContextUsage(budget.toLong() - 1L, budget, 0).percent)
        assertEquals(49, belowHalf.percent)
        assertEquals(ContextUsage.Level.HIDDEN, belowHalf.level)
        assertEquals(ContextUsage.Level.NOTICE, ContextUsage(justBelowHalf + 1L, budget, 0).level)
        assertEquals(84, belowNear.percent)
        assertEquals(ContextUsage.Level.NOTICE, belowNear.level)
        assertEquals(ContextUsage.Level.NEAR, ContextUsage(justBelowNear + 1L, budget, 0).level)
        assertEquals(0, ContextUsage(Long.MIN_VALUE, budget, 0).percent)
        assertEquals(100, ContextUsage(Long.MAX_VALUE, budget, 0).percent)
        assertEquals(0, ContextUsage(Long.MAX_VALUE, 0, 0).percent)
        assertEquals(0, ContextUsage(Long.MAX_VALUE, -1, 0).percent)
    }

    private fun msg(
        role: MessageRole,
        chars: Int,
        status: MessageStatus = MessageStatus.COMPLETED
    ): ChatMessage = ChatMessage(
        id = "m${counter}",
        correlationId = "c${counter++}",
        role = role,
        content = "x".repeat(chars),
        createdAtEpochMs = 0L,
        status = status
    )

    private var counter = 0

    @Test
    fun shortChatIsHidden() {
        val usage = ContextMeter.measure(listOf(msg(MessageRole.USER, 200), msg(MessageRole.ASSISTANT, 400)), "", local)
        assertEquals(ContextUsage.Level.HIDDEN, usage.level)
        assertEquals("", usage.label)
        assertEquals(600L, usage.usedChars)
    }

    @Test
    fun thresholdsAndLabel() {
        val budget = ContextWindowTrimmer.budgetFor(local)
        val notice = ContextMeter.measure(listOf(msg(MessageRole.USER, budget / 2)), "", local)
        assertEquals(ContextUsage.Level.NOTICE, notice.level)
        assertEquals("This chat is 50% full", notice.label)
        val near = ContextMeter.measure(listOf(msg(MessageRole.USER, (budget * 0.9).toInt())), "", local)
        assertEquals(ContextUsage.Level.NEAR, near.level)
        assertEquals("This chat is 90% full. Older messages may be left out", near.label)
        assertEquals(100, ContextUsage(usedChars = 30, budgetChars = 10, droppedMessages = 0).percent)
    }

    @Test
    fun trimmingMatchesSendPathPolicy() {
        val budget = ContextWindowTrimmer.budgetFor(local)
        val messages = (0 until 8).map { i ->
            msg(if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT, budget / 5)
        }
        val usage = ContextMeter.measure(messages, "Be brief.", local)
        val plan = ContextWindowPolicy.plan(
            items = messages.map { ContextWindowPolicy.Item(it.role.name.lowercase(), it.content.length, 0) },
            budgetChars = budget,
            systemPromptChars = "Be brief.".length
        )
        assertTrue(plan.droppedCount > 0)
        assertEquals(plan.droppedCount, usage.droppedMessages)
        assertEquals(ContextUsage.Level.TRIMMED, usage.level)
        assertEquals("Long chat: the oldest ${plan.droppedCount} messages are no longer sent", usage.label)
        assertEquals(
            "Long chat: the oldest message is no longer sent",
            ContextUsage(usedChars = 1, budgetChars = 10, droppedMessages = 1).label
        )
    }

    @Test
    fun failedAndEmptyRepliesAreNotCounted() {
        val messages = listOf(
            msg(MessageRole.USER, 100),
            msg(MessageRole.ASSISTANT, 5_000, MessageStatus.FAILED),
            msg(MessageRole.ASSISTANT, 0),
            msg(MessageRole.ASSISTANT, 300, MessageStatus.STREAMING)
        )
        assertEquals(100L, ContextMeter.measure(messages, "", local).usedChars)
    }

    @Test
    fun draftTextImagesAndSystemPromptCount() {
        val usage = ContextMeter.measure(
            messages = listOf(msg(MessageRole.USER, 100)),
            systemPrompt = "x".repeat(50),
            route = local,
            draftChars = 20,
            draftImages = 2
        )
        assertEquals(50L + 100 + 20 + 2L * ContextWindowPolicy.IMAGE_COST_CHARS, usage.usedChars)
        assertEquals(0, ContextMeter.measure(emptyList(), "", local).droppedMessages)
    }

    @Test
    fun googleRouteHasLargeBudget() {
        val usage = ContextMeter.measure(
            listOf(msg(MessageRole.USER, 30_000)), "", ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
        )
        assertEquals(ContextUsage.Level.HIDDEN, usage.level)
        assertEquals(0, usage.droppedMessages)
    }

    @Test
    fun estimatedTokensSaturateSafelyForExtremeCharacterCounts() {
        assertEquals(Long.MAX_VALUE / 4L + 1L, ContextUsage(Long.MAX_VALUE, 1, 0).approxTokens)
        assertEquals(0L, ContextUsage(-1L, 1, 0).approxTokens)
        assertEquals(0L, ContextUsage(0L, 1, 0).approxTokens)
        assertEquals(1L, ContextUsage(1L, 1, 0).approxTokens)
        assertEquals(2L, ContextUsage(8L, 1, 0).approxTokens)
    }

    @Test
    fun compactFormattingAvoidsLongOverflow() {
        assertEquals("9223372036854776k", ContextMeter.compact(Long.MAX_VALUE))
        assertEquals("9223372036854776k", ContextMeter.compact(Long.MAX_VALUE - 1L))
    }

    @Test
    fun compactFormatting() {
        assertEquals("950", ContextMeter.compact(950))
        assertEquals("6k", ContextMeter.compact(6_000))
        assertEquals("4.2k", ContextMeter.compact(4_200))
        assertEquals("10k", ContextMeter.compact(9_990))
        assertEquals("100k", ContextMeter.compact(100_000))
    }
    @Test
    fun oversizedDraftIsDistinguishedFromHistoryTrimming() {
        val budget = ContextWindowTrimmer.budgetFor(local)
        val usage = ContextMeter.measure(listOf(msg(MessageRole.USER, 100)), "", local, draftChars = budget + 1)
        assertEquals("OVER_LIMIT", usage.level.name)
        assertTrue(usage.label.contains("too large", ignoreCase = true))
        assertEquals(1, usage.droppedMessages)
    }

    @Test
    fun oversizedSystemPromptAloneIsFlagged() {
        val budget = ContextWindowTrimmer.budgetFor(local)
        val usage = ContextMeter.measure(emptyList(), "x".repeat(budget + 1), local)
        assertEquals("OVER_LIMIT", usage.level.name)
        assertTrue(usage.label.contains("too large", ignoreCase = true))
    }

    @Test
    fun cjkMeterMatchesTrimmerAndEstimatesTokens() {
        fun cjk(role: MessageRole, chars: Int) = msg(role, chars).copy(content = "中".repeat(chars))
        val messages = listOf(
            cjk(MessageRole.USER, 50),
            cjk(MessageRole.ASSISTANT, 50),
            cjk(MessageRole.USER, 40),
            cjk(MessageRole.ASSISTANT, 40),
            cjk(MessageRole.USER, 20)
        )
        val usage = ContextMeter.measure(messages, "", local, budgetChars = 400)
        val trimmed = ContextWindowTrimmer.trim(messages, "", emptySet(), budgetChars = 400)
        assertEquals(800L, usage.usedChars)
        assertEquals(200L, usage.approxTokens)
        assertEquals(messages.size - trimmed.size, usage.droppedMessages)
        assertEquals(ContextUsage.Level.TRIMMED, usage.level)
    }

    @Test
    fun cjkSystemPromptReservesWeightedBudget() {
        val usage = ContextMeter.measure(emptyList(), "中".repeat(60), local, budgetChars = 200)
        assertEquals(240L, usage.usedChars)
        assertEquals(ContextUsage.Level.OVER_LIMIT, usage.level)
    }

    @Test
    fun draftEstimateMatchesSentMessageForCjkEmojiAndMixedText() {
        val history = listOf(
            msg(MessageRole.USER, 40),
            msg(MessageRole.ASSISTANT, 40)
        )
        val drafts = listOf(
            "中".repeat(60),
            "🚀🎉".repeat(30),
            "Hello 世界 🚀 test 日本語 👍"
        )
        for (draft in drafts) {
            val beforeSend = ContextMeter.measure(
                messages = history,
                systemPrompt = "Be brief.",
                route = local,
                draftText = draft,
                budgetChars = 300
            )
            val sent = msg(MessageRole.USER, 0).copy(content = draft)
            val afterSend = ContextMeter.measure(
                messages = history + sent,
                systemPrompt = "Be brief.",
                route = local,
                budgetChars = 300
            )
            assertEquals(afterSend, beforeSend)
        }
    }

    @Test
    fun sameLengthLatinToCjkDraftReplacementRecomputesWeightedUsage() {
        val latin = "a".repeat(60)
        val cjk = "中".repeat(60)
        assertEquals(latin.length, cjk.length)

        val latinUsage = ContextMeter.measure(emptyList(), "", local, draftText = latin, budgetChars = 200)
        val cjkUsage = ContextMeter.measure(emptyList(), "", local, draftText = cjk, budgetChars = 200)

        assertEquals(60L, latinUsage.usedChars)
        assertEquals(ContextUsage.Level.HIDDEN, latinUsage.level)
        assertFalse(latinUsage.overLimit)

        assertEquals(240L, cjkUsage.usedChars)
        assertEquals(ContextUsage.Level.OVER_LIMIT, cjkUsage.level)
        assertTrue(cjkUsage.overLimit)
    }
    @Test fun chatComposerBindsFullDraftTextToMeterAndRememberKey() {
        val source = String(Files.readAllBytes(Paths.get("src/main/java/com/hydrogen/ai/ui/ChatScreen.kt")), Charsets.UTF_8)
        val binding = source.substringAfter("val contextUsage = remember(", missingDelimiterValue = "")
            .substringBefore("// Voice chat")
        assertTrue("composer context binding missing", binding.isNotEmpty())
        assertFalse("same-length edits must invalidate cached usage", binding.contains("state.draftText.length"))
        assertTrue(binding.substringBefore(") {").contains("state.draftText,"))
        assertTrue("composer must use weighted text overload", binding.contains("draftText = state.draftText"))
    }

}
