package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.EditResendPolicy
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.QuickAction
import com.hydrogen.ai.model.QuickReplies
import com.hydrogen.ai.model.RegeneratePolicy
import com.hydrogen.ai.model.ToolCallRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit14ChatActionsContractAcceptanceTest {

    private fun msg(
        id: String,
        role: MessageRole,
        status: MessageStatus = MessageStatus.COMPLETED,
        content: String = "synthetic",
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

    private fun threeTurnChat() = listOf(
        msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT),
        msg("u2", MessageRole.USER), msg("a2", MessageRole.ASSISTANT),
        msg("u3", MessageRole.USER), msg("a3", MessageRole.ASSISTANT)
    )

    @Test
    fun editDecisionsSplitEveryChatIntoKeptHistoryAndReplacedTail() {
        val chat = threeTurnChat()
        val idsBefore = chat.map { it.id }
        listOf("u1", "u2", "u3").forEachIndexed { turn, userId ->
            assertTrue(EditResendPolicy.canEdit(chat, userId, isSending = false))
            val history = EditResendPolicy.historyBefore(chat, userId)!!
            val replaced = EditResendPolicy.replacedCount(chat, userId)
            assertEquals(idsBefore.take(turn * 2), history.map { it.id })
            assertEquals(chat.size, history.size + replaced)
        }
        assertEquals(idsBefore, chat.map { it.id })
    }

    @Test
    fun keptHistoryIsASnapshotThatSurvivesLaterChangesToTheConversation() {
        val live = threeTurnChat().toMutableList()
        val history = EditResendPolicy.historyBefore(live, "u3")!!
        live.add(msg("u4", MessageRole.USER))
        live.clear()
        assertEquals(listOf("u1", "a1", "u2", "a2"), history.map { it.id })
    }

    @Test
    fun editAndResendWorkflowProducesANewTurnThatCanLaterBeRegenerated() {
        val original = threeTurnChat().take(4)
        assertEquals(2, EditResendPolicy.replacedCount(original, "u2"))
        val kept = EditResendPolicy.historyBefore(original, "u2")!!

        val sending = kept + msg("u2v2", MessageRole.USER, content = "edited question") +
            msg("a2v2", MessageRole.ASSISTANT, MessageStatus.STREAMING)
        assertEquals(original.size, sending.size)
        assertFalse(EditResendPolicy.canEdit(sending, "u2v2", isSending = true))
        assertNull(RegeneratePolicy.modeFor(sending, "a2v2"))

        val done = sending.dropLast(1) + sending.last().copy(status = MessageStatus.COMPLETED)
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(done, "a2v2"))
        assertNull(RegeneratePolicy.modeFor(done, "a1"))
        assertTrue(EditResendPolicy.canEdit(done, "u2v2", isSending = false))

        assertFalse(EditResendPolicy.canEdit(done, "u2", isSending = false))
        assertNull(EditResendPolicy.historyBefore(done, "u2"))
        assertEquals(0, EditResendPolicy.replacedCount(done, "u2"))
    }

    @Test
    fun failedAndCancelledRepliesMoveFromRetryToRegenerateAsTheChatRecovers() {
        val failed = listOf(msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT, MessageStatus.FAILED))
        assertEquals(RegeneratePolicy.Mode.RETRY, RegeneratePolicy.modeFor(failed, "a1"))

        val recovered = listOf(failed[0], failed[1].copy(status = MessageStatus.COMPLETED))
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(recovered, "a1"))

        val nextTurn = recovered + msg("u2", MessageRole.USER) +
            msg("a2", MessageRole.ASSISTANT, MessageStatus.CANCELLED)
        assertNull(RegeneratePolicy.modeFor(nextTurn, "a1"))
        assertEquals(RegeneratePolicy.Mode.RETRY, RegeneratePolicy.modeFor(nextTurn, "a2"))
        assertTrue(EditResendPolicy.canEdit(nextTurn, "u2", isSending = false))
    }

    @Test
    fun regenerateNeedsAnEarlierUserMessageNotJustEarlierReplies() {
        val assistantOnly = listOf(msg("a0", MessageRole.ASSISTANT), msg("a1", MessageRole.ASSISTANT))
        assertNull(RegeneratePolicy.modeFor(assistantOnly, "a1"))

        val consecutiveReplies = listOf(
            msg("u1", MessageRole.USER),
            msg("a1", MessageRole.ASSISTANT, MessageStatus.CANCELLED),
            msg("a2", MessageRole.ASSISTANT)
        )
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(consecutiveReplies, "a2"))
    }

    @Test
    fun toolCallsBlockRegenerationButAFailedToolTurnCanStillBeRetried() {
        val user = msg("u1", MessageRole.USER)
        val failedWithTools = msg("a1", MessageRole.ASSISTANT, MessageStatus.FAILED).copy(
            turnMetadata = GeminiTurnMetadata(toolCalls = listOf(ToolCallRecord(id = "t1", name = "run_command")))
        )
        assertEquals(RegeneratePolicy.Mode.RETRY, RegeneratePolicy.modeFor(listOf(user, failedWithTools), "a1"))

        val completedNoTools = msg("a1", MessageRole.ASSISTANT).copy(
            turnMetadata = GeminiTurnMetadata(toolCalls = emptyList())
        )
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(listOf(user, completedNoTools), "a1"))
    }

    @Test
    fun finishingPcWorkRestoresEditingForEveryEarlierUserMessage() {
        val busy = threeTurnChat().take(3) + msg("a2", MessageRole.ASSISTANT, sideEffects = true)
        assertFalse(EditResendPolicy.canEdit(busy, "u1", isSending = false))
        assertFalse(EditResendPolicy.canEdit(busy, "u2", isSending = false))

        val finished = busy.map { if (it.id == "a2") it.copy(hasSideEffectsInProgress = false) else it }
        assertTrue(EditResendPolicy.canEdit(finished, "u1", isSending = false))
        assertTrue(EditResendPolicy.canEdit(finished, "u2", isSending = false))
        assertFalse(EditResendPolicy.canEdit(finished, "u2", isSending = true))
    }

    @Test
    fun aUserMessageThatFailedToSendCanBeEditedButNotRetried() {
        val chat = listOf(
            msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT),
            msg("u2", MessageRole.USER, MessageStatus.FAILED)
        )
        assertTrue(EditResendPolicy.canEdit(chat, "u2", isSending = false))
        assertNull(RegeneratePolicy.modeFor(chat, "u2"))
        assertEquals(listOf("u1", "a1"), EditResendPolicy.historyBefore(chat, "u2")!!.map { it.id })
        assertEquals(1, EditResendPolicy.replacedCount(chat, "u2"))
    }

    @Test
    fun quickActionResolutionIsStableAndToleratesSurroundingWhitespace() {
        assertEquals(QuickAction.values().size, QuickAction.values().map { it.intentAction }.distinct().size)
        QuickAction.values().forEach { action ->
            val first = QuickAction.fromIntentAction(action.intentAction)
            assertEquals(first, QuickAction.fromIntentAction(action.intentAction))
            assertEquals(action, QuickAction.fromIntentAction("\t${action.intentAction}\n"))
        }
        assertEquals(QuickAction.NEW_CHAT, QuickAction.fromIntentAction("  ${QuickAction.SYSTEM_ASSIST}  "))
        assertNull(QuickAction.fromIntentAction("   "))
    }

    @Test
    fun quickActionOpensAFreshChatWithNothingToEditRerunOrReplyTo() {
        assertEquals(QuickAction.NEW_CHAT, QuickAction.fromIntentAction(QuickAction.SYSTEM_ASSIST))
        val fresh = emptyList<ChatMessage>()
        assertFalse(EditResendPolicy.canEdit(fresh, "u1", isSending = false))
        assertNull(EditResendPolicy.historyBefore(fresh, "u1"))
        assertEquals(0, EditResendPolicy.replacedCount(fresh, "u1"))
        assertNull(RegeneratePolicy.modeFor(fresh, "a1"))
        assertTrue(QuickReplies.suggest("").isEmpty())
    }

    @Test
    fun quickRepliesFollowTheLatestAnswerAcrossAConversation() {
        val offer = "Here is the plan. Would you like me to add tests?"
        val turn1 = listOf(msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT, content = offer))
        assertEquals(
            listOf(QuickReplies.YES, QuickReplies.NO, QuickReplies.MORE),
            QuickReplies.suggest(turn1.last().content)
        )

        val code = "Added them:\n```kotlin\nassertTrue(ok)\n```"
        val turn2 = turn1 + msg("u2", MessageRole.USER, content = QuickReplies.YES) +
            msg("a2", MessageRole.ASSISTANT, content = code)
        assertEquals(listOf(QuickReplies.EXPLAIN_CODE, QuickReplies.MORE), QuickReplies.suggest(turn2.last().content))
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(turn2, "a2"))
        assertNull(RegeneratePolicy.modeFor(turn2, "a1"))
    }

    @Test
    fun longAnswersCombineRepliesInAFixedOrderWithinTheCap() {
        val longCode = "Use this:\n```\nls\n```\n" + "word ".repeat(130)
        val codeReplies = QuickReplies.suggest(longCode)
        assertEquals(listOf(QuickReplies.EXPLAIN_CODE, QuickReplies.SHORTER, QuickReplies.MORE), codeReplies)
        assertEquals(codeReplies, QuickReplies.suggest(longCode))

        val longOffer = "word ".repeat(130).trim() + ". Shall I continue?"
        val offerReplies = QuickReplies.suggest(longOffer)
        assertEquals(listOf(QuickReplies.YES, QuickReplies.NO, QuickReplies.SHORTER), offerReplies)
        assertTrue(offerReplies.size <= QuickReplies.MAX)
    }
}
