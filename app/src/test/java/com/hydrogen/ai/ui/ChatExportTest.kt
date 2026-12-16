package com.hydrogen.ai.ui

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import java.io.ByteArrayOutputStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatExportTest {
    private val question = ChatMessage("m", "turn", MessageRole.USER, "Résumé 🌙", 1L)
    private val chat = Conversation("first", "Notes", 1L, 2L, projectId = "p", messages = listOf(
        question, question.copy(role = MessageRole.SYSTEM, content = "private prompt"),
        question.copy(status = MessageStatus.STAGED, content = "private draft")
    ))
    private val other = chat.copy(id = "second", title = "Unrelated", updatedAtEpochMs = 4L, projectId = null)
    private val archived = chat.copy(id = "third", title = "Filed", updatedAtEpochMs = 3L, archived = true)
    private val temporary = chat.copy(id = "fourth", temporary = true, title = "Private")
    private val library = listOf(chat, other, archived, temporary)

    private fun read(request: ChatExport, current: List<Conversation> = library): String {
        val file = ByteArrayOutputStream()
        assertTrue(request.save(current) { file })
        return file.toString("UTF-8")
    }

    @Test fun oneChatOrProjectDoesNotIncludeUnselectedHistory() {
        val first = read(ChatExport.chat(chat))
        assertTrue(first.contains("Résumé 🌙"))
        assertFalse(first.contains("private", ignoreCase = true))
        assertFalse(first.contains("Unrelated"))
        assertFalse(first.contains("Filed"))
        assertEquals(first, read(ChatExport.project(library, "p")))
        assertTrue(ChatExport.chat(temporary).isEmpty)
        assertTrue(ChatExport.project(library, "missing").isEmpty)
        assertTrue(ChatExport.chat(chat.copy(messages = chat.messages.drop(1))).isEmpty)
    }

    @Test fun allSavedChatsWriteNewestFirstWithoutTemporaryChatsOrLaterArrivals() {
        val snapshot = read(ChatExport.history(library), library + chat.copy(id = "another", title = "After tap"))
        assertEquals(ConversationMarkdownExporter.exportAll(library), snapshot)
        assertFalse(snapshot.contains("After tap"))
        assertFalse(snapshot.contains("private", ignoreCase = true))
        assertTrue(snapshot.indexOf("Unrelated") < snapshot.indexOf("Filed"))
        assertTrue(snapshot.indexOf("Filed") < snapshot.indexOf("Notes"))
        assertEquals(2, snapshot.lines().count { it == "---" })
    }

    @Test fun pickerCannotSwitchTargetsAndConsumptionIsOneShot() {
        val session = ChatExportSession()
        assertFalse(session.begin(ChatExport.chat(temporary)))
        assertTrue(session.begin(ChatExport.chat(chat)))
        assertFalse(session.begin(ChatExport.history(library)))
        assertEquals(read(ChatExport.chat(chat)), read(requireNotNull(session.consume())))
        assertNull(session.consume())
        assertTrue(session.begin(ChatExport.history(library)))
        session.consume() // Cancel.
        assertNull(session.consume())
    }

    @Test fun removedOrChangedChatsDoNotEvenOpenTheFile() {
        val request = ChatExport.chat(chat)
        assertFalse(request.save(listOf(other)) { error("Deleted chat") })
        assertFalse(request.save(listOf(chat.copy(messages = emptyList()))) { error("Replaced chat") })
        assertFalse(request.save(listOf(chat.copy(projectId = "other"))) { error("Moved chat") })
        assertFalse(request.save(library) { null })
    }

    @Test(expected = IOException::class) fun storageFailureOnCloseDoesNotReportSuccess() {
        ChatExport.chat(chat).save(library) {
            object : ByteArrayOutputStream() {
                override fun close() { throw IOException("Storage full") }
            }
        }
    }
}
