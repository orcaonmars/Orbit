package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ChatSearch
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

class Orbit01ContextBudgetWorkflowAcceptanceTest {

    private fun message(
        id: String,
        role: MessageRole,
        content: String,
        status: MessageStatus = MessageStatus.COMPLETED,
        attachments: List<AttachmentManifestItem> = emptyList()
    ): ChatMessage = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = content,
        createdAtEpochMs = 1L,
        status = status,
        attachments = attachments
    )

    private fun photos(ownerId: String, count: Int): List<AttachmentManifestItem> = List(count) { n ->
        AttachmentManifestItem(
            id = "$ownerId-img$n",
            displayName = "p$n.png",
            mimeType = "image/png",
            sizeBytes = 1L,
            localUri = "file:///synthetic/p$n.png"
        )
    }

    @Test
    fun sendFilterMustRunBeforeTrimSoMeterDropCountMatchesSentHistory() {
        val history = listOf(
            message("u1", MessageRole.USER, "x".repeat(400)),
            message("a1", MessageRole.ASSISTANT, "x".repeat(5_000), MessageStatus.FAILED),
            message("u2", MessageRole.USER, "x".repeat(300)),
            message("a2", MessageRole.ASSISTANT, "x".repeat(300)),
            message("a3", MessageRole.ASSISTANT, "   "),
            message("u3", MessageRole.USER, "x".repeat(300))
        )
        val budget = 1_000

        val sendable = history.filter(ContextMeter::isSent)
        assertEquals(listOf("u1", "u2", "a2", "u3"), sendable.map { it.id })

        val trimmedSendable = ContextWindowTrimmer.trim(sendable, "", emptySet(), budget)
        assertEquals(listOf("u2", "a2", "u3"), trimmedSendable.map { it.id })

        val usage = ContextMeter.measure(history, "", ProviderRoute.LOCAL_OFFLINE, budgetChars = budget)
        assertEquals(ContextUsage(1_300L, budget, 1, overLimit = false), usage)
        assertEquals(sendable.size - trimmedSendable.size, usage.droppedMessages)
        assertEquals(ContextUsage.Level.TRIMMED, usage.level)
        assertEquals("Long chat: the oldest message isn't sent to this model. It stays in the chat", usage.label)

        // Trimming the unfiltered history counts the failed 5,000-char reply and drops one more turn.
        val trimmedRaw = ContextWindowTrimmer.trim(history, "", emptySet(), budget)
        assertEquals(listOf("u2", "a2", "a3", "u3"), trimmedRaw.map { it.id })
        assertEquals(2, history.size - trimmedRaw.size)
    }

    @Test
    fun caseInsensitiveHostedHostAndLocalRouteOverrideDecidePhotoDraftOutcome() {
        val hosted = ContextWindowTrimmer.budgetFor(
            RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "  https://API.Groq.COM/openai/v1  ")
        )
        val localOverride = ContextWindowTrimmer.budgetFor(
            RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, baseUrl = "https://api.openai.com/v1")
        )
        assertEquals(ContextWindowTrimmer.HOSTED_CONTEXT_BUDGET_CHARS, hosted)
        assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, localOverride)

        val history = listOf(
            message("u1", MessageRole.USER, "x".repeat(2_000)),
            message("a1", MessageRole.ASSISTANT, "x".repeat(4_000))
        )
        val draftCost = 200 + 10 * ContextWindowPolicy.IMAGE_COST_CHARS

        val hostedUsage = ContextMeter.measure(
            history, "", ProviderRoute.GEMINI_HYDROGEN_RELAY,
            draftChars = 200, draftImages = 10, budgetChars = hosted
        )
        assertEquals(ContextUsage(6_000L + draftCost, hosted, 0, overLimit = false), hostedUsage)
        assertEquals(36, hostedUsage.percent)
        assertEquals(ContextUsage.Level.HIDDEN, hostedUsage.level)

        val localUsage = ContextMeter.measure(
            history, "", ProviderRoute.LOCAL_OFFLINE,
            draftChars = 200, draftImages = 10, budgetChars = localOverride
        )
        assertEquals(ContextUsage(6_000L + draftCost, localOverride, 2, overLimit = true), localUsage)
        assertEquals(ContextUsage.Level.OVER_LIMIT, localUsage.level)

        val sent = history + message("u2", MessageRole.USER, "x".repeat(200), attachments = photos("u2", 10))
        assertSame(sent, ContextWindowTrimmer.trim(sent, "", emptySet(), hosted))
        assertEquals(listOf("u2"), ContextWindowTrimmer.trim(sent, "", emptySet(), localOverride).map { it.id })
    }

    @Test
    fun cjkWeightingMovesCompactCharLabelAcrossCutoverWhileTokenLabelStays() {
        val route = ProviderRoute.LOCAL_OFFLINE
        val below = ContextMeter.measure(listOf(message("u", MessageRole.USER, "語".repeat(2_487))), "", route)
        val above = ContextMeter.measure(listOf(message("u", MessageRole.USER, "語".repeat(2_488))), "", route)
        val latin = ContextMeter.measure(listOf(message("u", MessageRole.USER, "a".repeat(2_487))), "", route)

        assertEquals(9_948L, below.usedChars)
        assertEquals("9.9k", ContextMeter.compact(below.usedChars))
        assertEquals(2_487L, below.approxTokens)
        assertEquals("2.5k", ContextMeter.compact(below.approxTokens))

        assertEquals(9_952L, above.usedChars)
        assertEquals("10k", ContextMeter.compact(above.usedChars))
        assertEquals(2_488L, above.approxTokens)
        assertEquals("2.5k", ContextMeter.compact(above.approxTokens))

        assertEquals(2_487L, latin.usedChars)
        assertEquals("2.5k", ContextMeter.compact(latin.usedChars))
        assertEquals(622L, latin.approxTokens)
        assertEquals("622", ContextMeter.compact(latin.approxTokens))

        for (usage in listOf(below, above, latin)) {
            assertEquals(ContextWindowPolicy.DEFAULT_BUDGET_CHARS, usage.budgetChars)
            assertEquals(6_000L, usage.budgetTokens)
            assertEquals("6k", ContextMeter.compact(usage.budgetTokens))
            assertEquals(ContextUsage.Level.HIDDEN, usage.level)
        }
        assertEquals(41, above.percent)
    }

    @Test
    fun leadingAssistantSkipAgreesAcrossPolicyTrimmerAndMeterWithInterleavedSystemMessage() {
        val history = listOf(
            message("u1", MessageRole.USER, "x".repeat(500)),
            message("s", MessageRole.SYSTEM, "x".repeat(40)),
            message("a1", MessageRole.ASSISTANT, "x".repeat(100)),
            message("u2", MessageRole.USER, "x".repeat(100)),
            message("a2", MessageRole.ASSISTANT, "x".repeat(100))
        )
        val items = listOf(
            ContextWindowPolicy.Item("user", 500),
            ContextWindowPolicy.Item("assistant", 100),
            ContextWindowPolicy.Item("user", 100),
            ContextWindowPolicy.Item("assistant", 100)
        )

        for (budget in intArrayOf(400, 839)) {
            assertEquals(
                "budget=$budget",
                ContextWindowPolicy.Plan(keepFromIndex = 2, droppedCount = 2, usedChars = 240, overBudget = false),
                ContextWindowPolicy.plan(items, budget, systemPromptChars = 40)
            )
            assertEquals(
                listOf("s", "u2", "a2"),
                ContextWindowTrimmer.trim(history, "", emptySet(), budget).map { it.id }
            )
            val usage = ContextMeter.measure(history, "", ProviderRoute.LOCAL_OFFLINE, budgetChars = budget)
            assertEquals(ContextUsage(840L, budget, 2, overLimit = false), usage)
            assertEquals("Long chat: the oldest 2 messages aren't sent to this model. They stay in the chat", usage.label)
        }

        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), 840))
        val full = ContextMeter.measure(history, "", ProviderRoute.LOCAL_OFFLINE, budgetChars = 840)
        assertEquals(ContextUsage(840L, 840, 0, overLimit = false), full)
        assertEquals("This chat is 100% full. Older messages may be left out", full.label)
    }

    @Test
    fun draftWithPhotosMeasuresSameBeforeAndAfterSendAndOmissionFlipsTrimToKeepAll() {
        val history = listOf(
            message("u1", MessageRole.USER, "x".repeat(2_000)),
            message("a1", MessageRole.ASSISTANT, "x".repeat(1_000))
        )
        val draft = "Look 看看"
        assertEquals(13, ContextWindowPolicy.estimatedChars(draft))
        val budget = 7_000

        val beforeSend = ContextMeter.measure(
            history, "", ProviderRoute.LOCAL_OFFLINE,
            draftText = draft, draftImages = 2, budgetChars = budget
        )
        val sent = message("sent", MessageRole.USER, draft, attachments = photos("sent", 2))
        val afterSend = ContextMeter.measure(history + sent, "", ProviderRoute.LOCAL_OFFLINE, budgetChars = budget)
        assertEquals(ContextUsage(9_013L, budget, 2, overLimit = false), beforeSend)
        assertEquals(beforeSend, afterSend)
        assertEquals(
            listOf("sent"),
            ContextWindowTrimmer.trim(history + sent, "", emptySet(), budget).map { it.id }
        )

        val withOmission = history + sent
        assertSame(withOmission, ContextWindowTrimmer.trim(withOmission, "", setOf("sent-img1"), budget))

        val sentOmitted = sent.copy(
            attachments = sent.attachments.mapIndexed { n, a -> if (n == 1) a.copy(omittedFromRemote = true) else a }
        )
        val omittedUsage = ContextMeter.measure(history + sentOmitted, "", ProviderRoute.LOCAL_OFFLINE, budgetChars = budget)
        assertEquals(ContextUsage(6_013L, budget, 0, overLimit = false), omittedUsage)
        assertEquals(85, omittedUsage.percent)
        assertEquals("This chat is 85% full. Older messages may be left out", omittedUsage.label)
    }

    @Test
    fun searchHitInOldTurnIsReportedAsNoLongerSentAfterTrim() {
        val history = listOf(
            message("u1", MessageRole.USER, "Résumé notes " + "x".repeat(987)),
            message("a1", MessageRole.ASSISTANT, "y".repeat(500)),
            message("u2", MessageRole.USER, "Resume follow-up " + "z".repeat(283)),
            message("a2", MessageRole.ASSISTANT, "w".repeat(200))
        )
        assertEquals(listOf(1_000, 500, 300, 200), history.map { ContextWindowPolicy.estimatedChars(it.content) })

        val budget = 1_000
        val hits = history.filter { ChatSearch.hasMatch(ChatSearch.plain(it.content), "resume") }.map { it.id }
        assertEquals(listOf("u1", "u2"), hits)

        val sentIds = ContextWindowTrimmer.trim(history, "", emptySet(), budget).map { it.id }
        assertEquals(listOf("u2", "a2"), sentIds)
        assertEquals(listOf("u2"), hits.filter { it in sentIds })
        assertFalse("a1 fits the budget but is a leading assistant turn", "a1" in sentIds)

        val usage = ContextMeter.measure(history, "", ProviderRoute.LOCAL_OFFLINE, budgetChars = budget)
        assertEquals(ContextUsage(2_000L, budget, 2, overLimit = false), usage)
        assertEquals(ContextUsage.Level.TRIMMED, usage.level)
    }

    @Test
    fun systemMessageReservationMovesLargeCjkRequestThroughNearTrimmedAndOverLimit() {
        val route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
        val budget = ContextWindowTrimmer.budgetFor(route)
        assertEquals(ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS, budget)

        fun chat(cjkCount: Int) = listOf(
            message("s", MessageRole.SYSTEM, "Rules"),
            message("u1", MessageRole.USER, "x".repeat(10)),
            message("a1", MessageRole.ASSISTANT, "x".repeat(10)),
            message("u2", MessageRole.USER, "界".repeat(cjkCount))
        )

        val near = chat(99_993)
        assertSame(near, ContextWindowTrimmer.trim(near, "", emptySet(), budget))
        val nearUsage = ContextMeter.measure(near, "", route)
        assertEquals(ContextUsage(399_997L, budget, 0, overLimit = false), nearUsage)
        assertEquals(99, nearUsage.percent)
        assertEquals(ContextUsage.Level.NEAR, nearUsage.level)
        assertEquals(100_000L, nearUsage.approxTokens)
        assertEquals(100_000L, nearUsage.budgetTokens)
        assertEquals("100k", ContextMeter.compact(nearUsage.approxTokens))

        val trimmed = chat(99_998)
        assertEquals(listOf("s", "u2"), ContextWindowTrimmer.trim(trimmed, "", emptySet(), budget).map { it.id })
        val trimmedUsage = ContextMeter.measure(trimmed, "", route)
        assertEquals(ContextUsage(400_017L, budget, 2, overLimit = false), trimmedUsage)
        assertEquals(ContextUsage.Level.TRIMMED, trimmedUsage.level)

        val over = chat(100_001)
        assertEquals(listOf("s", "u2"), ContextWindowTrimmer.trim(over, "", emptySet(), budget).map { it.id })
        val overUsage = ContextMeter.measure(over, "", route)
        assertEquals(ContextUsage(400_029L, budget, 2, overLimit = true), overUsage)
        assertEquals(ContextUsage.Level.OVER_LIMIT, overUsage.level)
        assertTrue(overUsage.fraction > 1f)
    }
}
