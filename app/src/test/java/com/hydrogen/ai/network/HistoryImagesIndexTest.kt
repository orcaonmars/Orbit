package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryImagesIndexTest {

    private fun message(id: String, role: MessageRole, status: MessageStatus = MessageStatus.COMPLETED) = ChatMessage(
        id = id, correlationId = id, role = role, content = id, createdAtEpochMs = 1L, status = status
    )

    @Test fun emptyChatHasNoCurrentMessage() {
        assertEquals(-1, HistoryImages.newestUserIndex(emptyList()))
    }

    @Test fun chatWithoutUserMessagesHasNoCurrentMessage() {
        val messages = listOf(message("s", MessageRole.SYSTEM), message("a", MessageRole.ASSISTANT))
        assertEquals(-1, HistoryImages.newestUserIndex(messages))
    }

    @Test fun newestUserMessageIsPickedEvenWhenRepliesFollowIt() {
        val messages = listOf(
            message("u1", MessageRole.USER),
            message("a1", MessageRole.ASSISTANT),
            message("u2", MessageRole.USER),
            message("a2", MessageRole.ASSISTANT, MessageStatus.STREAMING),
            message("s", MessageRole.SYSTEM)
        )
        assertEquals(2, HistoryImages.newestUserIndex(messages))
    }

    @Test fun singleUserMessageIsIndexZero() {
        assertEquals(0, HistoryImages.newestUserIndex(listOf(message("u", MessageRole.USER))))
    }

    @Test fun lastOfConsecutiveUserMessagesWins() {
        val messages = listOf(message("u1", MessageRole.USER), message("u2", MessageRole.USER))
        assertEquals(1, HistoryImages.newestUserIndex(messages))
    }

    @Test fun leftOutNoteIsABracketedOrbitNote() {
        assertTrue(HistoryImages.LEFT_OUT_NOTE.startsWith("[Pagoda note:"))
        assertTrue(HistoryImages.LEFT_OUT_NOTE.endsWith("]"))
        assertTrue(HistoryImages.LEFT_OUT_NOTE.contains("left out"))
    }
}
