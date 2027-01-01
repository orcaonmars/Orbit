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
    @Test fun largeFileWithNoChatsInItIsKeptAndSavingGoesOn() = runTest {
        val root = temporaryFolder.newFolder()
        val raw = "not JSON " + "x".repeat(2 * 1024 * 1024)
        val primary = File(root, "conversations.json").apply { writeText(raw) }
        val store = FileConversationStore(root)
        assertTrue(store.loadConversations().isEmpty())
        assertEquals(ChatsLoadProblem(unreadable = true), store.lastLoadProblem())
        assertEquals("Reading alone changes nothing", raw, primary.readText())
        store.saveConversations(emptyList())
        assertEquals(raw, FileConversationStore.keptCopies(root).single().readText())
    }

    @Test fun aFiveMegabyteFileCutAnywhereGivesItsWholeChatsAndTakesNewOnes() = runTest {
        val text = "A long walk along the river, then tea. ".repeat(260)
        val chats = (0 until 500).map { i -> Conversation("c$i", "Chat $i", 1L, 1_000L - i, messages = listOf(
            ChatMessage("m$i", "m$i", MessageRole.USER, "$i \"{[$text", 1L))) }
        val whole = temporaryFolder.newFolder()
        FileConversationStore(whole).saveConversations(chats)
        val bytes = File(whole, "conversations.json").readBytes()
        assertTrue(bytes.size > 5_000_000)
        val seed = System.nanoTime()
        val random = kotlin.random.Random(seed)
        // Where each chat ends, found without the code under test.
        val starts = Regex("\\{\"id\":\"c\\d+\"").findAll(bytes.toString(Charsets.ISO_8859_1)).map { it.range.first }.toList()
        repeat(4) {
            val cut = random.nextInt(starts[2], bytes.size - 2)
            val root = temporaryFolder.newFolder()
            File(root, "conversations.json").writeBytes(bytes.copyOf(cut))
            val store = FileConversationStore(root)
            val loaded = store.loadConversations()
            val label = "seed $seed, cut at $cut"
            val complete = starts.drop(1).count { it - 1 <= cut }.let { if (cut >= bytes.size - 2) 500 else it }
            assertEquals(label, chats.take(complete), loaded)
            assertEquals(label, true, store.lastLoadProblem()?.recoveryLimited)
            assertTrue(label, store.lastLoadProblem()!!.notice.endsWith("Your old chats file was kept. You can export it in Settings."))
            val fresh = chats.first().copy(id = "new", updatedAtEpochMs = 9_999L)
            store.saveConversations(loaded + fresh)
            assertEquals(label, listOf(fresh) + loaded, FileConversationStore(root).loadConversations())
            assertArrayEquals(label, bytes.copyOf(cut), FileConversationStore.keptCopies(root).single().readBytes())
        }
    }

    @Test fun oneBrokenChatInALargeFileCostsOnlyItself() = runTest {
        val root = temporaryFolder.newFolder()
        val good = (0 until 300).map { i -> Conversation("c$i", "Chat $i", 1L, 1_000L - i, messages = listOf(
            ChatMessage("m$i", "m$i", MessageRole.USER, "word ".repeat(2_000), 1L))) }
        FileConversationStore(root).saveConversations(good)
        val file = File(root, "conversations.json")
        file.writeText(file.readText().replace("\"id\":\"c150\"", "\"id\":[150]"))
        val store = FileConversationStore(root)
        assertEquals(good.filterNot { it.id == "c150" }, store.loadConversations())
        assertEquals(ChatsLoadProblem(skippedChats = 1), store.lastLoadProblem())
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
