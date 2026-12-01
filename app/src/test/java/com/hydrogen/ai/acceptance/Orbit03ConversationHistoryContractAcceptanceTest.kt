package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.ConversationTitler
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Orbit03ConversationHistoryContractAcceptanceTest {

    private fun msg(
        id: String,
        role: MessageRole = MessageRole.USER,
        content: String = id,
        status: MessageStatus = MessageStatus.COMPLETED,
        sideEffects: Boolean = false
    ) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = role,
        content = content,
        createdAtEpochMs = 1,
        status = status,
        hasSideEffectsInProgress = sideEffects
    )

    private val chat = listOf(
        msg("u1"),
        msg("a1", MessageRole.ASSISTANT),
        msg("u2"),
        msg("a2", MessageRole.ASSISTANT)
    )

    private fun conversation(messages: List<ChatMessage>, title: String = "Trip ideas") = Conversation(
        id = "src", title = title, createdAtEpochMs = 1, updatedAtEpochMs = 2, messages = messages
    )

    private fun ids(prefix: String): () -> String {
        var n = 0
        return { "$prefix${n++}" }
    }

    @Test
    fun branchCopiesTheVersionSwitchedBackToAndHiddenMessagesAreNotBranchTargets() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b")) + msg("a2b", MessageRole.ASSISTANT)
        val back = MessageVersions.switchTo(edited, 2, 0)
        assertEquals(listOf("u1", "a1", "u2", "a2"), back.map { it.id })

        val source = conversation(back)
        assertNull(ConversationBranch.branchAt(source, "a2b", "b", 10, ids("n")))
        assertNull(ConversationBranch.branchAt(source, "u2b", "b", 10, ids("n")))

        val branch = ConversationBranch.branchAt(source, "a2", "b", 10, ids("n"))
        assertNotNull(branch)
        assertEquals(listOf("u1", "a1", "u2", "a2"), branch!!.messages.map { it.content })
        assertEquals(4, MessageVersions.everyMessage(branch.messages).count())
        assertEquals(2, MessageVersions.count(source.messages[2]))
    }

    @Test
    fun branchingAtAnEditedQuestionDropsItsVersionsAndLeavesTheSourceNavigable() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b")) + msg("a2b", MessageRole.ASSISTANT)
        val source = conversation(edited)

        val branch = ConversationBranch.branchAt(source, "u2b", "b", 10, ids("n"))!!
        assertEquals(listOf("u1", "a1", "u2b"), branch.messages.map { it.content })
        val last = branch.messages.last()
        assertTrue(last.otherVersions.isEmpty())
        assertEquals(0, last.versionIndex)
        assertEquals(1, MessageVersions.count(last))

        assertEquals(2, MessageVersions.count(source.messages[2]))
        assertEquals(1, MessageVersions.position(source.messages[2]))
        assertEquals(listOf("u1", "a1", "u2", "a2"), MessageVersions.switchTo(source.messages, 2, 0).map { it.id })
    }

    @Test
    fun branchOfABranchCountsUpTitlesAndUsesOnlyFreshIds() {
        val source = conversation(chat)
        val first = ConversationBranch.branchAt(source, "a2", "b1", 10, ids("x"))!!
        assertEquals("Trip ideas (branch)", first.title)

        val second = ConversationBranch.branchAt(first, first.messages[1].id, "b2", 20, ids("y"))!!
        assertEquals("Trip ideas (branch 2)", second.title)
        assertEquals("b2", second.id)
        assertEquals(20L, second.createdAtEpochMs)
        assertEquals(listOf("u1", "a1"), second.messages.map { it.content })
        val firstIds = first.messages.flatMap { listOf(it.id, it.correlationId) }.toSet()
        assertTrue(second.messages.none { it.id in firstIds || it.correlationId in firstIds })
        assertEquals(4, first.messages.size)

        val third = ConversationBranch.branchAt(second, second.messages[0].id, "b3", 30, ids("z"))!!
        assertEquals("Trip ideas (branch 3)", third.title)
        assertEquals(listOf("u1"), third.messages.map { it.content })
    }

    @Test
    fun inFlightMessagesInsideThePrefixAreSkippedAndStaleSideEffectFlagsCleared() {
        val messages = listOf(
            msg("q1", sideEffects = true),
            msg("a1", MessageRole.ASSISTANT, status = MessageStatus.STAGED, sideEffects = true),
            msg("q2"),
            msg("a2", MessageRole.ASSISTANT)
        )
        val source = conversation(messages)

        val branch = ConversationBranch.branchAt(source, "a2", "b", 10, ids("n"))!!
        assertEquals(listOf("q1", "q2", "a2"), branch.messages.map { it.content })
        assertTrue(branch.messages.none { it.hasSideEffectsInProgress })
        assertTrue(branch.messages.all { it.status == MessageStatus.COMPLETED })
        assertTrue(source.messages[0].hasSideEffectsInProgress)
        assertEquals(4, source.messages.size)
    }

    @Test
    fun newIdIsCalledOnlyForKeptMessagesInIdThenCorrelationOrder() {
        val messages = chat.dropLast(1) + msg("a2", MessageRole.ASSISTANT, status = MessageStatus.STREAMING)
        var calls = 0
        val branch = ConversationBranch.branchAt(conversation(messages), "a2", "b", 10) { "n${calls++}" }!!

        assertEquals(6, calls)
        assertEquals(listOf("n0", "n2", "n4"), branch.messages.map { it.id })
        assertEquals(listOf("n1", "n3", "n5"), branch.messages.map { it.correlationId })
    }

    @Test
    fun regeneratedReplyOnAnEditedPathSurvivesSwitchingAwayAndBack() {
        val editedPath = MessageVersions.addVersion(chat, 2, msg("u2b")) + msg("a2x", MessageRole.ASSISTANT)
        val regenerated = MessageVersions.addVersion(editedPath, 3, msg("a2y", MessageRole.ASSISTANT))
        assertEquals(2, MessageVersions.count(regenerated[3]))

        val original = MessageVersions.switchTo(regenerated, 2, 0)
        assertEquals(listOf("u1", "a1", "u2", "a2"), original.map { it.id })
        assertEquals(1, MessageVersions.count(original[3]))

        val forward = MessageVersions.switchTo(original, 2, 1)
        assertEquals(regenerated, forward)
        assertEquals(2, MessageVersions.count(forward[3]))
        assertEquals(1, MessageVersions.position(forward[3]))
        assertEquals("a2x", MessageVersions.switchTo(forward, 3, 0)[3].id)
    }

    @Test
    fun mapEveryWhileViewingTheMiddleVersionKeepsNumberingAndContent() {
        var list = MessageVersions.addVersion(chat, 3, msg("a2b", MessageRole.ASSISTANT))
        list = MessageVersions.addVersion(list, 3, msg("a2c", MessageRole.ASSISTANT))
        val middle = MessageVersions.switchTo(list, 3, 1)
        assertEquals("a2b", middle[3].id)

        val mapped = MessageVersions.mapEvery(middle) { it.copy(content = it.content.uppercase()) }
        assertEquals(3, MessageVersions.count(mapped[3]))
        assertEquals(1, MessageVersions.position(mapped[3]))
        assertEquals("A2B", mapped[3].content)

        val oldest = MessageVersions.switchTo(mapped, 3, 0)
        assertEquals("a2", oldest[3].id)
        assertEquals("A2", oldest[3].content)
        val newest = MessageVersions.switchTo(oldest, 3, 2)
        assertEquals("A2C", newest[3].content)
        assertEquals(2, MessageVersions.position(newest[3]))
    }

    @Test
    fun titleFromTheFirstMessageFlowsIntoBranchTitles() {
        val title = ConversationTitler.titleFor("plan a weekend trip to the coast. Budget is tight")
        assertEquals("Plan a weekend trip to the coast.", title)

        val branch = ConversationBranch.branchAt(conversation(chat, title), "a1", "b", 10, ids("n"))!!
        assertEquals("Plan a weekend trip to the coast. (branch)", branch.title)
        assertEquals("Plan a weekend trip to the coast. (branch 2)", ConversationBranch.branchTitle(branch.title))

        val longTitle = ConversationTitler.titleFor(
            "explain how Kotlin structured concurrency works across viewModelScope and coroutines"
        )
        assertEquals("Explain how Kotlin structured\u2026", longTitle)
        val longBranch = ConversationBranch.branchTitle(longTitle)
        assertEquals("Explain how Kotlin structured\u2026 (branch)", longBranch)
        assertTrue(longBranch.length <= ConversationBranch.MAX_TITLE)

        assertEquals("New chat (branch)", ConversationBranch.branchTitle(ConversationTitler.titleFor("")))
    }

    @Test
    fun branchSuffixIsOnlyRecognisedAtTheEndWithASpaceAndDigits() {
        assertEquals("Notes (branch) review (branch)", ConversationBranch.branchTitle("Notes (branch) review"))
        assertEquals("Trip (branch abc) (branch)", ConversationBranch.branchTitle("Trip (branch abc)"))
        assertEquals("Trip ideas(branch) (branch)", ConversationBranch.branchTitle("Trip ideas(branch)"))
        assertEquals("Trip (branch 1)", ConversationBranch.branchTitle("Trip (branch 0)"))
        assertEquals("Trip ideas (branch 3)", ConversationBranch.branchTitle("  Trip ideas (branch 2)  "))
    }

    @Test
    fun addVersionRejectsAMissingIndexAndLeavesTheChatAlone() {
        for (bad in listOf(-1, chat.size)) {
            try {
                MessageVersions.addVersion(chat, bad, msg("new"))
                fail("expected IllegalArgumentException for index $bad")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        assertEquals(listOf("u1", "a1", "u2", "a2"), chat.map { it.id })
        assertSame(chat, MessageVersions.switchTo(chat, chat.size, 0))
        assertFalse(chat.any { it.otherVersions.isNotEmpty() })
    }
}
