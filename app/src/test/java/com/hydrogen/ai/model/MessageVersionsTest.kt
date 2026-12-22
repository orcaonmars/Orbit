package com.hydrogen.ai.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageVersionsTest {

    private fun msg(id: String, role: MessageRole = MessageRole.USER, content: String = id) =
        ChatMessage(id = id, correlationId = "c-$id", role = role, content = content, createdAtEpochMs = 1)

    private val chat = listOf(
        msg("u1"),
        msg("a1", MessageRole.ASSISTANT),
        msg("u2"),
        msg("a2", MessageRole.ASSISTANT)
    )

    @Test
    fun rebuildingMessageFieldsPreservesVersionOrderThroughReloadAndFurtherEdits() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b"))
        val mapped = MessageVersions.mapEvery(edited) {
            msg(it.id, it.role, it.content.uppercase())
        }

        assertEquals(2, MessageVersions.count(mapped[2]))
        assertEquals(1, MessageVersions.position(mapped[2]))
        val reloaded = Json.decodeFromString<List<ChatMessage>>(Json.encodeToString(mapped))
        assertEquals(mapped, reloaded)

        val original = MessageVersions.switchTo(reloaded, 2, 0)
        assertEquals(listOf("u1", "a1", "u2", "a2"), original.map { it.id })
        assertEquals(0, MessageVersions.position(original[2]))
        assertEquals("U2", original[2].content)
        val restored = MessageVersions.switchTo(original, 2, 1)
        assertEquals(mapped, restored)

        val next = MessageVersions.addVersion(original, 2, msg("u2c"))
        assertEquals(2, MessageVersions.position(next[2]))
        assertEquals(listOf("u2", "u2b"), next[2].otherVersions.map { it.messages.first().id })
    }

    @Test
    fun aPlainMessageHasOneVersion() {
        assertEquals(1, MessageVersions.count(chat[0]))
        assertEquals(0, MessageVersions.position(chat[0]))
    }

    @Test
    fun addingAVersionKeepsTheOldTurnAndEverythingAfterIt() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b", content = "edited"))

        assertEquals(listOf("u1", "a1", "u2b"), edited.map { it.id })
        val first = edited[2]
        assertEquals(2, MessageVersions.count(first))
        assertEquals(1, MessageVersions.position(first))
        assertEquals(listOf("u2", "a2"), first.otherVersions.single().messages.map { it.id })
    }

    @Test
    fun switchingBackAndForthRestoresEachVersionWithStableNumbers() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b")) + msg("a2b", MessageRole.ASSISTANT)

        val back = MessageVersions.switchTo(edited, 2, 0)
        assertEquals(listOf("u1", "a1", "u2", "a2"), back.map { it.id })
        assertEquals(0, MessageVersions.position(back[2]))
        assertEquals(2, MessageVersions.count(back[2]))
        assertEquals(listOf("u2b", "a2b"), back[2].otherVersions.single().messages.map { it.id })

        val forward = MessageVersions.switchTo(back, 2, 1)
        assertEquals(listOf("u1", "a1", "u2b", "a2b"), forward.map { it.id })
        assertEquals(1, MessageVersions.position(forward[2]))
    }

    @Test
    fun aThirdVersionGoesLastAndTheMiddleOneStaysInTheMiddle() {
        var list = MessageVersions.addVersion(chat, 3, msg("a2b", MessageRole.ASSISTANT))
        list = MessageVersions.addVersion(list, 3, msg("a2c", MessageRole.ASSISTANT))
        assertEquals(3, MessageVersions.count(list[3]))
        assertEquals(2, MessageVersions.position(list[3]))

        val middle = MessageVersions.switchTo(list, 3, 1)
        assertEquals("a2b", middle[3].id)
        assertEquals(1, MessageVersions.position(middle[3]))
        assertEquals(listOf("a2", "a2c"), middle[3].otherVersions.map { it.messages.single().id })

        // A new version made while looking at the middle one still goes at the end.
        val fourth = MessageVersions.addVersion(middle, 3, msg("a2d", MessageRole.ASSISTANT))
        assertEquals(3, MessageVersions.position(fourth[3]))
        assertEquals(listOf("a2", "a2b", "a2c"), fourth[3].otherVersions.map { it.messages.single().id })
    }

    @Test
    fun switchingToTheShownOrAMissingVersionChangesNothing() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b"))
        assertSame(edited, MessageVersions.switchTo(edited, 2, 1))
        assertSame(edited, MessageVersions.switchTo(edited, 2, 5))
        assertSame(edited, MessageVersions.switchTo(edited, 2, -1))
        assertSame(edited, MessageVersions.switchTo(edited, 9, 0))
        assertSame(chat, MessageVersions.switchTo(chat, 0, 0))
    }

    @Test
    fun aBadSavedPositionIsClamped() {
        val odd = msg("x").copy(otherVersions = listOf(MessageBranch(listOf(msg("y")))), versionIndex = 7)
        assertEquals(1, MessageVersions.position(odd))
        assertEquals(0, MessageVersions.position(odd.copy(versionIndex = -3)))
    }

    @Test
    fun nestedVersionsAreReachedByEveryMessageAndMapEvery() {
        // An edit inside an older version: u2 had its reply regenerated, then u2 itself was edited.
        var list = MessageVersions.addVersion(chat, 3, msg("a2b", MessageRole.ASSISTANT))
        list = MessageVersions.addVersion(list, 2, msg("u2b"))

        val ids = MessageVersions.everyMessage(list).map { it.id }.toSet()
        assertEquals(setOf("u1", "a1", "u2", "a2", "a2b", "u2b"), ids)

        val upper = MessageVersions.mapEvery(list) { it.copy(content = it.content.uppercase()) }
        assertTrue(MessageVersions.everyMessage(upper).all { it.content == it.content.uppercase() })
        assertEquals(6, MessageVersions.everyMessage(upper).count())
    }

    @Test
    fun shownOnlyDropsHiddenVersions() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b"))
        val shown = MessageVersions.shownOnly(edited)
        assertEquals(listOf("u1", "a1", "u2b"), shown.map { it.id })
        assertTrue(shown.all { it.otherVersions.isEmpty() && it.versionIndex == 0 })
    }

    @Test
    fun branchingFromAChatCopiesOnlyTheShownVersions() {
        val edited = MessageVersions.addVersion(chat, 2, msg("u2b", content = "new question")) +
            msg("a2b", MessageRole.ASSISTANT, content = "new answer")
        val conversation = Conversation(id = "c", title = "t", createdAtEpochMs = 1, updatedAtEpochMs = 1, messages = edited)
        var n = 0
        val branched = ConversationBranch.branchAt(conversation, "a2b", "c2", 5) { "id${n++}" }
            ?: error("expected a branch")
        assertEquals(listOf("u1", "a1", "new question", "new answer"), branched.messages.map { it.content })
        assertTrue(branched.messages.all { it.otherVersions.isEmpty() && it.versionIndex == 0 })
    }

    @Test
    fun emptyStoredBranchesAreIgnoredInCountPositionSwitchAndRegeneration() {
        val malformedReply = msg("a2b", MessageRole.ASSISTANT, content = "second answer").copy(
            otherVersions = listOf(MessageBranch(emptyList()), MessageBranch(listOf(msg("a2", MessageRole.ASSISTANT, content = "first answer")))),
            versionIndex = 2
        )
        val stored = listOf(msg("u1"), msg("a1", MessageRole.ASSISTANT), msg("u2"), malformedReply)

        assertEquals(2, MessageVersions.count(stored[3]))
        assertEquals(1, MessageVersions.position(stored[3]))

        val switched = MessageVersions.switchTo(stored, 3, 0)
        assertEquals("a2", switched[3].id)
        assertEquals(0, MessageVersions.position(switched[3]))
        assertEquals(2, MessageVersions.count(switched[3]))
        assertEquals(listOf("a2b"), switched[3].otherVersions.map { it.messages.single().id })

        val regenerated = MessageVersions.addVersion(stored, 3, msg("a2c", MessageRole.ASSISTANT, content = "third answer"))
        assertEquals("a2c", regenerated[3].id)
        assertEquals(3, MessageVersions.count(regenerated[3]))
        assertEquals(2, MessageVersions.position(regenerated[3]))
        assertEquals(listOf("a2", "a2b"), regenerated[3].otherVersions.map { it.messages.single().id })
        assertEquals("third answer", MessageVersions.shownOnly(regenerated).last().content)
    }

    @Test
    fun emptyBranchBeforeTheShownVersionKeepsTheRemainingOrder() {
        // Stored order is: empty, shown (a2b), a2. Skipping the empty one must leave a2b first and a2 second.
        val malformedReply = msg("a2b", MessageRole.ASSISTANT).copy(
            otherVersions = listOf(MessageBranch(emptyList()), MessageBranch(listOf(msg("a2", MessageRole.ASSISTANT)))),
            versionIndex = 1
        )
        val stored = listOf(msg("u1"), malformedReply)

        assertEquals(2, MessageVersions.count(stored[1]))
        assertEquals(0, MessageVersions.position(stored[1]))
        assertSame(stored, MessageVersions.switchTo(stored, 1, 0))

        val switched = MessageVersions.switchTo(stored, 1, 1)
        assertEquals("a2", switched[1].id)
        assertEquals(1, MessageVersions.position(switched[1]))
        assertEquals(listOf("a2b"), switched[1].otherVersions.map { it.messages.single().id })

        val back = MessageVersions.switchTo(switched, 1, 0)
        assertEquals("a2b", back[1].id)
        assertEquals(0, MessageVersions.position(back[1]))
    }

    @Test
    fun onlyEmptyStoredBranchesDegradeToSingleVersionWithoutChangingSelection() {
        val malformed = msg("a2", MessageRole.ASSISTANT).copy(
            otherVersions = listOf(MessageBranch(emptyList())),
            versionIndex = 1
        )
        val stored = listOf(msg("u1"), malformed)
        assertEquals(1, MessageVersions.count(stored[1]))
        assertEquals(0, MessageVersions.position(stored[1]))
        assertSame(stored, MessageVersions.switchTo(stored, 1, 0))
    }

    @Test
    fun aRetryInTheMiddleKeepsTheOldTextAndTheLaterMessages() {
        val list = MessageVersions.addVersionKeepingRest(chat, 1, msg("a1b", MessageRole.ASSISTANT))
        assertEquals(listOf("u1", "a1b", "u2", "a2"), list.map { it.id })
        assertEquals(2, MessageVersions.count(list[1]))

        val old = MessageVersions.switchTo(list, 1, 0)
        assertEquals(listOf("u1", "a1"), old.map { it.id })
        assertEquals(list, MessageVersions.switchTo(old, 1, 1))
    }

    @Test
    fun switchingIntoAnOlderVersionKeepsTheRegeneratedRepliesInsideIt() {
        // a2 was regenerated as a2b, then u2 was edited. The old u2 path still holds both replies.
        var list = MessageVersions.addVersion(chat, 3, msg("a2b", MessageRole.ASSISTANT))
        list = MessageVersions.addVersion(list, 2, msg("u2b"))

        val back = MessageVersions.switchTo(list, 2, 0)
        assertEquals(listOf("u1", "a1", "u2", "a2b"), back.map { it.id })
        assertEquals(2, MessageVersions.count(back[3]))
        assertEquals(1, MessageVersions.position(back[3]))
        assertEquals(listOf("a2"), back[3].otherVersions.single().messages.map { it.id })

        val firstReply = MessageVersions.switchTo(back, 3, 0)
        assertEquals(listOf("u1", "a1", "u2", "a2"), firstReply.map { it.id })
        assertEquals(0, MessageVersions.position(firstReply[3]))
        assertEquals(listOf("a2b"), firstReply[3].otherVersions.single().messages.map { it.id })
        assertEquals(back[2], firstReply[2])

        assertEquals(list, MessageVersions.switchTo(back, 2, 1))
    }

    @Test
    fun revealingFindsAVersionInsideAVersionWithoutLosingAny() {
        // a2 was regenerated, then u1 was edited: a2 now sits two versions deep.
        var list = MessageVersions.addVersion(chat, 3, msg("a2b", MessageRole.ASSISTANT))
        list = MessageVersions.addVersion(list, 0, msg("u1b"))
        val everyId = MessageVersions.everyMessage(list).map { it.id }.toList().sorted()

        val found = MessageVersions.revealing(list) { it.id == "a2" }!!
        assertEquals(listOf("u1", "a1", "u2", "a2"), found.map { it.id })
        assertEquals(everyId, MessageVersions.everyMessage(found).map { it.id }.toList().sorted())
        assertEquals(2, MessageVersions.count(found[0]))
        assertEquals(2, MessageVersions.count(found[3]))

        assertSame(list, MessageVersions.revealing(list) { it.id == "u1b" })
        assertEquals(null, MessageVersions.revealing(list) { it.id == "missing" })
    }
}
