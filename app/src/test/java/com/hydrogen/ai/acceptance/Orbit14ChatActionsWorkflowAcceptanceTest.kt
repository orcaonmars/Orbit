package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.EditResendPolicy
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.QuickAction
import com.hydrogen.ai.model.QuickReplies
import com.hydrogen.ai.model.RegeneratePolicy
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit14ChatActionsWorkflowAcceptanceTest {

    private fun msg(
        id: String,
        role: MessageRole,
        status: MessageStatus = MessageStatus.COMPLETED,
        content: String = "synthetic $id",
        sideEffects: Boolean = false
    ) = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = content,
        createdAtEpochMs = 1L,
        status = status,
        hasSideEffectsInProgress = sideEffects
    )

    @Test
    fun pcWorkInAnEarlierReplyBlocksOnlyEditsThatWouldRewriteItAndNotRegeneratingTheLatest() {
        val chat = listOf(
            msg("u1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT, sideEffects = true),
            msg("u2", MessageRole.USER),
            msg("a2", MessageRole.ASSISTANT)
        )

        assertFalse(EditResendPolicy.canEdit(chat, "u1", isSending = false))
        assertTrue(EditResendPolicy.canEdit(chat, "u2", isSending = false))
        assertNull(RegeneratePolicy.modeFor(chat, "a1"))
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(chat, "a2"))

        val kept = EditResendPolicy.historyBefore(chat, "u2")!!
        assertEquals(listOf("u1", "a1"), kept.map { it.id })
        assertTrue(kept.last().hasSideEffectsInProgress)
        assertEquals(2, EditResendPolicy.replacedCount(chat, "u2"))
    }

    @Test
    fun duplicateIdsResolveToTheFirstMatchInEveryPolicy() {
        val chat = listOf(
            msg("dup", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT),
            msg("u2", MessageRole.USER),
            msg("dup", MessageRole.ASSISTANT)
        )

        assertTrue(EditResendPolicy.canEdit(chat, "dup", isSending = false))
        assertEquals(emptyList<String>(), EditResendPolicy.historyBefore(chat, "dup")!!.map { it.id })
        assertEquals(4, EditResendPolicy.replacedCount(chat, "dup"))
        // The first "dup" is a user message, so the trailing assistant "dup" is never offered a rerun by id.
        assertNull(RegeneratePolicy.modeFor(chat, "dup"))
    }

    @Test
    fun startIdeaDraftBecomesAnEditableFirstTurnThatGainsRerunAndQuickRepliesOnceAnswered() {
        val trip = StartIdeas.ALL.first { it.id == "trip" }
        val firstTurn = listOf(msg("u1", MessageRole.USER, content = trip.draft + "Lisbon"))

        assertTrue(EditResendPolicy.canEdit(firstTurn, "u1", isSending = false))
        assertEquals(emptyList<ChatMessage>(), EditResendPolicy.historyBefore(firstTurn, "u1"))
        assertEquals(1, EditResendPolicy.replacedCount(firstTurn, "u1"))
        assertNull(RegeneratePolicy.modeFor(firstTurn, "u1"))

        val answer = "Day one: old town. Day two: the coast. Would you like a packing list?"
        val answered = firstTurn + msg("a1", MessageRole.ASSISTANT, content = answer)

        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(answered, "a1"))
        assertEquals(
            listOf(QuickReplies.YES, QuickReplies.NO, QuickReplies.MORE),
            QuickReplies.suggest(answered.last().content)
        )
        assertTrue(EditResendPolicy.canEdit(answered, "u1", isSending = false))
        assertEquals(2, EditResendPolicy.replacedCount(answered, "u1"))
    }

    @Test
    fun anOlderFailedReplyStaysRetryableAlongsideARegenerableLatestReply() {
        val chat = listOf(
            msg("u1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT, MessageStatus.FAILED),
            msg("u2", MessageRole.USER),
            msg("a2", MessageRole.ASSISTANT)
        )

        assertEquals(RegeneratePolicy.Mode.RETRY, RegeneratePolicy.modeFor(chat, "a1"))
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(chat, "a2"))
        assertTrue(EditResendPolicy.canEdit(chat, "u1", isSending = false))
        assertEquals(4, EditResendPolicy.replacedCount(chat, "u1"))

        val kept = EditResendPolicy.historyBefore(chat, "u2")!!
        assertEquals(listOf("u1", "a1"), kept.map { it.id })
        assertEquals(MessageStatus.FAILED, kept.last().status)
    }

    @Test
    fun aStreamingReplyFreezesEditAndRerunUntilItCompletes() {
        val streaming = listOf(
            msg("u1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT, MessageStatus.STREAMING)
        )
        assertNull(RegeneratePolicy.modeFor(streaming, "a1"))
        assertFalse(EditResendPolicy.canEdit(streaming, "u1", isSending = true))

        val completed = listOf(
            streaming[0],
            streaming[1].copy(status = MessageStatus.COMPLETED, content = "Paris is the capital of France.")
        )
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(completed, "a1"))
        assertTrue(EditResendPolicy.canEdit(completed, "u1", isSending = false))
        assertEquals(listOf(QuickReplies.MORE), QuickReplies.suggest(completed.last().content))
    }

    @Test
    fun toolCallsWithoutPendingWorkStillAllowEditingTheTurnThatCausedThem() {
        val withTools = msg("a1", MessageRole.ASSISTANT).copy(
            turnMetadata = GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord(id = "t1", name = "read_file")))
        )
        val chat = listOf(msg("u1", MessageRole.USER), withTools)

        assertNull(RegeneratePolicy.modeFor(chat, "a1"))
        assertTrue(EditResendPolicy.canEdit(chat, "u1", isSending = false))
        assertEquals(2, EditResendPolicy.replacedCount(chat, "u1"))
        assertEquals(emptyList<ChatMessage>(), EditResendPolicy.historyBefore(chat, "u1"))
    }

    @Test
    fun newChatShortcutAndAssistGestureLeadToTheSameDeterministicStartScreen() {
        val fromShortcut = QuickAction.fromIntentAction(QuickAction.NEW_CHAT.intentAction)
        val fromAssist = QuickAction.fromIntentAction(QuickAction.SYSTEM_ASSIST)
        assertEquals(QuickAction.NEW_CHAT, fromShortcut)
        assertEquals(fromShortcut, fromAssist)

        val seed = 20261130L
        val three = StartIdeas.pick(seed)
        assertEquals(three, StartIdeas.pick(seed))
        assertEquals(three.take(2), StartIdeas.pick(seed, 2))
        assertEquals(StartIdeas.ALL.toSet(), StartIdeas.pick(seed, StartIdeas.ALL.size).toSet())
    }

    @Test
    fun requestDecisionsNeverModifyTheConversationTheyInspect() {
        val chat = arrayListOf(
            msg("u1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT, MessageStatus.CANCELLED),
            msg("u2", MessageRole.USER),
            msg("a2", MessageRole.ASSISTANT, content = "Done.\nShall I continue?")
        )
        val before = chat.toList()

        val firstPass = listOf(
            EditResendPolicy.canEdit(chat, "u2", isSending = false),
            EditResendPolicy.historyBefore(chat, "u2"),
            EditResendPolicy.replacedCount(chat, "u2"),
            RegeneratePolicy.modeFor(chat, "a1"),
            RegeneratePolicy.modeFor(chat, "a2"),
            QuickReplies.suggest(chat.last().content)
        )
        val secondPass = listOf(
            EditResendPolicy.canEdit(chat, "u2", isSending = false),
            EditResendPolicy.historyBefore(chat, "u2"),
            EditResendPolicy.replacedCount(chat, "u2"),
            RegeneratePolicy.modeFor(chat, "a1"),
            RegeneratePolicy.modeFor(chat, "a2"),
            QuickReplies.suggest(chat.last().content)
        )

        assertEquals(before, chat)
        assertEquals(firstPass, secondPass)
        assertEquals(RegeneratePolicy.Mode.RETRY, firstPass[3])
        assertEquals(RegeneratePolicy.Mode.REGENERATE, firstPass[4])
        assertEquals(listOf(QuickReplies.YES, QuickReplies.NO, QuickReplies.MORE), firstPass[5])
    }
}
