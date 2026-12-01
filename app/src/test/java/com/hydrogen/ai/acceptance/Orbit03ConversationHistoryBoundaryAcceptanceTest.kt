package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.ConversationTitler
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit03ConversationHistoryBoundaryAcceptanceTest {

    private fun msg(
        id: String,
        role: MessageRole = MessageRole.USER,
        content: String = id,
        createdAt: Long = 1
    ) = ChatMessage(id = id, correlationId = "c-$id", role = role, content = content, createdAtEpochMs = createdAt)

    private fun conversation(title: String, messages: List<ChatMessage>) =
        Conversation(id = "src", title = title, createdAtEpochMs = 1, updatedAtEpochMs = 2, messages = messages)

    private fun ids(): () -> String {
        var n = 0
        return { "n${n++}" }
    }

    /** u2 edited twice, each edit with its own reply: shown path is u1, a1, u2c, a2c (version 3 of 3). */
    private fun threeWayEdit(): List<ChatMessage> {
        val base = listOf(msg("u1"), msg("a1", MessageRole.ASSISTANT), msg("u2"), msg("a2", MessageRole.ASSISTANT))
        val second = MessageVersions.addVersion(base, 2, msg("u2b")) + msg("a2b", MessageRole.ASSISTANT)
        return MessageVersions.addVersion(second, 2, msg("u2c")) + msg("a2c", MessageRole.ASSISTANT)
    }

    @Test
    fun cjkBranchTitleExactlyAtTheCapIsKeptWholeAndOneMoreCharacterIsCut() {
        val fits = "界".repeat(51)
        val fitsTitle = ConversationBranch.branchTitle(fits)
        assertEquals("$fits (branch)", fitsTitle)
        assertEquals(ConversationBranch.MAX_TITLE, fitsTitle.length)
        assertFalse(fitsTitle.contains("\u2026"))

        val over = ConversationBranch.branchTitle("界".repeat(52))
        assertEquals("界".repeat(50) + "\u2026 (branch)", over)
        assertEquals(ConversationBranch.MAX_TITLE, over.length)
    }

    @Test
    fun branchCounterLongerThanThirtyDigitsFallsBackToTwo() {
        val thirtyDigitResult = ConversationBranch.branchTitle("Plan (branch " + "9".repeat(29) + ")")
        assertEquals("Plan (branch 1" + "0".repeat(29) + ")", thirtyDigitResult)

        val overflow = ConversationBranch.branchTitle("Plan (branch " + "9".repeat(30) + ")")
        assertEquals("Plan (branch 2)", overflow)
    }

    @Test
    fun emptyHistoryCannotBeBranchedAndVersionHelpersAreNoOps() {
        val empty = emptyList<ChatMessage>()
        var calls = 0
        val branch = ConversationBranch.branchAt(conversation("", empty), "anything", "b", 5) { "x${calls++}" }
        assertNull(branch)
        assertEquals(0, calls)

        assertSame(empty, MessageVersions.switchTo(empty, 0, 0))
        assertEquals(0, MessageVersions.everyMessage(empty).count())
        assertTrue(MessageVersions.mapEvery(empty) { it.copy(content = "changed") }.isEmpty())
        assertTrue(MessageVersions.shownOnly(empty).isEmpty())
    }

    @Test
    fun branchKeepsUnicodeContentRolesAndMessageTimestampsVerbatim() {
        val question = "東京で🍣はどこ？ café"
        val answer = "e\u0301 👩\u200D💻 ok"
        val source = conversation(
            "旅行",
            listOf(
                msg("q", MessageRole.USER, question, createdAt = 11),
                msg("a", MessageRole.ASSISTANT, answer, createdAt = 12),
                msg("q2", MessageRole.USER, "later", createdAt = 13)
            )
        )
        val branch = ConversationBranch.branchAt(source, "a", "b", Long.MAX_VALUE, ids())!!

        assertEquals(listOf(question, answer), branch.messages.map { it.content })
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), branch.messages.map { it.role })
        assertEquals(listOf(11L, 12L), branch.messages.map { it.createdAtEpochMs })
        assertEquals(Long.MAX_VALUE, branch.createdAtEpochMs)
        assertEquals(Long.MAX_VALUE, branch.updatedAtEpochMs)
        assertEquals("旅行 (branch)", branch.title)
    }

    @Test
    fun branchingAtTheFirstMessageYieldsASingleMessageChatAndLeavesTheSourceWhole() {
        val source = conversation(
            "",
            listOf(msg("q1"), msg("a1", MessageRole.ASSISTANT), msg("q2"))
        )
        val branch = ConversationBranch.branchAt(source, "q1", "b", 7, ids())!!

        assertEquals(listOf("q1"), branch.messages.map { it.content })
        assertEquals("New chat (branch)", branch.title)
        assertEquals(3, source.messages.size)
    }

    @Test
    fun fiftyOneVersionsOfAReplyKeepStableNumberingWhenVisitingEach() {
        var list = listOf(msg("u1"), msg("a0", MessageRole.ASSISTANT))
        for (k in 1..50) list = MessageVersions.addVersion(list, 1, msg("a$k", MessageRole.ASSISTANT))
        assertEquals(51, MessageVersions.count(list[1]))
        assertEquals(50, MessageVersions.position(list[1]))

        val everyId = (0..50).map { "a$it" }
        for (k in 0..49) {
            val view = MessageVersions.switchTo(list, 1, k)
            assertEquals("a$k", view[1].id)
            assertEquals(k, MessageVersions.position(view[1]))
            assertEquals(51, MessageVersions.count(view[1]))
            assertEquals(everyId - "a$k", view[1].otherVersions.map { it.messages.single().id })
            assertEquals(list, MessageVersions.switchTo(view, 1, 50))
        }
    }

    @Test
    fun everyViewOfAThreeWayEditHoldsTheSameMessagesExactlyOnce() {
        val latest = threeWayEdit()
        val views = listOf(MessageVersions.switchTo(latest, 2, 0), MessageVersions.switchTo(latest, 2, 1), latest)
        val expectedShown = listOf(
            listOf("u1", "a1", "u2", "a2"),
            listOf("u1", "a1", "u2b", "a2b"),
            listOf("u1", "a1", "u2c", "a2c")
        )
        val expectedAll = setOf("u1", "a1", "u2", "a2", "u2b", "a2b", "u2c", "a2c")

        views.forEachIndexed { k, view ->
            assertEquals(expectedShown[k], view.map { it.id })
            assertEquals(k, MessageVersions.position(view[2]))
            assertEquals(3, MessageVersions.count(view[2]))
            val all = MessageVersions.everyMessage(view).map { it.id }.toList()
            assertEquals(8, all.size)
            assertEquals(expectedAll, all.toSet())
        }
    }

    @Test
    fun mapEveryIdentityIsLosslessAndAUnicodeTransformSurvivesNavigation() {
        val latest = threeWayEdit()
        val oldest = MessageVersions.switchTo(latest, 2, 0)
        assertEquals(latest, MessageVersions.mapEvery(latest) { it })
        assertEquals(oldest, MessageVersions.mapEvery(oldest) { it })

        val globe = MessageVersions.mapEvery(latest) { it.copy(content = "🌐" + it.content) }
        assertEquals(2, MessageVersions.position(globe[2]))
        assertEquals(3, MessageVersions.count(globe[2]))
        val back = MessageVersions.switchTo(globe, 2, 0)
        assertEquals(listOf("🌐u1", "🌐a1", "🌐u2", "🌐a2"), back.map { it.content })
        assertTrue(MessageVersions.everyMessage(back).all { it.content.startsWith("🌐") })
    }

    @Test
    fun cjkFullStopEndsTheTitleSentenceIncludingClosingCornerBracket() {
        assertEquals("今天天气怎么样。", ConversationTitler.titleFor("今天天气怎么样。明天呢？"))
        assertEquals("他说「你好。」", ConversationTitler.titleFor("他说「你好。」然后呢"))
    }

    @Test
    fun titleInputCapIncludesTheTenThousandthCharacterAndIgnoresEverythingAfter() {
        assertEquals("H", ConversationTitler.titleFor("\n".repeat(9_999) + "h"))
        assertEquals("H", ConversationTitler.titleFor("\n".repeat(9_999) + "hello"))
        assertEquals(ConversationTitler.DEFAULT_TITLE, ConversationTitler.titleFor("\n".repeat(10_000) + "hello"))
    }
}
