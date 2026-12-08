package com.hydrogen.ai.data

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationStreamingWriteTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    @Test fun streamingSnapshotRetainsTheExistingUtf8JsonFormat() = runTest {
        val root = temporaryFolder.newFolder()
        val chats = listOf(Conversation("unicode", "文書 🙂", 1L, 2L, messages = listOf(
            ChatMessage("q", "q", MessageRole.USER, "你好 🙂\n\"quoted\" \\ path", 1L))))
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
        val legacy = "{\"schemaVersion\":1,\"conversations\":" + json.encodeToString(chats) + "}"
        FileConversationStore(root).saveConversations(chats)
        assertArrayEquals(legacy.toByteArray(Charsets.UTF_8), File(root, "conversations.json").readBytes())
        assertEquals(chats, FileConversationStore(root).loadConversations())
    }
    @Test fun failedStreamingWriteKeepsPrimaryAndRemovesPartialTemporaryFile() {
        val root = temporaryFolder.newFolder()
        val file = File(root, "conversations.json").apply { writeText("last good snapshot") }
        try {
            SafeFileReplace.writeStream(file) { output -> output.write("partial".toByteArray()); throw IOException("synthetic full disk") }
            fail("Expected failure")
        } catch (_: IOException) { }
        assertEquals("last good snapshot", file.readText())
        assertEquals(listOf("conversations.json"), root.listFiles()!!.map { it.name })
    }
    @Test fun largeDamagedSnapshotIsReadOnlyInsteadOfEnteringUnboundedTreeRecovery() = runTest {
        val root = temporaryFolder.newFolder()
        val raw = "not JSON " + "x".repeat(2 * 1024 * 1024)
        val primary = File(root, "conversations.json").apply { writeText(raw) }
        val store = FileConversationStore(root)
        assertTrue(store.loadConversations().isEmpty())
        assertEquals(true, store.lastLoadProblem()?.recoveryLimited)
        try { store.saveConversations(emptyList()); fail("Original must remain protected") } catch (_: IOException) { }
        assertEquals(raw, primary.readText())
    }
    @Test fun streamingLoadStillAcceptsUtf8BomAndRejectsMissingChatList() = runTest {
        val root = temporaryFolder.newFolder()
        val primary = File(root, "conversations.json")
        primary.writeText("\uFEFF{\"schemaVersion\":1,\"conversations\":[]}")
        val store = FileConversationStore(root)
        assertTrue(store.loadConversations().isEmpty())
        assertNull(store.lastLoadProblem())
        primary.writeText("{\"schemaVersion\":1}")
        assertTrue(store.loadConversations().isEmpty())
        assertEquals(true, store.lastLoadProblem()?.unreadable)
    }
}
