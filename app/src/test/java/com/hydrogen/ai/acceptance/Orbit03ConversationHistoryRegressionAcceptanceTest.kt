package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.ConversationTitler
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.ProviderRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit03ConversationHistoryRegressionAcceptanceTest {

    private fun msg(id: String, role: MessageRole, content: String = "text $id") = ChatMessage(
        id = id, correlationId = "c-$id", role = role, content = content, createdAtEpochMs = 10,
        modelId = "gemma", status = MessageStatus.COMPLETED, hasSideEffectsInProgress = false
    )

    private fun chat(title: String, messages: List<ChatMessage>) = Conversation(
        id = "src", title = title, createdAtEpochMs = 1, updatedAtEpochMs = 2, modelId = "gemma",
        route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, messages = messages, systemPrompt = "Be brief", pinned = true
    )

    private fun ids(prefix: String): () -> String {
        var n = 0
        return { "$prefix${n++}" }
    }

    private val base = listOf(
        msg("u1", MessageRole.USER),
        msg("a1", MessageRole.ASSISTANT),
        msg("u2", MessageRole.USER),
        msg("a2", MessageRole.ASSISTANT)
    )

    @Test
    fun reEditingByCopyingTheShownQuestionKeepsEachEarlierVersionExactlyOnce() {
        val edited = MessageVersions.addVersion(base, 2, msg("u2b", MessageRole.USER, "second question")) +
            msg("a2b", MessageRole.ASSISTANT, "second answer")
        // The shown question already carries the turn's versions; copying it must not nest or duplicate them.
        val again = MessageVersions.addVersion(
            edited, 2, edited[2].copy(id = "u2c", correlationId = "c-u2c", content = "third question")
        )

        assertEquals(listOf("u1", "a1", "u2c"), again.map { it.id })
        assertEquals(3, MessageVersions.count(again[2]))
        assertEquals(2, MessageVersions.position(again[2]))
        assertEquals(
            listOf(listOf("u2", "a2"), listOf("u2b", "a2b")),
            again[2].otherVersions.map { branch -> branch.messages.map { it.id } }
        )
        assertTrue(again[2].otherVersions.all { branch ->
            branch.messages.all { it.otherVersions.isEmpty() && it.versionIndex == 0 }
        })
        assertEquals(
            listOf("u1", "a1", "u2c", "u2", "a2", "u2b", "a2b"),
            MessageVersions.everyMessage(again).map { it.id }.toList()
        )

        val middle = MessageVersions.switchTo(again, 2, 1)
        assertEquals(listOf("u1", "a1", "u2b", "a2b"), middle.map { it.id })
        assertEquals("second question", middle[2].content)
        assertEquals(1, MessageVersions.position(middle[2]))
        assertEquals(3, MessageVersions.count(middle[2]))
    }

    @Test
    fun damagedStoredOrderSurvivesAFullTourAndEachViewBranchesCleanly() {
        val damagedReply = msg("a2c", MessageRole.ASSISTANT, "answer three").copy(
            otherVersions = listOf(
                MessageBranch(listOf(msg("a2", MessageRole.ASSISTANT, "answer one"))),
                MessageBranch(emptyList()),
                MessageBranch(listOf(msg("a2b", MessageRole.ASSISTANT, "answer two")))
            ),
            versionIndex = 3
        )
        val stored = base.take(3) + damagedReply
        assertEquals(3, MessageVersions.count(stored[3]))
        assertEquals(2, MessageVersions.position(stored[3]))

        val replyIds = listOf("a2", "a2b", "a2c")
        val replyTexts = listOf("answer one", "answer two", "answer three")
        for (target in 0..2) {
            val view = MessageVersions.switchTo(stored, 3, target)
            assertEquals(replyIds[target], view[3].id)
            assertEquals(target, MessageVersions.position(view[3]))
            assertEquals(3, MessageVersions.count(view[3]))

            val branch = ConversationBranch.branchAt(chat("Answers", view), replyIds[target], "b$target", 50, ids("t$target-"))
            assertNotNull(branch)
            assertEquals(listOf("text u1", "text a1", "text u2", replyTexts[target]), branch!!.messages.map { it.content })
            assertTrue(branch.messages.all { MessageVersions.count(it) == 1 && it.otherVersions.isEmpty() })
        }

        val back = MessageVersions.switchTo(MessageVersions.switchTo(stored, 3, 0), 3, 2)
        assertEquals("a2c", back[3].id)
        assertEquals(2, MessageVersions.position(back[3]))
        assertEquals(listOf("a2", "a2b"), back[3].otherVersions.map { it.messages.single().id })
    }

    @Test
    fun strayVersionStateFromStorageIsResetInTheBranchAndItsTurnsCannotBeSwitched() {
        val allEmptyReply = msg("a1", MessageRole.ASSISTANT).copy(
            otherVersions = listOf(MessageBranch(emptyList())), versionIndex = 1
        )
        val strayQuestion = msg("u2", MessageRole.USER).copy(versionIndex = 4)
        val stored = listOf(base[0], allEmptyReply, strayQuestion, base[3])
        val source = chat("Stray", stored)
        val before = source.copy()

        assertEquals(1, MessageVersions.count(stored[1]))
        assertEquals(0, MessageVersions.position(stored[1]))
        assertEquals(1, MessageVersions.count(stored[2]))
        assertEquals(0, MessageVersions.position(stored[2]))

        val branch = ConversationBranch.branchAt(source, "a2", "b1", 50, ids("n"))!!
        assertEquals(listOf("text u1", "text a1", "text u2", "text a2"), branch.messages.map { it.content })
        assertTrue(branch.messages.all { it.otherVersions.isEmpty() && it.versionIndex == 0 })
        for (index in branch.messages.indices) {
            for (target in -1..2) {
                assertSame(branch.messages, MessageVersions.switchTo(branch.messages, index, target))
            }
        }
        assertEquals(before, source)
    }

    @Test
    fun paddedSourceTitleIsTrimmedBeforeTheBranchCounterIsRaised() {
        val branch = ConversationBranch.branchAt(chat("  Trip ideas  (branch 4)  ", base), "a1", "b1", 50, ids("n"))!!
        assertEquals("Trip ideas (branch 5)", branch.title)
        assertEquals("Trip ideas (branch 6)", ConversationBranch.branchTitle(branch.title))
        assertEquals("Trip ideas (branch 2)", ConversationBranch.branchTitle("Trip ideas (branch)   "))
    }

    @Test
    fun codeOnlyFirstQuestionGivesTheDefaultTitleAndBranchesNumberFromIt() {
        val firstQuestion = "```kotlin\nfun main() {}\n```"
        val title = ConversationTitler.titleFor(firstQuestion)
        assertEquals(ConversationTitler.DEFAULT_TITLE, title)

        val source = chat(title, listOf(msg("u1", MessageRole.USER, firstQuestion), msg("a1", MessageRole.ASSISTANT, "Looks fine.")))
        val first = ConversationBranch.branchAt(source, "a1", "b1", 50, ids("x"))!!
        assertEquals("New chat (branch)", first.title)
        assertEquals(ConversationBranch.branchTitle(""), first.title)

        val second = ConversationBranch.branchAt(first, first.messages.last().id, "b2", 60, ids("y"))!!
        assertEquals("New chat (branch 2)", second.title)
        assertEquals(firstQuestion, second.messages.first().content)
        assertEquals("Looks fine.", second.messages.last().content)
    }

    @Test
    fun searchAndRewriteVisitShownMessagesBeforeTheirHiddenVersionsInTheSameOrder() {
        var list = MessageVersions.addVersion(base, 3, msg("a2b", MessageRole.ASSISTANT))
        list = MessageVersions.addVersion(list, 2, msg("u2b", MessageRole.USER)) + msg("a2c", MessageRole.ASSISTANT)

        val expected = listOf("u1", "a1", "u2b", "u2", "a2b", "a2", "a2c")
        assertEquals(expected, MessageVersions.everyMessage(list).map { it.id }.toList())

        val visited = mutableListOf<String>()
        MessageVersions.mapEvery(list) { visited += it.id; it }
        assertEquals(expected, visited)
    }
}
