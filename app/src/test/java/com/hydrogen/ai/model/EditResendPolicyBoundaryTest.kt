package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditResendPolicyBoundaryTest {

    private fun msg(id: String, role: MessageRole, content: String = "x", sideEffects: Boolean = false) =
        ChatMessage(
            id = id,
            correlationId = id,
            role = role,
            content = content,
            createdAtEpochMs = 1L,
            hasSideEffectsInProgress = sideEffects
        )

    @Test
    fun emptyChatHasNothingToEdit() {
        assertFalse(EditResendPolicy.canEdit(emptyList(), "u1", isSending = false))
        assertNull(EditResendPolicy.historyBefore(emptyList(), "u1"))
        assertEquals(0, EditResendPolicy.replacedCount(emptyList(), "u1"))
    }

    @Test
    fun systemMessagesAreNeverEditable() {
        val chat = listOf(msg("s", MessageRole.SYSTEM), msg("u1", MessageRole.USER))
        assertFalse(EditResendPolicy.canEdit(chat, "s", isSending = false))
        assertTrue(EditResendPolicy.canEdit(chat, "u1", isSending = false))
    }

    @Test
    fun pcWorkOnTheEditedMessageItselfBlocksIt() {
        val chat = listOf(msg("u1", MessageRole.USER, sideEffects = true))
        assertFalse(EditResendPolicy.canEdit(chat, "u1", isSending = false))
    }

    @Test
    fun lastUserMessageWithNoReplyYetIsEditable() {
        val chat = listOf(msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT), msg("u2", MessageRole.USER))
        assertTrue(EditResendPolicy.canEdit(chat, "u2", isSending = false))
        assertEquals(listOf("u1", "a1"), EditResendPolicy.historyBefore(chat, "u2")!!.map { it.id })
        assertEquals(1, EditResendPolicy.replacedCount(chat, "u2"))
    }

    @Test
    fun duplicateIdsResolveToTheFirstOccurrence() {
        val chat = listOf(
            msg("dup", MessageRole.USER, content = "first"),
            msg("a1", MessageRole.ASSISTANT),
            msg("dup", MessageRole.USER, content = "second")
        )
        assertEquals(emptyList<String>(), EditResendPolicy.historyBefore(chat, "dup")!!.map { it.id })
        assertEquals(3, EditResendPolicy.replacedCount(chat, "dup"))
    }

    @Test
    fun historyAndReplacedCountAlwaysAddUpToTheWholeChat() {
        val chat = listOf(
            msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT),
            msg("u2", MessageRole.USER), msg("a2", MessageRole.ASSISTANT),
            msg("u3", MessageRole.USER)
        )
        for (message in chat) {
            val kept = EditResendPolicy.historyBefore(chat, message.id)!!
            val replaced = EditResendPolicy.replacedCount(chat, message.id)
            assertEquals(message.id, chat.size, kept.size + replaced)
            assertEquals(chat.subList(0, kept.size), kept)
            assertEquals(message, chat[kept.size])
        }
    }

    @Test
    fun historyIsACopyThatSurvivesLaterChangesToTheChat() {
        val chat = mutableListOf(msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT), msg("u2", MessageRole.USER))
        val kept = EditResendPolicy.historyBefore(chat, "u2")!!
        chat.clear()
        chat += msg("other", MessageRole.USER)
        // A subList view would throw ConcurrentModificationException here.
        assertEquals(listOf("u1", "a1"), kept.map { it.id })
    }
}
