package com.hydrogen.ai.data

import com.hydrogen.ai.model.Conversation
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationForwardSchemaTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private fun futureFixture() = requireNotNull(javaClass.classLoader?.getResource("upgrade/v0.1-conversations.json"))
        .readText().replace("\"schemaVersion\":1", "\"schemaVersion\":2").replaceFirst("GEMINI_HYDROGEN_RELAY", "FUTURE_ROUTE")
    @Test fun newerSchemaCannotBeReplacedByASalvagedSubsetAfterLoad() = runTest {
        val root = temporaryFolder.newFolder()
        val bytes = futureFixture().toByteArray()
        val primary = File(root, "conversations.json").apply { writeBytes(bytes) }
        val store = FileConversationStore(root)
        val salvaged = store.loadConversations()
        assertEquals(1, salvaged.size)
        assertNotNull(store.lastLoadProblem())
        try { store.saveConversations(salvaged); fail("Downgrade must not rewrite a newer schema") } catch (_: IOException) { }
        assertArrayEquals(bytes, primary.readBytes())
        assertTrue(store.lastLoadProblem()!!.notice.contains("newer version"))
    }
    @Test fun newerSchemaCannotBeReplacedBeforeLoadEither() = runTest {
        val root = temporaryFolder.newFolder()
        val bytes = futureFixture().toByteArray()
        val primary = File(root, "conversations.json").apply { writeBytes(bytes) }
        val store = FileConversationStore(root)
        try { store.saveConversations(listOf(Conversation("new", "New", 1L, 2L))); fail("Must refuse newer schema") } catch (_: IOException) { }
        assertArrayEquals(bytes, primary.readBytes())
    }
    @Test fun aNewerHistoryWithAnUnrecognizedChatListIsNeverReplaced() = runTest {
        for (loadFirst in listOf(false, true)) {
            val root = temporaryFolder.newFolder()
            val bytes = """{"schemaVersion":2,"conversations":{"chat-1":{"title":"旅行笔记"}}}""".toByteArray()
            val primary = File(root, "conversations.json").apply { writeBytes(bytes) }
            val store = FileConversationStore(root)
            if (loadFirst) assertTrue(store.loadConversations().isEmpty())
            try { store.saveConversations(emptyList()); fail("Unknown newer history was replaced") } catch (_: IOException) { }
            assertArrayEquals(bytes, primary.readBytes())
            assertEquals(2, store.lastLoadProblem()?.newerSchemaVersion)
        }
    }

    @Test fun failedExplicitResetKeepsOriginalAndOrdinaryWriteProtection() = runTest {
        val root = temporaryFolder.newFolder()
        val bytes = futureFixture().toByteArray()
        val primary = File(root, "conversations.json").apply { writeBytes(bytes) }
        val store = FileConversationStore(root, replaceFile = { _, _ -> throw IOException("synthetic replace failure") })
        store.loadConversations()
        try { store.resetForPrivacy(emptyList()); fail("Expected reset failure") } catch (_: IOException) { }
        assertArrayEquals(bytes, primary.readBytes())
        assertEquals(2, store.lastLoadProblem()?.newerSchemaVersion)
        try { store.saveConversations(emptyList()); fail("Protection must survive a failed reset") } catch (_: IOException) { }
        assertArrayEquals(bytes, primary.readBytes())
    }
}
