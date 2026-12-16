package com.hydrogen.ai.data

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pinned and archived flags survive the saved chats file and a backup, and files without them still load. */
class ConversationPinArchiveCodecTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private fun chat(id: String, pinned: Boolean = false, archived: Boolean = false) = Conversation(
        id = id,
        title = "Chat $id",
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 10L,
        messages = listOf(
            ChatMessage(id = "m-$id", correlationId = "c-$id", role = MessageRole.USER, content = "hi", createdAtEpochMs = 1L)
        ),
        pinned = pinned,
        archived = archived
    )

    private val chats = listOf(chat("plain"), chat("pin", pinned = true), chat("arch", archived = true))

    private fun flags(list: List<Conversation>) = list.associate { it.id to (it.pinned to it.archived) }

    @Test
    fun savedChatsFileKeepsPinnedAndArchived() {
        val body = json.encodeToString(ListSerializer(Conversation.serializer()), chats)
        val raw = """{"schemaVersion":${ConversationFileCodec.SCHEMA_VERSION},"conversations":$body}"""
        val decoded = ConversationFileCodec.decode(raw, json)
        assertNull(decoded.problem)
        assertEquals(flags(chats), flags(decoded.conversations))
    }

    @Test
    fun savedChatsFileWithoutTheFlagsLoadsUnpinnedAndUnarchived() {
        val raw = """{"conversations":[{"id":"old","title":"Old chat","createdAtEpochMs":1,"updatedAtEpochMs":2,
            "messages":[{"id":"m","correlationId":"c","role":"USER","content":"hi","createdAtEpochMs":1}]}]}"""
        val decoded = ConversationFileCodec.decode(raw, json)
        assertNull(decoded.problem)
        val old = decoded.conversations.single()
        assertFalse(old.pinned)
        assertFalse(old.archived)
    }

    @Test
    fun backupRoundTripKeepsPinnedAndArchived() {
        val encoded = ChatBackupCodec.encode(chats, nowEpochMs = 42L)
        assertTrue(encoded.contains("\"archived\":true"))
        val decoded = ChatBackupCodec.decode(encoded) as ChatBackupCodec.DecodeResult.Success
        assertEquals(flags(chats), flags(decoded.conversations))
    }

    @Test
    fun backupWithoutTheFlagsImportsUnpinnedAndUnarchived() {
        val raw = """{"format":"${ChatBackupCodec.FORMAT}","version":${ChatBackupCodec.VERSION},"conversations":[
            {"id":"old","title":"Old chat","createdAtEpochMs":1,"updatedAtEpochMs":2,
            "messages":[{"id":"m","correlationId":"c","role":"USER","content":"hi","createdAtEpochMs":1}]}]}"""
        val decoded = ChatBackupCodec.decode(raw) as ChatBackupCodec.DecodeResult.Success
        val old = decoded.conversations.single()
        assertFalse(old.pinned)
        assertFalse(old.archived)
    }
}
