package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationBranchTest {
    private fun msg(id: String, role: MessageRole, status: MessageStatus = MessageStatus.COMPLETED) = ChatMessage(
        id = id, correlationId = "c-$id", role = role, content = "text $id", createdAtEpochMs = 5,
        modelId = "gemma", status = status, hasSideEffectsInProgress = status != MessageStatus.COMPLETED
    )

    private val source = Conversation(
        id = "src", title = "Trip ideas", createdAtEpochMs = 1, updatedAtEpochMs = 2, modelId = "gemma",
        route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, systemPrompt = "Be brief", pinned = true,
        messages = listOf(
            msg("q1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT),
            msg("q2", MessageRole.USER), msg("a2", MessageRole.ASSISTANT)
        )
    )

    private fun ids(): () -> String { var n = 0; return { "n${n++}" } }

    @Test
    fun branchAtMiddleKeepsOnlyThePrefix() {
        val branch = ConversationBranch.branchAt(source, "a1", "b1", 99, ids())!!
        assertEquals(listOf("text q1", "text a1"), branch.messages.map { it.content })
        assertEquals("b1", branch.id)
        assertEquals(99L, branch.createdAtEpochMs)
        assertEquals(99L, branch.updatedAtEpochMs)
    }

    @Test
    fun branchAtLastKeepsEverythingAndUnknownIsNull() {
        assertEquals(4, ConversationBranch.branchAt(source, "a2", "b1", 99, ids())!!.messages.size)
        assertNull(ConversationBranch.branchAt(source, "missing", "b1", 99, ids()))
    }

    @Test
    fun inFlightMessagesAreDropped() {
        val busy = source.copy(messages = source.messages + msg("a3", MessageRole.ASSISTANT, MessageStatus.STREAMING))
        val branch = ConversationBranch.branchAt(busy, "a3", "b1", 99, ids())!!
        assertEquals(4, branch.messages.size)
        assertTrue(branch.messages.none { it.hasSideEffectsInProgress })
    }

    @Test
    fun branchAtReturnsNullWhenOnlyInFlightMessagesExist() {
        val onlyBusy = source.copy(messages = listOf(msg("q1", MessageRole.USER, MessageStatus.STAGED)))
        assertNull(ConversationBranch.branchAt(onlyBusy, "q1", "b1", 99, ids()))
    }

    @Test
    fun idsAreAllNewAndTheSourceIsUnchanged() {
        val before = source.copy()
        val branch = ConversationBranch.branchAt(source, "a2", "b1", 99, ids())!!
        val all = branch.messages.flatMap { listOf(it.id, it.correlationId) }
        assertEquals(all.size, all.toSet().size)
        assertTrue(all.none { id -> source.messages.any { it.id == id || it.correlationId == id } })
        assertEquals(before, source)
    }

    @Test
    fun settingsAreKeptAndTheBranchIsNotPinned() {
        val branch = ConversationBranch.branchAt(source, "a1", "b1", 99, ids())!!
        assertEquals("Be brief", branch.systemPrompt)
        assertEquals("gemma", branch.modelId)
        assertEquals(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, branch.route)
        assertFalse(branch.pinned)
        assertEquals("Trip ideas (branch)", branch.title)
    }

    @Test
    fun titlesCountUp() {
        assertEquals("Trip ideas (branch)", ConversationBranch.branchTitle("Trip ideas"))
        assertEquals("Trip ideas (branch 2)", ConversationBranch.branchTitle("Trip ideas (branch)"))
        assertEquals("Trip ideas (branch 3)", ConversationBranch.branchTitle("Trip ideas (branch 2)"))
        assertEquals("New chat (branch)", ConversationBranch.branchTitle("  "))
    }

    @Test
    fun longTitlesAreCappedButKeepTheSuffix() {
        val title = ConversationBranch.branchTitle("x".repeat(80))
        assertTrue(title.length <= ConversationBranch.MAX_TITLE)
        assertTrue(title.endsWith("… (branch)"))
    }
    @Test
    fun temporaryChatCannotBecomeSavedBranchEvenOutsideUi() {
        assertNull(ConversationBranch.branchAt(source.copy(temporary = true), "a1", "b", 99, ids()))
    }

    @Test
    fun comparedAnswerCannotBecomeBranchTarget() {
        val compared = source.copy(messages = source.messages + msg("comparison", MessageRole.ASSISTANT).copy(comparison = true))
        assertNull(ConversationBranch.branchAt(compared, "comparison", "b", 99, ids()))
    }

    @Test
    fun branchTitleDoesNotOverflowNumberOrSplitEmoji() {
        assertEquals("Trip ideas (branch 2147483648)", ConversationBranch.branchTitle("Trip ideas (branch 2147483647)"))
        val emoji = "\uD83D\uDE80"
        val title = ConversationBranch.branchTitle("x".repeat(49) + emoji + " suffix")
        assertTrue(title.length <= ConversationBranch.MAX_TITLE)
        for (index in title.indices) {
            if (Character.isHighSurrogate(title[index])) {
                assertTrue(index + 1 < title.length && Character.isLowSurrogate(title[index + 1]))
            }
            if (Character.isLowSurrogate(title[index])) {
                assertTrue(index > 0 && Character.isHighSurrogate(title[index - 1]))
            }
        }
    }

    @Test
    fun repeatedBranchingOfLongTitleKeepsCountingWithOneEllipsis() {
        val titles = generateSequence(ConversationBranch.branchTitle("x".repeat(80))) { ConversationBranch.branchTitle(it) }
            .take(10).toList()
        assertEquals("x".repeat(50) + "… (branch)", titles[0])
        assertEquals("x".repeat(48) + "… (branch 2)", titles[1])
        assertEquals("x".repeat(48) + "… (branch 9)", titles[8])
        assertEquals("x".repeat(47) + "… (branch 10)", titles[9])
        for (title in titles) {
            assertTrue(title.length <= ConversationBranch.MAX_TITLE)
            assertEquals(1, title.count { it == '…' })
        }
    }
}
