package com.hydrogen.ai.backup

import com.hydrogen.ai.data.decode
import com.hydrogen.ai.data.BackupNotice
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.mcp.McpVault
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineBackupTest {
    private class Memory : McpVault {
        var text: String? = null
        var broken = false
        override fun read() = text
        override fun write(text: String) { if (broken) throw IOException("full"); this.text = text }
        override fun clear() { text = null }
    }

    private val folder = FakeFolder()
    private val vault = Memory()
    private var now = 1_000L
    private val latest get() = folder.files[BackupCopy.LATEST.file]
    private val earlier get() = folder.files[BackupCopy.EARLIER.file]

    @After fun close() = folder.close()

    private fun phone(vault: McpVault = this.vault) = OnlineBackup(vault, { now }, rounds = 1_000, scope = CoroutineScope(Dispatchers.Default))
    private fun chat(text: String) = Conversation(text, text, 1, 2, messages = listOf(ChatMessage("m-$text", "m-$text", MessageRole.USER, text, 2)))
    private suspend fun OnlineBackup.connected(secret: String = "correct horse") =
        apply { load(); assertTrue(state.value.note.toString(), connect(folder.url, "ann", "app-pass", secret)) }
    private fun titles(bytes: ByteArray?) =
        (ChatBackupCodec.decode(checkNotNull(bytes).decodeToString()) as ChatBackupCodec.DecodeResult.Success).conversations.map { it.title }

    @Test fun theServerOnlyEverGetsSealedChatsAndNeverThePassword() = runBlocking {
        val backup = phone().connected()
        assertTrue(backup.save(listOf(chat("Secret garden"))))
        assertEquals(OnlineNote.Saved, backup.state.value.note)
        assertEquals(1_000L, backup.state.value.lastAt)
        val stored = latest!!.toString(Charsets.ISO_8859_1)
        assertTrue(stored.startsWith("ORBITBK1"))
        assertFalse("Secret garden" in stored || "correct horse" in stored)
        assertFalse("The typed password must not be kept", "correct horse" in vault.text!!)
        assertNull(earlier)
        assertEquals(listOf("Secret garden"), titles(backup.fetch(BackupCopy.LATEST)))
        assertEquals(setOf("GET", "PUT"), folder.seen.map { it.substringBefore(' ') }.toSet())
    }

    @Test fun theBackupBeforeIsKeptAndCanBeOpened() = runBlocking {
        val backup = phone().connected()
        for (name in listOf("one", "two", "three")) assertTrue(backup.save(listOf(chat(name))))
        assertEquals(listOf("three"), titles(backup.fetch(BackupCopy.LATEST)))
        assertEquals(listOf("two"), titles(backup.fetch(BackupCopy.EARLIER)))
        // After a restart the phone still knows the folder and its own last backup.
        val again = phone().apply { load() }
        assertTrue(again.save(listOf(chat("four"))))
        assertFalse(again.state.value.unknownThere)
    }

    @Test fun aNewPhoneAsksForThePasswordAndNeverReplacesABackupItDidNotMake() = runBlocking {
        phone().connected().save(listOf(chat("From the old phone")))
        val old = latest!!
        val next = phone(Memory()).connected("another password")
        next.save(listOf(chat("new")))
        assertTrue(next.state.value.unknownThere)
        assertArrayEquals(old, latest)
        assertNull(next.fetch(BackupCopy.LATEST))
        assertEquals(BackupCopy.LATEST, next.state.value.asksFor)
        assertNull(next.fetch(BackupCopy.LATEST, "wrong password"))
        assertEquals(OnlineNote.WrongPassword, next.state.value.note)
        assertEquals(BackupCopy.LATEST, next.state.value.asksFor)
        assertEquals(listOf("From the old phone"), titles(next.fetch(BackupCopy.LATEST, "correct horse")))
        assertTrue(next.save(listOf(chat("new")), replace = true))
        assertArrayEquals("The old phone's backup is kept as the earlier one", old, earlier)
    }

    @Test fun anUploadThatBreaksOffNeverPushesOutTheGoodBackup() = runBlocking {
        val backup = phone().connected()
        backup.save(listOf(chat("good")))
        for (cut in listOf(200, 20, 0)) {
            folder.cutLatest = cut
            assertFalse(backup.save(listOf(chat("cut"))))
            assertEquals(OnlineNote.NotVerified, backup.state.value.note)
            assertEquals(listOf("good"), titles(backup.fetch(BackupCopy.EARLIER)))
        }
        assertTrue(backup.save(listOf(chat("next"))))
        assertEquals(listOf("next"), titles(backup.fetch(BackupCopy.LATEST)))
        assertEquals(listOf("good"), titles(backup.fetch(BackupCopy.EARLIER)))
    }

    @Test fun aChangeOnTheServerDuringABackupIsNotOverwritten() = runBlocking {
        val backup = phone().connected()
        backup.save(listOf(chat("mine")))
        val other = "someone else's file".toByteArray()
        folder.beforeWrite = { name -> if (name == BackupCopy.LATEST.file) folder.files[name] = other }
        assertFalse(backup.save(listOf(chat("newer"))))
        assertEquals(OnlineNote.Folder(FolderTrouble.CHANGED), backup.state.value.note)
        assertArrayEquals(other, latest)
    }

    @Test fun eachServerProblemHasItsOwnNote() = runBlocking {
        val backup = phone().apply { load() }
        suspend fun note(address: String = folder.url, password: String = "app-pass"): OnlineNote? {
            assertFalse(backup.connect(address, "ann", password, "correct horse"))
            return backup.state.value.note
        }
        assertEquals(OnlineNote.Address, note("http://example.com/dav"))
        assertEquals(OnlineNote.Address, note("https://ann:pw@example.com/dav"))
        assertEquals(OnlineNote.Address, note("https://example.com/dav?token=1"))
        assertEquals(OnlineNote.Folder(FolderTrouble.SIGN_IN), note(password = "nope"))
        folder.moved = "http://127.0.0.1:1/"
        assertEquals(OnlineNote.Folder(FolderTrouble.MOVED), note())
        folder.moved = null
        assertNull(vault.text)
        backup.connected()
        folder.exists = false
        assertFalse(backup.save(listOf(chat("a"))))
        assertEquals(OnlineNote.Folder(FolderTrouble.NO_FOLDER), backup.state.value.note)
        folder.exists = true
        folder.refuseWrite = 507
        assertFalse(backup.save(listOf(chat("a"))))
        assertEquals(OnlineNote.Folder(FolderTrouble.FULL), backup.state.value.note)
        assertNull(backup.fetch(BackupCopy.EARLIER))
        assertEquals(OnlineNote.NoneYet, backup.state.value.note)
        assertFalse(backup.save(emptyList()))
        assertEquals(OnlineNote.Chats(BackupNotice.NOTHING_TO_SAVE), backup.state.value.note)
        folder.close()
        assertFalse(backup.save(listOf(chat("a"))))
        assertEquals(OnlineNote.Folder(FolderTrouble.UNREACHABLE), backup.state.value.note)
    }

    @Test fun forgettingTheFolderKeepsItsBackups() = runBlocking {
        val backup = phone().connected()
        backup.save(listOf(chat("kept")))
        backup.disconnect()
        assertNull(vault.text)
        assertNull(backup.state.value.address)
        assertEquals(1, folder.files.size)
        vault.broken = true
        assertFalse(backup.connect(folder.url, "ann", "app-pass", "correct horse"))
        assertEquals(OnlineNote.Storage, backup.state.value.note)
        assertNull(backup.state.value.address)
    }

    @Test fun changedOrForeignFilesNeverOpen() {
        val key = SealedBackup.newKey("correct horse", 1_000)
        val sealed = SealedBackup.seal("chats".byteInputStream(), key)
        assertEquals("chats", SealedBackup.open(sealed, SealedBackup.keyFor(sealed, "correct horse"), 100).decodeToString())
        assertFalse("Each seal is new", sealed.contentEquals(SealedBackup.seal("chats".byteInputStream(), key)))
        for (at in listOf(14, 30, sealed.size - 1)) {
            val changed = sealed.copyOf().also { it[at] = (it[at] + 1).toByte() }
            assertThrows(SealedBackup.Locked::class.java) { SealedBackup.open(changed, key, 100) }
        }
        assertThrows(SealedBackup.NotABackup::class.java) { SealedBackup.open(sealed, key, 3) }
        assertThrows(SealedBackup.NotABackup::class.java) { SealedBackup.keyFor("<html>".toByteArray(), "x") }
        // Rounds that would keep the phone busy for hours are refused before any work.
        assertThrows(SealedBackup.NotABackup::class.java) { SealedBackup.keyFor(sealed.copyOf().also { it[8] = 0x7f }, "x") }
        assertThrows(SealedBackup.Newer::class.java) { SealedBackup.keyFor(sealed.copyOf().also { it[7] = '2'.code.toByte() }, "x") }
    }
}
