package com.hydrogen.ai.data

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AttachmentSweepTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 1_800_000_000_000L
    private val old = now - LocalAttachmentStorage.STRAY_AGE_MS

    private inner class Phone {
        val root: File = folder.newFolder()
        val photos = File(root, "hydrogen_attachments").apply { mkdirs() }
        val chats = File(root, FileConversationStore.FOLDER)
        val storage = LocalAttachmentStorage(photos)

        fun photo(name: String = "cat.png", at: Long = old): AttachmentManifestItem {
            val id = UUID.randomUUID().toString()
            val file = File(photos, "${id}_$name").apply { writeText(name); setLastModified(at) }
            return AttachmentManifestItem(id, name, "image/png", 3, file.toURI().toString())
        }
        suspend fun save(vararg chats: Conversation) = FileConversationStore(this.chats).saveConversations(chats.toList())
        fun sweep(inUse: () -> Collection<AttachmentManifestItem>? = { emptyList() }) = storage.sweepStray(now, inUse)
        fun has(item: AttachmentManifestItem) = resolveLocalAttachmentFile(item.localUri) != null
    }

    private fun message(id: String, vararg photos: AttachmentManifestItem) =
        ChatMessage(id, id, MessageRole.USER, id, 1L, attachments = photos.toList())
    private fun chat(vararg messages: ChatMessage) = Conversation("chat", "Chat", 1L, 2L, messages = messages.toList())

    @Test fun aStrayPhotoGoesAndEveryPhotoInSavedFilesOrInUseStays() = runTest {
        val phone = Phone()
        val stray = phone.photo()
        val shown = phone.photo()
        val hidden = phone.photo()
        val draft = phone.photo()
        val unsent = phone.photo()
        val edited = phone.photo()
        val onlyInMemory = phone.photo()
        phone.save(chat(message("a", shown).copy(otherVersions = listOf(MessageBranch(listOf(message("b", hidden)))))))
        FileChatDraftStore(phone.root).save(mapOf("gone" to StoredChatDraft("", listOf(draft),
            listOf(PendingDraftMessage("p", "", listOf(unsent))), listOf(StoredEdit("e", "", listOf(edited))))))
        assertEquals(1, phone.sweep { listOf(onlyInMemory) })
        assertFalse(phone.has(stray))
        listOf(shown, hidden, draft, unsent, edited, onlyInMemory).forEach { assertTrue(phone.has(it)) }
    }

    @Test fun aPhotoInAFieldThisVersionDoesNotKnowStays() = runTest {
        val phone = Phone()
        val newer = phone.photo()
        phone.save(chat(message("a")))
        val file = File(phone.chats, "conversations.json")
        file.writeText(file.readText().replaceFirst("\"id\":\"chat\"", "\"id\":\"chat\",\"board\":{\"pin\":\"${newer.id}\"}"))
        assertEquals(1, FileConversationStore(phone.chats).loadConversations().size)
        assertEquals(0, phone.sweep())
        assertTrue(phone.has(newer))
    }

    @Test fun nothingGoesWhenTheChatsAreMissingOrAnUnreadableFileIsKept() = runTest {
        val missing = Phone()
        val first = missing.photo()
        assertEquals(0, missing.sweep())
        assertTrue(missing.has(first))

        for (kept in listOf("hydrogen_chats/conversations.unreadable-5.json", "orbit_drafts.unreadable-abc.json")) {
            val phone = Phone()
            val photo = phone.photo()
            phone.save(chat(message("a")))
            File(phone.root, kept).writeText("{")
            assertEquals(kept, 0, phone.sweep())
            assertTrue(kept, phone.has(photo))
        }
    }

    @Test fun nothingGoesWhenTheScreenCannotSayOrChangesItsMind() = runTest {
        val unsure = Phone()
        val photo = unsure.photo()
        unsure.save(chat(message("a")))
        assertEquals(0, unsure.sweep { null })
        assertTrue(unsure.has(photo))

        val late = Phone()
        val added = late.photo()
        late.save(chat(message("a")))
        var asked = 0
        assertEquals(0, late.sweep { if (asked++ == 0) emptyList() else listOf(added) })
        assertEquals(2, asked)
        assertTrue(late.has(added))
    }

    @Test fun onlyOldFilesThatOrbitNamedAreLookedAt() = runTest {
        val phone = Phone()
        phone.save(chat(message("a")))
        val recent = phone.photo(at = old + 1_000)
        val future = phone.photo(at = now + 86_400_000)
        val others = listOf("notes.txt", ".orbit_import_x.tmp", "1234_cat.png").map { File(phone.photos, it).apply { writeText("x"); setLastModified(old) } }
        val inside = File(phone.photos, "${UUID.randomUUID()}_folder").apply { mkdirs(); setLastModified(old) }
        assertEquals(0, phone.sweep())
        assertTrue(phone.has(recent) && phone.has(future) && inside.isDirectory && others.all { it.isFile })
    }

    @Test fun aLinkIsNeverFollowed() = runTest {
        val phone = Phone()
        phone.save(chat(message("a")))
        val target = folder.newFile().apply { writeText("mine"); setLastModified(old) }
        val link = File(phone.photos, "${UUID.randomUUID()}_link.png")
        try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
        } catch (_: IOException) {
            org.junit.Assume.assumeTrue("This computer doesn't allow links", false)
        }
        assertEquals(0, phone.sweep())
        assertTrue(target.isFile)
    }

    @Test fun onlyTheFirstStartOfARunLooks() = runTest {
        val phone = Phone()
        phone.save(chat(message("a")))
        assertEquals(0, phone.sweep())
        val temporaryChat = phone.photo()
        assertEquals(0, LocalAttachmentStorage(phone.photos).sweepStray(now) { emptyList() })
        assertTrue(phone.has(temporaryChat))
    }
}
