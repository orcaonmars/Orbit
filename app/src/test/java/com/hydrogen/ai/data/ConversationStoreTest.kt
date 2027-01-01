package com.hydrogen.ai.data

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun conversation(id: String, updated: Long): Conversation =
        Conversation(
            id = id,
            title = "Thread $id",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = updated,
            messages = listOf(
                ChatMessage(
                    id = "message-$id",
                    correlationId = "request-$id",
                    role = MessageRole.USER,
                    content = "Hello $id",
                    createdAtEpochMs = updated
                )
            )
        )

    @Test fun emptyStoreStartsWithNoConversations() = runTest {
        val store = FileConversationStore(temporaryFolder.newFolder())
        assertTrue(store.loadConversations().isEmpty())
    }

    @Test fun savedMessagesSurviveStoreRecreationAndRemainSorted() = runTest {
        val root = temporaryFolder.newFolder()
        val original = FileConversationStore(root)
        original.saveConversations(listOf(conversation("old", 10L), conversation("new", 50L)))
        val restored = FileConversationStore(root).loadConversations()
        assertEquals(listOf("new", "old"), restored.map { it.id })
        assertEquals("Hello new", restored.first().messages.single().content)
        assertTrue(java.io.File(root, "conversations.json").exists())
    }

    private fun keptCopies(root: java.io.File): List<java.io.File> =
        root.listFiles { f -> f.name.startsWith("conversations.unreadable-") }.orEmpty().toList()

    @Test fun fileFromOrbit01LoadsNewestFirstAndSurvivesASave() = runTest {
        val root = temporaryFolder.newFolder()
        val v01 = requireNotNull(javaClass.classLoader?.getResource("upgrade/v0.1-conversations.json")).readBytes()
        java.io.File(root, "conversations.json").writeBytes(v01)

        val store = FileConversationStore(root)
        val loaded = store.loadConversations()
        assertEquals(listOf("Explain photosynthesis simply", "Plan a weekend in Lisbon with a table"), loaded.map { it.title })
        assertNull(store.lastLoadProblem())
        assertTrue(keptCopies(root).isEmpty())

        store.saveConversations(loaded)
        assertEquals(loaded, FileConversationStore(root).loadConversations())
    }

    @Test fun damagedFileIsKeptByteForByteAndReportedWithoutThrowing() = runTest {
        val root = temporaryFolder.newFolder()
        val garbage = "{\"schemaVersion\":1,\"conversations\":[{\"id\":\"x\",\"ti".toByteArray()
        java.io.File(root, "conversations.json").writeBytes(garbage)

        val store = FileConversationStore(root, clock = { 1234L })
        assertTrue(store.loadConversations().isEmpty())
        assertEquals(ChatsLoadProblem(unreadable = true), store.lastLoadProblem())
        val kept = keptCopies(root).single()
        assertEquals("conversations.unreadable-1234.json", kept.name)
        assertTrue(garbage.contentEquals(kept.readBytes()))

        // Saving a clean list afterwards leaves the kept copy alone, and the next load has nothing to report.
        store.saveConversations(listOf(conversation("fresh", 5L)))
        assertEquals(listOf("fresh"), store.loadConversations().map { it.id })
        assertNull(store.lastLoadProblem())
        assertEquals(1, keptCopies(root).size)
    }

    @Test fun failedPreservationRefusesOverwriteThenRetriesWithoutLosingOriginal() = runTest {
        val root = temporaryFolder.newFolder()
        val damaged = "not readable json".toByteArray()
        val existing = "another backup".toByteArray()
        val primary = java.io.File(root, "conversations.json").apply { writeBytes(damaged) }
        val backup = java.io.File(root, "conversations.unreadable-1234.json").apply { writeBytes(existing) }
        var now = 1234L
        val store = FileConversationStore(root, clock = { now })
        assertTrue(store.loadConversations().isEmpty())
        assertEquals(ChatsLoadProblem(unreadable = true, preservationFailed = true), store.lastLoadProblem())
        assertTrue(store.lastLoadProblem()!!.notice.contains("still on this phone"))
        var blocked = false
        try { store.saveConversations(listOf(conversation("new", 5L))) }
        catch (_: java.io.IOException) { blocked = true }
        assertTrue(blocked)
        assertTrue(damaged.contentEquals(primary.readBytes()))
        assertTrue(existing.contentEquals(backup.readBytes()))

        // No restart required once preservation is possible.
        now = 1235L
        store.saveConversations(listOf(conversation("new", 5L)))
        assertTrue(existing.contentEquals(backup.readBytes()))
        assertTrue(damaged.contentEquals(java.io.File(root, "conversations.unreadable-1235.json").readBytes()))
        assertEquals(false, store.lastLoadProblem()?.preservationFailed)
        assertEquals(listOf("new"), FileConversationStore(root).loadConversations().map { it.id })
    }

    @Test fun saveBeforeLoadPreservesDamagedPrimaryBeforeOverwriting() = runTest {
        val root = temporaryFolder.newFolder()
        val damaged = "{\"schemaVersion\":1,\"conversations\":[{\"id\":\"broken\"".toByteArray()
        java.io.File(root, "conversations.json").writeBytes(damaged)

        val store = FileConversationStore(root, clock = { 2000L })
        store.saveConversations(listOf(conversation("fresh", 5L)))

        val kept = keptCopies(root).single()
        assertEquals("conversations.unreadable-2000.json", kept.name)
        assertTrue(damaged.contentEquals(kept.readBytes()))
        assertEquals(listOf("fresh"), FileConversationStore(root).loadConversations().map { it.id })
    }

    @Test fun saveBeforeLoadRefusesOverwriteWhenPreservationFails() = runTest {
        val root = temporaryFolder.newFolder()
        val damaged = "not readable json".toByteArray()
        val existing = "another backup".toByteArray()
        val primary = java.io.File(root, "conversations.json").apply { writeBytes(damaged) }
        val backup = java.io.File(root, "conversations.unreadable-2000.json").apply { writeBytes(existing) }
        var now = 2000L
        val store = FileConversationStore(root, clock = { now })

        var blocked = false
        try {
            store.saveConversations(listOf(conversation("new", 5L)))
        } catch (_: java.io.IOException) {
            blocked = true
        }
        assertTrue(blocked)
        assertTrue(damaged.contentEquals(primary.readBytes()))
        assertTrue(existing.contentEquals(backup.readBytes()))

        now = 2001L
        store.saveConversations(listOf(conversation("new", 5L)))
        assertTrue(damaged.contentEquals(java.io.File(root, "conversations.unreadable-2001.json").readBytes()))
        assertEquals(listOf("new"), FileConversationStore(root).loadConversations().map { it.id })
    }

    @Test fun deleteKeptCopiesRemovesOnlyTheCopies() = runTest {
        val root = temporaryFolder.newFolder()
        java.io.File(root, "conversations.json").writeText("not json")
        var now = 1L
        val store = FileConversationStore(root, clock = { now++ })
        store.loadConversations()
        java.io.File(root, "conversations.json").writeText("different damaged bytes")
        store.loadConversations()
        assertEquals(2, keptCopies(root).size)

        store.saveConversations(listOf(conversation("keep", 9L)))
        val stale = java.io.File(root, "conversations.json.test.tmp").apply { writeText("sensitive stale data") }
        store.deleteKeptCopies()
        assertTrue(!stale.exists())
        assertTrue(keptCopies(root).isEmpty())
        assertEquals(listOf("keep"), store.loadConversations().map { it.id })
    }

    @Test fun replacingConversationsDoesNotLeaveStaleTempFile() = runTest {
        val root = temporaryFolder.newFolder()
        val store = FileConversationStore(root)
        store.saveConversations(listOf(conversation("original", 10L)))
        store.saveConversations(listOf(conversation("replacement", 20L)))
        assertEquals(listOf("replacement"), store.loadConversations().map { it.id })
        assertTrue(!java.io.File(root, "conversations.json.tmp").exists())
    }

    @Test fun firstSaveCreatesMissingStorageDirectory() = runTest {
        val root = java.io.File(temporaryFolder.newFolder(), "files/chats")
        val store = FileConversationStore(root)
        assertTrue(store.loadConversations().isEmpty())
        assertNull(store.lastLoadProblem())
        assertTrue(!root.exists())

        FileConversationStore(root).saveConversations(listOf(conversation("first", 7L)))

        assertEquals(listOf("conversations.json"), root.list().orEmpty().toList())
        assertEquals(listOf("first"), FileConversationStore(root).loadConversations().map { it.id })
    }
}

class ConversationStoreSaveFailureTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun conv(id: String) = Conversation(
        id = id, title = "T $id", createdAtEpochMs = 1L, updatedAtEpochMs = 5L,
        messages = listOf(
            ChatMessage(
                id = "m-$id", correlationId = "r-$id", role = MessageRole.USER,
                content = "Hello $id", createdAtEpochMs = 5L
            )
        )
    )

    @Test fun failedMoveKeepsPreviousFileAndLeavesNoTempFile() = runTest {
        val root = temporaryFolder.newFolder()
        FileConversationStore(root).saveConversations(listOf(conv("good")))
        val failing = FileConversationStore(root, replaceFile = { _, _ -> throw java.io.IOException("disk full") })
        var thrown = false
        try {
            failing.saveConversations(listOf(conv("new")))
        } catch (_: java.io.IOException) {
            thrown = true
        }
        assertTrue(thrown)
        assertEquals(listOf("good"), FileConversationStore(root).loadConversations().map { it.id })
        assertEquals(listOf("conversations.json"), root.list().orEmpty().toList())
    }
}
