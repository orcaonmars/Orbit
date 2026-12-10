package com.hydrogen.ai.ui

import com.hydrogen.ai.model.*
import org.junit.Assert.*
import org.junit.Test

class StartupRecoveryAllocationTest {
    private fun message(id: String, status: MessageStatus = MessageStatus.COMPLETED, role: MessageRole = MessageRole.ASSISTANT) =
        ChatMessage(id, id, role, "partial $id", 3L, status = status)
    private fun chat(id: String, messages: List<ChatMessage>) =
        Conversation(id, id, 1L, 2L, messages = messages)

    @Test fun unchangedLargeHistoryReusesOriginalList() {
        val original = (0 until 2000).map { i ->
            chat("chat-$i", (0 until 50).map { j -> message("$i-$j") })
        }
        val (result, changed) = reconcileInterruptedConversations(original, 100L)
        assertFalse(changed)
        assertSame(original, result)
    }

    @Test fun mixedHistoryRepairsOnlyInterruptedAssistantReplies() {
        val normal = chat("normal", listOf(message("done")))
        val user = message("user", MessageStatus.STREAMING, MessageRole.USER)
        val streamed = message("a", MessageStatus.STREAMING)
        val dispatched = message("b", MessageStatus.DISPATCHED)
        val completed = message("done2")
        val interrupted = chat("interrupted", listOf(user, streamed, completed, dispatched))
        val original = listOf(normal, interrupted)
        val (result, changed) = reconcileInterruptedConversations(original, 100L)
        assertTrue(changed)
        assertNotSame(original, result)
        assertSame(normal, result[0])
        assertSame(user, result[1].messages[0])
        assertSame(completed, result[1].messages[2])
        for (i in listOf(1, 3)) {
            assertEquals(MessageStatus.FAILED, result[1].messages[i].status)
            assertEquals(original[1].messages[i].content, result[1].messages[i].content)
            assertEquals("local_lifecycle", result[1].messages[i].error?.sourceLayer)
        }
        assertEquals(100L, result[1].updatedAtEpochMs)
        assertEquals(MessageStatus.STREAMING, original[1].messages[1].status)
        assertEquals(MessageStatus.DISPATCHED, original[1].messages[3].status)
    }
}
