package com.hydrogen.ai.model

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ConversationBranchTreeTest {
    private fun msg(id: String, role: MessageRole = MessageRole.USER, text: String = id) =
        ChatMessage(id, "turn-$id", role, text, 1L)
    private fun chat(id: String, vararg messages: ChatMessage) = Conversation(id, "Chat $id", 1L, 1L, messages = messages.toList())
    private fun fork(source: Conversation, message: String, id: String, now: Long = 2L): Conversation? {
        var sequence = 0
        return ConversationBranch.forkAt(source, message, id, now) { "$id-${sequence++}" }
    }

    @Test fun everySettledVisibleTurnCanForkItsInclusiveDisplayedPrefix() {
        val source = chat("root", msg("q1"), msg("a1", MessageRole.ASSISTANT), msg("q2"), msg("a2", MessageRole.ASSISTANT))
        for ((index, selected) in source.messages.withIndex()) {
            val child = fork(source, selected.id, "b$index")!!
            assertEquals(source.messages.take(index + 1).map { it.content }, child.messages.map { it.content })
            assertEquals(ConversationForkOrigin(source.id, selected.id), child.forkOrigin)
            assertEquals(child.messages.size * 2, child.messages.flatMap { listOf(it.id, it.correlationId) }.distinct().size)
            assertTrue(child.messages.none { candidate -> source.messages.any { it.id == candidate.id || it.correlationId == candidate.correlationId } })
            assertTrue(child.messages.all { it.otherVersions.isEmpty() })
        }
        assertEquals(listOf("q1", "a1", "q2", "a2"), source.messages.map { it.id })
    }

    @Test fun comparisonBecomesTheOnlyAnswerForThatQuestionOnTheNewPath() {
        val source = chat("root", msg("q1"), msg("first", MessageRole.ASSISTANT),
            msg("second", MessageRole.ASSISTANT).copy(comparison = true), msg("third", MessageRole.ASSISTANT).copy(comparison = true))
        val branch = fork(source, "third", "choice")!!
        assertEquals(listOf("q1", "third"), branch.messages.map { it.content })
        assertFalse(branch.messages.last().comparison)
        assertTrue(source.messages.last().comparison)
        assertEquals(ConversationForkOrigin("root", "third"), branch.forkOrigin)
    }

    @Test fun refusesTemporaryInFlightEmptyAndUnfinishedToolPlaceholders() {
        val safe = msg("q")
        val waiting = msg("a", MessageRole.ASSISTANT).copy(status = MessageStatus.STREAMING)
        val error = msg("a", MessageRole.ASSISTANT, "").copy(status = MessageStatus.FAILED)
        val running = msg("a", MessageRole.ASSISTANT).copy(hasSideEffectsInProgress = true)
        val unresolved = msg("a", MessageRole.ASSISTANT).copy(turnMetadata = GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord("pending", "read", executed = true))))
        for (unsafe in listOf(waiting, error, running, unresolved, msg("a", MessageRole.SYSTEM))) {
            assertFalse(ConversationBranch.canFork(unsafe))
            assertNull(fork(chat("root", safe, unsafe), unsafe.id, "bad"))
        }
        assertNull(fork(chat("root", safe).copy(temporary = true), "q", "bad"))
        assertNull(fork(chat("root", safe, running, msg("later")), "later", "bad"))
        val partial = msg("a", MessageRole.ASSISTANT).copy(status = MessageStatus.CANCELLED)
        assertNotNull(fork(chat("root", safe, partial), "a", "partial"))
    }

    @Test fun anUnexecutedUnansweredToolRequestCannotBecomePartOfAnyFork() {
        val ask = msg("q")
        val pending = msg("a", MessageRole.ASSISTANT).copy(turnMetadata = GeminiTurnMetadata(
            toolCalls = listOf(ToolCallRecord("waiting", "read", executed = false, answered = false))))
        assertFalse(ConversationBranch.canFork(pending))
        assertNull(fork(chat("root", ask, pending), "a", "bad"))
        assertNull(fork(chat("root", ask, pending, msg("later")), "later", "bad"))
    }

    @Test fun keepsFilesAndCapButDropsReceiptsLiveSignaturesAndRetryState() {
        val shared = AttachmentManifestItem("photo", "view.png", "image/png", 12L, "file:///private/view.png")
        val user = msg("q", text = "").copy(attachments = listOf(shared))
        val call = ToolCallRecord("tool", "read", thoughtSignature = "old", executed = true, answered = true,
            chatSignatures = mapOf("signature" to "ephemeral"))
        val answer = msg("a", MessageRole.ASSISTANT).copy(
            turnMetadata = GeminiTurnMetadata(thoughtSignature = "old", toolCalls = listOf(call)),
            requestProfile = ReplyRequestProfile(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, "fingerprint", "test", "test", ReasoningMode.AUTO),
            photoCoverage = PhotoCoverage(listOf(1), emptyList()), spend = listOf(SpendReceipt("Fake", estimatedNanoUsd = 12L)))
        val source = chat("root", user, answer).copy(costCapNanoUsd = 99L)
        assertTrue(ConversationBranch.canFork(user))
        val copy = fork(source, "a", "child")!!
        assertEquals(listOf(shared), copy.messages.first().attachments)
        assertEquals(99L, copy.costCapNanoUsd)
        val historical = copy.messages.last()
        assertTrue(historical.spend.isEmpty())
        assertNull(historical.requestProfile)
        assertNull(historical.photoCoverage)
        assertNull(historical.turnMetadata!!.thoughtSignature)
        val copiedCall = historical.turnMetadata.toolCalls.single()
        assertNotEquals(call.id, copiedCall.id)
        assertEquals(call.copy(id = copiedCall.id, thoughtSignature = null, chatSignatures = emptyMap()), copiedCall)
        assertEquals(12L, source.messages.last().spend.single().estimatedNanoUsd)
    }

    @Test fun treesShowSiblingsNestedBranchesAndHiddenForkPointsWithoutOtherChats() {
        val root = chat("root", msg("q"), msg("old", MessageRole.ASSISTANT))
        val first = fork(root, "old", "first", 2L)!!
        val second = fork(root, "q", "second", 3L)!!
        val deep = fork(first, first.messages.last().id, "deep", 4L)!!
        val revised = root.copy(messages = MessageVersions.addVersion(root.messages, 1, msg("new", MessageRole.ASSISTANT)))
        val docs = listOf(second, deep, chat("unrelated", msg("x")), revised, first)
        val rows = ConversationBranchTree.rows(docs, "deep")
        assertEquals(listOf("root", "first", "deep", "second"), rows.map { it.chatId })
        assertEquals(listOf(0, 1, 2, 1), rows.map { it.depth })
        assertEquals(listOf("deep"), rows.filter { it.active }.map { it.chatId })
        assertEquals(rows.map { it.chatId }, ConversationBranchTree.rows(docs, "second").map { it.chatId })
        assertEquals("Chat root (branch 2)", ConversationBranch.availableTitle(root.title, setOf(first.title)))
    }

    @Test fun missingOrAmbiguousParentsBecomeRootsAndCyclesAreCutDeterministically() {
        val root = chat("root", msg("q"))
        val child = fork(root, "q", "child")!!
        val grand = fork(child, child.messages.single().id, "grand")!!
        assertEquals(listOf("child", "grand"), ConversationBranchTree.rows(listOf(child, grand), "grand").map { it.chatId })
        assertEquals(listOf("child", "grand"), ConversationBranchTree.rows(listOf(root.copy(messages = emptyList()), child, grand), "child").map { it.chatId })
        assertEquals(listOf("child", "grand"), ConversationBranchTree.rows(listOf(root, root.copy(title = "ambiguous"), child, grand), "child").map { it.chatId })
        val a = chat("a", msg("qa")).copy(forkOrigin = ConversationForkOrigin("b", "qb"))
        val b = chat("b", msg("qb")).copy(forkOrigin = ConversationForkOrigin("a", "qa"))
        for (current in listOf("a", "b")) {
            val rows = ConversationBranchTree.rows(listOf(b, a), current)
            assertEquals(listOf("a", "b"), rows.map { it.chatId })
            assertEquals(listOf(0, 1), rows.map { it.depth })
        }
    }

    @Test fun optionalLineageSurvivesSaveAndOldChatsRemainOrdinaryRoots() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val root = chat("root", msg("q"))
        val child = fork(root, "q", "child")!!
        val old = json.encodeToString(root)
        assertFalse(old.contains("forkOrigin"))
        assertNull(json.decodeFromString<Conversation>(old).forkOrigin)
        assertEquals(child, json.decodeFromString<Conversation>(json.encodeToString(child)))
    }
}
