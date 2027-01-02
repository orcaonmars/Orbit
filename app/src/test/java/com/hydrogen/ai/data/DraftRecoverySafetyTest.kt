package com.hydrogen.ai.data

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DraftRecoverySafetyTest {
    @get:Rule val folder = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()
    private val original = mapOf("a" to StoredChatDraft("ORIGINAL_RECOVERABLE_DRAFT"))
    private val replacement = mapOf("a" to StoredChatDraft("NEW_UNSENT_TEXT"))
    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun legacyPartialRecoveryCopyIsRepairedBeforeSavingIsAllowed() = runTest(dispatcher) {
        val root = folder.newFolder(); val bytes = "SYNTHETIC_DAMAGED_DRAFT_KEEP_EVERY_BYTE".toByteArray()
        val primary = File(root, "orbit_drafts.json").apply { writeBytes(bytes) }
        val kept = File(root, "orbit_drafts.unreadable-${hash(bytes)}.json").apply { writeBytes(bytes.copyOf(bytes.size / 2)) }
        val store = FileChatDraftStore(root, dispatcher)
        assertTrue(store.load().isEmpty())
        assertArrayEquals("A partial recovery file must be repaired from the intact primary", bytes, kept.readBytes())
        assertTrue(store.lastLoadNotice().orEmpty().contains("A copy is kept"))
        assertArrayEquals(bytes, primary.readBytes())
        store.save(replacement)
        assertEquals(replacement, FileChatDraftStore(root, dispatcher).load())
        assertArrayEquals(bytes, kept.readBytes())
        assertFalse(root.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }

    @Test fun unexpectedReadFailureNeverPermitsReplacementOrDeletionOnLaterSaves() = runTest(dispatcher) {
        val root = folder.newFolder(); FileChatDraftStore(root, dispatcher).save(original)
        val primary = File(root, "orbit_drafts.json"); val bytes = primary.readBytes()
        val store = FileChatDraftStore(root, dispatcher, beforeRead = { throw IllegalStateException("synthetic unexpected read") })
        runCatching { store.load() }
        val replaced = runCatching { store.save(replacement) }
        assertTrue("Unexpected read failure must keep replacement protected", replaced.exceptionOrNull() is IOException)
        val deleted = runCatching { store.save(emptyMap()) }
        assertTrue("Unexpected read failure must keep deletion protected", deleted.exceptionOrNull() is IOException)
        assertArrayEquals(bytes, primary.readBytes())
        assertEquals(original, FileChatDraftStore(root, dispatcher).load())
    }

    @Test fun implicitReadFailureInFirstSaveCannotBeBypassedBySecondSave() = runTest(dispatcher) {
        val root = folder.newFolder(); FileChatDraftStore(root, dispatcher).save(original)
        val primary = File(root, "orbit_drafts.json"); val bytes = primary.readBytes()
        val store = FileChatDraftStore(root, dispatcher, beforeRead = { throw SecurityException("synthetic unavailable read") })
        assertTrue(runCatching { store.save(replacement) }.isFailure)
        assertTrue("Second save must not overwrite an unclassified original", runCatching { store.save(replacement) }.exceptionOrNull() is IOException)
        assertArrayEquals(bytes, primary.readBytes())
    }

    private suspend fun assertProtected(store: FileChatDraftStore, primary: File, bytes: ByteArray) {
        for (next in listOf(replacement, emptyMap())) {
            assertTrue(runCatching { store.save(next) }.exceptionOrNull() is IOException)
            assertArrayEquals(bytes, primary.readBytes())
        }
        assertFalse(primary.parentFile!!.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }

    @Test fun interruptedCopyLeavesNoFinalOrTemporaryCopyAndRecoversAfterRestart() = runTest(dispatcher) {
        val root = folder.newFolder(); val bytes = "SYNTHETIC_DAMAGED_DRAFT".toByteArray()
        val primary = File(root, "orbit_drafts.json").apply { writeBytes(bytes) }
        val store = FileChatDraftStore(root, dispatcher, recoveryWrite = { source, output ->
            val originalBytes = source.readBytes(); output.write(originalBytes, 0, originalBytes.size / 2)
            throw IOException("synthetic full disk halfway through copy")
        })
        repeat(3) {
            assertTrue(store.load().isEmpty()); assertTrue(store.lastLoadNotice().orEmpty().contains("couldn't preserve"))
            assertProtected(store, primary, bytes)
            assertEquals(listOf("orbit_drafts.json"), root.listFiles().orEmpty().map { it.name })
        }
        val restarted = FileChatDraftStore(root, dispatcher)
        assertTrue(restarted.load().isEmpty()); assertTrue(restarted.lastLoadNotice().orEmpty().contains("A copy is kept"))
        restarted.save(replacement); assertEquals(replacement, restarted.load())
        val copies = root.listFiles().orEmpty().filter { it.name.startsWith("orbit_drafts.unreadable-") }
        assertEquals(1, copies.size); assertArrayEquals(bytes, copies.single().readBytes())
    }

    @Test fun failedRecoveryRenameRetainsPrimaryAndNoTemporaryBytes() = runTest(dispatcher) {
        val root = folder.newFolder(); val bytes = "SYNTHETIC_DAMAGED_DRAFT".toByteArray()
        val primary = File(root, "orbit_drafts.json").apply { writeBytes(bytes) }
        var renames = 0
        val store = FileChatDraftStore(root, dispatcher, recoveryReplace = { _, _ -> renames++; throw IOException("synthetic rename failure") })
        store.load(); assertEquals(1, renames); assertProtected(store, primary, bytes)
        assertEquals(1, root.listFiles().orEmpty().size)
        val restarted = FileChatDraftStore(root, dispatcher); restarted.load(); restarted.save(replacement)
        assertEquals(replacement, restarted.load())
    }

    @Test fun corruptCopyIsRejectedBeforeRenameAndNeverAuthorizesSaving() = runTest(dispatcher) {
        val root = folder.newFolder(); val bytes = "SYNTHETIC_DAMAGED_DRAFT".toByteArray()
        val primary = File(root, "orbit_drafts.json").apply { writeBytes(bytes) }; var renames = 0
        val store = FileChatDraftStore(root, dispatcher,
            recoveryWrite = { source, output -> output.write(source.readBytes().apply { this[0] = (this[0].toInt() xor 1).toByte() }) },
            recoveryReplace = { _, _ -> renames++ })
        store.load(); assertEquals(0, renames); assertProtected(store, primary, bytes)
        assertEquals(1, root.listFiles().orEmpty().size)
    }

    @Test fun staleRecoveryTemporaryIsSweptAndPrivacyClearsVerifiedCopy() = runTest(dispatcher) {
        val root = folder.newFolder(); val bytes = "SYNTHETIC_DAMAGED_DRAFT".toByteArray()
        File(root, "orbit_drafts.json").writeBytes(bytes)
        val stale = File(root, "orbit_drafts.unreadable-${hash(bytes)}.json.crashed.tmp").apply { writeBytes(bytes.copyOf(4)) }
        val store = FileChatDraftStore(root, dispatcher); store.load()
        assertFalse(stale.exists()); assertEquals(2, root.listFiles().orEmpty().size)
        val kept = root.listFiles().orEmpty().single { it.name.startsWith("orbit_drafts.unreadable-") }
        assertArrayEquals(bytes, kept.readBytes())
        store.clearForPrivacy(); assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test fun everyUnexpectedExceptionProtectsReadableDataAndExplicitReloadCanRetry() = runTest(dispatcher) {
        for (failure in listOf(IllegalArgumentException("synthetic invariant"), IllegalStateException("synthetic state"), RuntimeException("synthetic reader"), SecurityException("synthetic access"), IOException("synthetic IO"))) {
            val root = folder.newFolder(); FileChatDraftStore(root, dispatcher).save(original)
            val primary = File(root, "orbit_drafts.json"); val bytes = primary.readBytes(); var blocked = true
            val store = FileChatDraftStore(root, dispatcher, beforeRead = { if (blocked) throw failure })
            assertTrue(store.load().isEmpty()); assertTrue(store.lastLoadNotice().orEmpty().contains("original is unchanged", ignoreCase = true))
            assertProtected(store, primary, bytes)
            assertEquals(1, root.listFiles().orEmpty().size)
            blocked = false; assertEquals(original, store.load()); assertNull(store.lastLoadNotice())
            store.save(replacement); assertEquals(replacement, store.load())
        }
    }

    @Test fun fatalReaderAndRecoveryErrorsCannotUnlockLaterSaves() = runTest(dispatcher) {
        val root = folder.newFolder(); FileChatDraftStore(root, dispatcher).save(original)
        val primary = File(root, "orbit_drafts.json"); val bytes = primary.readBytes()
        val reader = FileChatDraftStore(root, dispatcher, beforeRead = { throw AssertionError("synthetic fatal read") })
        assertTrue(runCatching { reader.load() }.exceptionOrNull() is AssertionError)
        assertProtected(reader, primary, bytes)
        val damagedRoot = folder.newFolder(); val damaged = File(damagedRoot, "orbit_drafts.json").apply { writeText("SYNTHETIC_DAMAGED_DRAFT") }
        val damagedBytes = damaged.readBytes()
        for (failure in listOf(OutOfMemoryError("synthetic memory failure"), AssertionError("synthetic copy failure"))) {
            val store = FileChatDraftStore(damagedRoot, dispatcher, recoveryWrite = { _, output -> output.write(1); throw failure })
            val result = runCatching { store.load() }
            if (failure is AssertionError) { assertTrue(result.exceptionOrNull() is AssertionError); assertEquals(failure.message, result.exceptionOrNull()?.message) } else assertTrue(result.isSuccess)
            assertProtected(store, damaged, damagedBytes)
            assertEquals(1, damagedRoot.listFiles().orEmpty().size)
        }
    }

    @Test fun durableWriteAllowsWriterCloseAndFailureKeepsPreviousBytes() {
        val file = folder.newFile("durable-copy.json"); file.writeText("previous")
        SafeFileReplace.writeStream(file, durable = true) { output -> output.writer().use { it.write("verified durable copy") } }
        assertEquals("verified durable copy", file.readText())
        val result = runCatching { SafeFileReplace.writeStream(file, durable = true) { it.write(1); throw IOException("synthetic failed copy") } }
        assertTrue(result.exceptionOrNull() is IOException); assertEquals("verified durable copy", file.readText())
        assertFalse(file.parentFile!!.listFiles().orEmpty().any { it.name.endsWith(".tmp") })
    }

    @Test fun indeterminateExistenceCannotAuthorizeAnUnclassifiedReplacement() = runTest(dispatcher) {
        val root = folder.newFolder(); FileChatDraftStore(root, dispatcher).save(original)
        val primary = File(root, "orbit_drafts.json"); val bytes = primary.readBytes()
        var uncertain = true
        val store = FileChatDraftStore(root, dispatcher, probePresence = { if (uncertain) null else true })
        assertTrue(store.load().isEmpty())
        assertTrue("Unknown existence must block saving", runCatching { store.save(replacement) }.exceptionOrNull() is IOException)
        assertProtected(store, primary, bytes)
        assertTrue(store.lastLoadNotice().orEmpty().contains("couldn't check"))
        uncertain = false; assertEquals(original, store.load()); store.save(replacement)
        assertEquals(replacement, store.load())
    }
    @Test fun changedFutureSchemaShapesStayReadOnlyWithoutQuarantiningOrDeletingOriginal() = runTest(dispatcher) {
        for (body in listOf(
            """{"schemaVersion":2,"renamedDrafts":[{"chat":"a","body":"FUTURE_TEXT"}]}""",
            """{"drafts":["FUTURE_TEXT"],"schemaVersion":2}""",
            """{"schemaVersion":3,"drafts":{"a":{"text":{"future":"FUTURE_TEXT"}}}}"""
        )) {
            val root = folder.newFolder(); val primary = File(root, "orbit_drafts.json").apply { writeText(body) }
            val bytes = primary.readBytes(); val store = FileChatDraftStore(root, dispatcher)
            assertTrue(store.load().isEmpty())
            assertTrue("Changed newer schema must stay read-only", runCatching { store.save(replacement) }.exceptionOrNull() is IOException)
            assertProtected(store, primary, bytes)
            assertTrue(store.lastLoadNotice().orEmpty().contains("newer Pagoda"))
            assertEquals(1, root.listFiles().orEmpty().size)
        }
    }

    @Test fun ioFailureInsideTheDecodeStreamProtectsReadableOriginalWithoutQuarantine() = runTest(dispatcher) {
        val root = folder.newFolder(); FileChatDraftStore(root, dispatcher).save(original)
        val primary = File(root, "orbit_drafts.json"); val bytes = primary.readBytes()
        val store = FileChatDraftStore(root, dispatcher, openDraftInput = { source ->
            object : java.io.FilterInputStream(source.inputStream()) {
                private var delivered = 0
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (delivered >= 24) throw IOException("synthetic mid-decode IO failure")
                    val count = super.read(buffer, offset, minOf(length, 24 - delivered))
                    if (count > 0) delivered += count
                    return count
                }
                override fun read(): Int {
                    if (delivered >= 24) throw IOException("synthetic mid-decode IO failure")
                    val value = super.read(); if (value >= 0) delivered++; return value
                }
            }
        })
        assertTrue(store.load().isEmpty()); assertTrue(store.lastLoadNotice().orEmpty().contains("couldn't read"))
        assertProtected(store, primary, bytes); assertEquals(1, root.listFiles().orEmpty().size)
        assertEquals(original, FileChatDraftStore(root, dispatcher).load())
    }
}
