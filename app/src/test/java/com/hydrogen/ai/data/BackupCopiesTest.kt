package com.hydrogen.ai.data

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.PhotoJobCost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCopiesTest {
    private val suffix = " (from backup)"
    private fun message(id: String, text: String = "text $id", status: MessageStatus = MessageStatus.COMPLETED) =
        ChatMessage(id, "c-$id", MessageRole.USER, text, 1L, status = status)
    private fun chat(id: String, vararg messages: ChatMessage) =
        Conversation(id, "Chat $id", 1L, 2L, messages = messages.toList())
    private fun find(phone: List<Conversation>, backup: List<Conversation>) =
        ChatBackupCodec.merge(phone, backup).conversations.let { BackupCopies.find(it, backup, phone.map { chat -> chat.id }.toSet()) }

    @Test fun onlyAChatThatLacksMessagesIsOfferedAndOnlyOnce() {
        val full = chat("a", message("1"), message("2"), message("3")).copy(pinned = true, archived = true)
        val same = chat("b", message("1"))
        val phone = listOf(chat("a", message("1"), message("own")), same)
        val found = find(phone, listOf(full, same, chat("new", message("9"))))
        assertEquals(listOf(BackupCopies.Fuller(full, 2)), found)

        val copy = BackupCopies.copyOf(found.single(), suffix, 9L)
        assertEquals("Chat a (from backup)", copy.title)
        assertNotEquals("a", copy.id)
        assertEquals(full.messages, copy.messages)
        assertFalse(copy.pinned || copy.archived)
        assertTrue(find(phone + copy, listOf(full, same)).isEmpty())
        assertTrue("A copy that was continued still counts",
            find(phone + copy.copy(title = "Renamed", messages = copy.messages + message("later")), listOf(full)).isEmpty())
        assertEquals("A newer backup with more is offered", 1,
            find(phone + copy, listOf(full.copy(messages = full.messages + message("4")))).single().missing)
    }

    @Test fun earlierVersionsCountOnBothSides() {
        val edited = MessageVersions.addVersion(listOf(message("1"), message("2")), 0, message("1b"))
        val withVersions = chat("a", *edited.toTypedArray())
        assertTrue("The phone keeps the old path as a version",
            find(listOf(withVersions), listOf(chat("a", message("1"), message("2")))).isEmpty())
        assertEquals("The backup's old path is missing on the phone", 2,
            find(listOf(chat("a", message("1b"))), listOf(withVersions)).single().missing)
    }

    @Test fun aRetriedEmptyFailureIsNotMissingButTextAndFilesAre() {
        val phone = listOf(chat("a", message("1"), message("retried")))
        assertTrue(find(phone, listOf(chat("a", message("1"), message("failed", "", MessageStatus.FAILED)))).isEmpty())
        assertEquals(1, find(phone, listOf(chat("a", message("1"), message("cut", "Half", MessageStatus.FAILED)))).size)
        val file = AttachmentManifestItem("f", "photo.jpg", "image/jpeg", 1L, "")
        assertEquals(1, find(phone, listOf(chat("a", message("p", "").copy(missingFiles = listOf(file))))).size)
    }

    @Test fun aCopyAlreadyInTheBackupIsNotAddedTwice() {
        val full = chat("a", message("1"), message("2"))
        val lossy = chat("a", message("1"))
        val copy = BackupCopies.copyOf(find(listOf(lossy), listOf(full)).single(), suffix, 9L)
        // The backup holds both the full chat and an earlier copy of it; restoring brings the copy by itself.
        assertTrue(find(listOf(lossy), listOf(full, copy)).isEmpty())
    }

    @Test fun aCopyDoesNotCountRepliesTheOriginalChatAskedForAsItsOwnCosts() {
        val reply = ChatMessage("r", "c", MessageRole.ASSISTANT, "Hello", 5L, modelId = "some-model")
        val full = chat("a", message("1"), reply)
        val copy = BackupCopies.copyOf(BackupCopies.Fuller(full, 1), suffix, 9L)
        assertEquals(1, PhotoJobCost.unpricedRequests(full.messages, full.createdAtEpochMs))
        assertEquals(0, PhotoJobCost.unpricedRequests(copy.messages, copy.createdAtEpochMs))
        assertEquals(1, PhotoJobCost.unpricedRequests(copy.messages + reply.copy(id = "later", createdAtEpochMs = 10L), copy.createdAtEpochMs))
        assertEquals("Its place in the list stays", full.updatedAtEpochMs, copy.updatedAtEpochMs)
    }

    @Test fun aPartlyReadBackupOffersOnlyWhatCouldBeRead() {
        val text = ChatBackupCodec.encode(listOf(chat("a", message("1"), message("2"), message("3"))), 1L)
        assertTrue("A cut-off file offers nothing", ChatBackupCodec.decode(text.dropLast(5)) is ChatBackupCodec.DecodeResult.Failure)

        val partly = text.replace("\"content\":\"text 3\"", "\"content\":[]")
        assertNotEquals(text, partly)
        val read = ChatBackupCodec.decode(partly) as ChatBackupCodec.DecodeResult.Success
        assertEquals(1, read.damagedMessages)
        assertEquals(1, find(listOf(chat("a", message("1"))), read.conversations).single().missing)
        assertTrue(find(listOf(chat("a", message("1"), message("2"))), read.conversations).isEmpty())
    }

    @Test fun thousandsOfMessagesAndLongTitlesFit() {
        val many = Array(6_000) { message("m$it") }
        val full = chat("a", *many).copy(title = "\uD83D\uDE00".repeat(40))
        val found = find(listOf(chat("a", *many.copyOf(10).requireNoNulls())), listOf(full)).single()
        assertEquals(5_990, found.missing)
        val title = BackupCopies.copyOf(found, suffix, 9L).title
        assertTrue(title.length <= 80 && title.endsWith("\u2026$suffix"))
        assertFalse(title.substringBefore('\u2026').last().isHighSurrogate())
        // The copy must survive a backup of its own.
        val copy = BackupCopies.copyOf(found, suffix, 9L)
        val back = ChatBackupCodec.decode(ChatBackupCodec.encode(listOf(copy), 1L)) as ChatBackupCodec.DecodeResult.Success
        assertEquals(listOf(copy), back.conversations)
    }
}
