package com.hydrogen.ai.data

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageVersions
import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationRecoveryContinuityTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    private fun damagedFixture(): ByteArray = requireNotNull(javaClass.classLoader?.getResource("upgrade/v0.1-conversations.json"))
        .readText().replace("\"role\":\"USER\"", "\"role\":\"BROKEN\"").toByteArray()
    private fun copies(root: File) = root.listFiles { f -> f.name.startsWith("conversations.unreadable-") }.orEmpty()

    @Test fun failedCopyNeverMovesPrimaryAwayOrLosesSalvageOnNextLaunch() = runTest {
        val root = temporaryFolder.newFolder()
        val damaged = damagedFixture()
        val primary = File(root, "conversations.json").apply { writeBytes(damaged) }
        var failCopy = true
        val store = FileConversationStore(root, clock = { 10L }, copyFile = { from, to ->
            if (failCopy) throw IOException("Synthetic no space for backup")
            java.nio.file.Files.copy(from, to)
        })
        val loaded = store.loadConversations()
        assertTrue("The fixture must contain salvageable chats", loaded.isNotEmpty())
        assertEquals(true, store.lastLoadProblem()?.preservationFailed)
        assertTrue("Primary must survive copy failure", primary.isFile)
        assertArrayEquals(damaged, primary.readBytes())
        assertTrue(copies(root).isEmpty())
        val restarted = FileConversationStore(root, clock = { 11L }, copyFile = { _, _ -> throw IOException("still full") })
        assertEquals(loaded, restarted.loadConversations())
        assertNotNull(restarted.lastLoadProblem())
        try { store.saveConversations(loaded); fail("Must refuse an unpreserved overwrite") } catch (_: IOException) { }
        assertArrayEquals(damaged, primary.readBytes())
        failCopy = false
        store.saveConversations(loaded)
        assertEquals(loaded, FileConversationStore(root).loadConversations())
        assertArrayEquals(damaged, copies(root).single().readBytes())
    }

    @Test fun repeatedReadOnlyLaunchesReuseAnIdenticalRecoveryCopy() = runTest {
        val root = temporaryFolder.newFolder()
        val damaged = damagedFixture()
        File(root, "conversations.json").writeBytes(damaged)
        var expected: List<Conversation>? = null
        repeat(5) { n ->
            val store = FileConversationStore(root, clock = { n.toLong() })
            val loaded = store.loadConversations()
            assertNotNull(store.lastLoadProblem())
            assertEquals(false, store.lastLoadProblem()?.preservationFailed)
            if (expected == null) expected = loaded else assertEquals(expected, loaded)
        }
        assertEquals("Read-only starts must not duplicate full histories", 1, copies(root).size)
        assertArrayEquals(damaged, copies(root).single().readBytes())
    }

    @Test fun selectedEditedVersionAndHiddenBranchesSurviveFreshStore() = runTest {
        val root = temporaryFolder.newFolder()
        fun msg(id: String, role: MessageRole) = ChatMessage(id, id, role, "text $id", 1L)
        val original = listOf(msg("u0", MessageRole.USER), msg("a0", MessageRole.ASSISTANT), msg("u1", MessageRole.USER), msg("a1", MessageRole.ASSISTANT))
        val second = MessageVersions.addVersion(original, 2, msg("u2", MessageRole.USER)) + msg("a2", MessageRole.ASSISTANT)
        val third = MessageVersions.addVersion(second, 2, msg("u3", MessageRole.USER)) + msg("a3", MessageRole.ASSISTANT)
        val viewed = MessageVersions.switchTo(third, 2, 1)
        val chat = Conversation("versions", "Synthetic versions", 1L, 2L, messages = viewed)
        FileConversationStore(root).saveConversations(listOf(chat))
        val back = FileConversationStore(root).loadConversations().single()
        assertEquals(chat, back)
        assertEquals(1, MessageVersions.position(back.messages[2]))
        assertEquals(8, MessageVersions.everyMessage(back.messages).count())
        repeat(3) { version -> assertEquals(MessageVersions.switchTo(viewed, 2, version), MessageVersions.switchTo(back.messages, 2, version)) }
    }

    @Test fun differentBytesAtBufferBoundaryNeverCountAsAnExistingBackup() = runTest {
        val root = temporaryFolder.newFolder()
        val damaged = "x".repeat(16384) + "a"
        File(root, "conversations.json").writeText(damaged)
        File(root, "conversations.unreadable-1.json").writeText(damaged.dropLast(1) + "b")
        val store = FileConversationStore(root, clock = { 2L }, copyFile = { _, _ -> throw IOException("full") })
        store.loadConversations()
        assertEquals(true, store.lastLoadProblem()?.preservationFailed)
        assertEquals(damaged, File(root, "conversations.json").readText())
    }
}
