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
}
