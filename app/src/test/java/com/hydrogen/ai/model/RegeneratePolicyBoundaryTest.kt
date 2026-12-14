package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RegeneratePolicyBoundaryTest {

    private fun msg(id: String, role: MessageRole, status: MessageStatus = MessageStatus.COMPLETED) =
        ChatMessage(id = id, correlationId = id, role = role, content = "x", createdAtEpochMs = 1L, status = status)

    private val user = msg("u1", MessageRole.USER)

    @Test
    fun emptyChatHasNothingToRerun() {
        assertNull(RegeneratePolicy.modeFor(emptyList(), "a1"))
    }

    @Test
    fun inFlightRepliesCannotBeRerun() {
        for (status in listOf(MessageStatus.STAGED, MessageStatus.DISPATCHED, MessageStatus.STREAMING)) {
            assertNull(status.name, RegeneratePolicy.modeFor(listOf(user, msg("a1", MessageRole.ASSISTANT, status)), "a1"))
        }
    }

    @Test
    fun completedSystemMessageIsNotRegenerated() {
        assertNull(RegeneratePolicy.modeFor(listOf(user, msg("s", MessageRole.SYSTEM)), "s"))
    }

    @Test
    fun regenerateNeedsAUserMessageBeforeTheReply() {
        val afterSystemOnly = listOf(msg("s", MessageRole.SYSTEM), msg("a1", MessageRole.ASSISTANT))
        assertNull(RegeneratePolicy.modeFor(afterSystemOnly, "a1"))
        val userFirst = listOf(user, msg("s", MessageRole.SYSTEM), msg("a1", MessageRole.ASSISTANT))
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(userFirst, "a1"))
    }

    @Test
    fun retryDoesNotNeedToBeTheLatestReplyOrHaveAUserMessage() {
        val chat = listOf(
            user,
            msg("a1", MessageRole.ASSISTANT, MessageStatus.FAILED),
            msg("u2", MessageRole.USER),
            msg("a2", MessageRole.ASSISTANT)
        )
        assertEquals(RegeneratePolicy.Mode.RETRY, RegeneratePolicy.modeFor(chat, "a1"))
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(chat, "a2"))
        val lone = listOf(msg("a0", MessageRole.ASSISTANT, MessageStatus.CANCELLED))
        assertEquals(RegeneratePolicy.Mode.RETRY, RegeneratePolicy.modeFor(lone, "a0"))
    }

    @Test
    fun metadataWithoutToolCallsStillAllowsRegenerate() {
        val reply = msg("a1", MessageRole.ASSISTANT).copy(turnMetadata = GeminiTurnMetadata(finishReason = "STOP"))
        assertEquals(RegeneratePolicy.Mode.REGENERATE, RegeneratePolicy.modeFor(listOf(user, reply), "a1"))
    }

    @Test
    fun sideEffectsBlockEvenACompletedLatestReply() {
        val busy = msg("a1", MessageRole.ASSISTANT).copy(hasSideEffectsInProgress = true)
        assertNull(RegeneratePolicy.modeFor(listOf(user, busy), "a1"))
    }

    @Test
    fun duplicateIdsResolveToTheFirstOccurrence() {
        val chat = listOf(user, msg("a", MessageRole.ASSISTANT), msg("u2", MessageRole.USER), msg("a", MessageRole.ASSISTANT))
        // The first "a" is not the latest reply, so it cannot be regenerated.
        assertNull(RegeneratePolicy.modeFor(chat, "a"))
    }
}
