package com.hydrogen.ai.data

import java.io.File
import java.io.IOException
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ChatDraftStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    @Test fun normalTextRoundTripsWithoutTrimmingAndEmptySaveRemovesSnapshot() = runTest(dispatcher) {
        val root = folder.newFolder(); val store = FileChatDraftStore(root, dispatcher)
        val drafts = mapOf("a" to StoredChatDraft("  Draft\nUnicode \uD83C\uDF3F\n"))
        store.save(drafts); assertEquals(drafts, FileChatDraftStore(root, dispatcher).load())
        File(root, "orbit_drafts.json.abandoned.tmp").writeText("synthetic")
        store.save(emptyMap()); assertFalse(File(root, "orbit_drafts.json").exists())
        assertFalse(root.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }
    @Test fun failedReplacementKeepsTheLastSnapshotAndRemovesPartialTemp() = runTest(dispatcher) {
        val root = folder.newFolder(); FileChatDraftStore(root, dispatcher).save(mapOf("a" to StoredChatDraft("original")))
        val file = File(root, "orbit_drafts.json"); val before = file.readBytes()
        val failing = FileChatDraftStore(root, dispatcher) { _, _ -> throw IOException("synthetic move failure") }
        try { failing.save(mapOf("a" to StoredChatDraft("replacement"))); fail("Expected replacement failure") } catch (_: IOException) { }
        assertArrayEquals(before, file.readBytes()); assertFalse(root.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }
    @Test fun oversizedWriteDoesNotTruncateTheExistingDraft() = runTest(dispatcher) {
        val root = folder.newFolder(); val store = FileChatDraftStore(root, dispatcher)
        store.save(mapOf("a" to StoredChatDraft("original"))); val before = File(root, "orbit_drafts.json").readBytes()
        try { store.save(mapOf("a" to StoredChatDraft("x".repeat(FileChatDraftStore.MAX_FILE_BYTES.toInt())))); fail("Expected bounded write failure") } catch (_: IOException) { }
        assertArrayEquals(before, File(root, "orbit_drafts.json").readBytes())
        assertFalse(root.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }
    @Test fun malformedOriginalIsPreservedOnceAndPrivacyRemovesEveryCopy() = runTest(dispatcher) {
        val root = folder.newFolder(); val bytes = "SYNTHETIC_DAMAGED_DRAFT".toByteArray()
        File(root, "orbit_drafts.json").writeBytes(bytes)
        repeat(2) { assertTrue(FileChatDraftStore(root, dispatcher).load().isEmpty()) }
        val copies = root.listFiles().orEmpty().filter { it.name.startsWith("orbit_drafts.unreadable-") }
        assertEquals(1, copies.size); assertArrayEquals(bytes, copies.single().readBytes())
        val store = FileChatDraftStore(root, dispatcher); store.save(mapOf("a" to StoredChatDraft("new")))
        store.clearForPrivacy(); assertTrue(root.listFiles().orEmpty().isEmpty())
    }
    @Test fun futureSchemaIsReadOnlyUntilConfirmedPrivacyClear() = runTest(dispatcher) {
        val root = folder.newFolder(); val file = File(root, "orbit_drafts.json")
        val bytes = """{"schemaVersion":2,"drafts":{"a":{"text":"future"}}}""".toByteArray(); file.writeBytes(bytes)
        val store = FileChatDraftStore(root, dispatcher)
        try { store.save(emptyMap()); fail("Future data must not be overwritten before load") } catch (_: IOException) { }
        assertArrayEquals(bytes, file.readBytes()); assertTrue(store.lastLoadNotice().orEmpty().contains("newer"))
        store.clearForPrivacy(); store.save(mapOf("a" to StoredChatDraft("fresh")))
        assertEquals("fresh", store.load()["a"]?.text)
    }
    @Test fun oversizedExistingFileStaysProtectedFromOrdinarySaves() = runTest(dispatcher) {
        val root = folder.newFolder(); val file = File(root, "orbit_drafts.json")
        file.writeBytes(ByteArray(FileChatDraftStore.MAX_FILE_BYTES.toInt() + 1) { 32 })
        val before = file.readBytes(); val store = FileChatDraftStore(root, dispatcher)
        assertTrue(store.load().isEmpty()); assertNotNull(store.lastLoadNotice())
        try { store.save(emptyMap()); fail("Oversized original must stay protected") } catch (_: IOException) { }
        assertArrayEquals(before, file.readBytes()); store.clearForPrivacy(); assertFalse(file.exists())
    }
}
