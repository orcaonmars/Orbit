package com.hydrogen.ai.ui

import com.hydrogen.ai.model.*
import org.junit.Assert.*
import org.junit.Test

class StartupRecoveryAllocationTest {
    private fun message(id: String, status: MessageStatus = MessageStatus.COMPLETED, role: MessageRole = MessageRole.ASSISTANT) =
        ChatMessage(id, id, role, "partial $id", 3L, status = status)
    private fun chat(id: String, messages: List<ChatMessage>) =
        Conversation(id, id, 1L, 2L, messages = messages)

    @Test fun unchangedLargeHistoryPreservesChatAndMessageIdentity() {
        val original = (0 until 2000).map { i ->
            chat("chat-$i", (0 until 50).map { j -> message("$i-$j") })
        }
        val (result, changed) = reconcileInterruptedConversations(original, 100L)
        assertFalse(changed)
        assertNotSame(original, result)
        assertEquals(original, result)
        original.indices.forEach { i ->
            assertSame(original[i], result[i])
            assertSame(original[i].messages, result[i].messages)
        }
    }

    @Test fun onlyAHostedServiceIsSaidToMaybeCountAnInterruptedReply() {
        for ((address, counted) in listOf("http://127.0.0.1:11434" to false, "http://192.168.1.20:1234" to false,
            "https://api.example.com" to true)) {
            val reply = message("a", MessageStatus.STREAMING)
                .copy(requestProfile = ReplyRequestProfile.from(RelayConfig(baseUrl = address, modelId = "m")))
            val (result, _) = reconcileInterruptedConversations(listOf(chat("chat", listOf(reply))), 5L)
            val text = result.single().messages.single().error!!.userMessage
            assertEquals(text, counted, text.contains("may still count it"))
        }
    }

    @Test fun mutableCompletedHistoryCannotEraseRecoveredSnapshot() {
        val original = mutableListOf(chat("first", listOf(message("a"))),
            chat("second", emptyList()))
        val expected = original.toList()
        val (result, changed) = reconcileInterruptedConversations(original, 100L)
        assertFalse(changed)
        original.clear()
        assertEquals(expected, result)
        assertSame(expected[0].messages, result[0].messages)
    }

    @Test fun initiallyEmptyMutableHistoryCannotMutateRecoveredSnapshot() {
        val original = mutableListOf<Conversation>()
        val (result, changed) = reconcileInterruptedConversations(original, 100L)
        assertFalse(changed)
        original.add(chat("later", emptyList()))
        assertTrue(result.isEmpty())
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

    @Test fun theDetailSaysInPlainWordsWhatArrived() {
        fun detail(text: String) = reconcileInterruptedConversations(listOf(com.hydrogen.ai.model.Conversation("c", "C", 1L, 1L, messages = listOf(
            com.hydrogen.ai.model.ChatMessage("m", "m", com.hydrogen.ai.model.MessageRole.ASSISTANT, text, 1L,
                status = com.hydrogen.ai.model.MessageStatus.STREAMING)))), 2L).first.single().messages.single().error?.technicalDetail
        org.junit.Assert.assertEquals("The reply stopped when Pagoda closed. The text above is what arrived.", detail("Half"))
        org.junit.Assert.assertEquals("The reply stopped when Pagoda closed. None of it had arrived.", detail(""))
    }
}
