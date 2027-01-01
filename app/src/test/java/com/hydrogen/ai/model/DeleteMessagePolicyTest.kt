package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DeleteMessagePolicyTest {
    private fun message(id: String, role: MessageRole, status: MessageStatus = MessageStatus.COMPLETED, busy: Boolean = false) =
        ChatMessage(id, "turn", role, id, 1, status = status, hasSideEffectsInProgress = busy)

    private val chat = listOf(message("q0", MessageRole.USER), message("a0", MessageRole.ASSISTANT), message("b0", MessageRole.ASSISTANT),
        message("q1", MessageRole.USER), message("a1", MessageRole.ASSISTANT))

    private fun removed(messages: List<ChatMessage>, id: String) = DeleteMessagePolicy.removed(messages, id).map { it.id }

    @Test fun aReplyGoesAlone() = assertEquals(listOf("a0"), removed(chat, "a0"))

    @Test fun aQuestionTakesItsRepliesAndNothingLater() {
        assertEquals(listOf("q0", "a0", "b0"), removed(chat, "q0"))
        assertEquals(listOf("q1", "a1"), removed(chat, "q1"))
    }

    @Test fun nothingGoesWhileItIsStillBeingWritten() {
        assertEquals(emptyList<String>(), removed(chat.dropLast(1) + message("a1", MessageRole.ASSISTANT, MessageStatus.STREAMING), "q1"))
        assertEquals(emptyList<String>(), removed(chat.dropLast(1) + message("a1", MessageRole.ASSISTANT, busy = true), "a1"))
        assertEquals(emptyList<String>(), removed(chat, "gone"))
    }
}
