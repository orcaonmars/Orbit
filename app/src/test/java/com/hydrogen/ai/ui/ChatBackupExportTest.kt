package com.hydrogen.ai.ui

import com.hydrogen.ai.data.decode
import com.hydrogen.ai.data.BackupNotice
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatBackupExportTest {
    private val message = ChatMessage("item", "turn", MessageRole.USER, "first", 1L)
    private val chat = Conversation("saved", "Notes", 1L, 2L, messages = listOf(message))
    private var current = ChatUiState(isLoading = false, conversations = listOf(chat))
    private val session = ChatBackupExport({ current }) { 1L }

    @Test fun validationHappensBeforeThePickerAndNeverCreatesAnOversizedDocument() = runTest {
        val large = message.copy(content = "好".repeat(ChatBackupCodec.MAX_CHAT_BYTES / 3 + 1))
        current = current.copy(conversations = listOf(chat.copy(messages = listOf(large))))
        var launches = 0
        val failure = session.begin { launches++ }
        assertEquals(BackupNotice.TOO_LARGE, failure)
        assertEquals(0, launches)
        assertNoWrite()
    }

    @Test fun cancellationChangedHistoryDeletionAndProcessLossNeverOpenTheDestination() = runTest {
        assertNull(session.begin {})
        assertNotNull(session.begin { error("second picker") })
        session.cancel()
        assertNoWrite()
        assertNull(session.begin {})
        current = current.copy(conversations = emptyList())
        assertNoWrite()
        current = current.copy(conversations = listOf(chat))
        assertNull(session.begin {})
        current = current.copy(isDeletingLocalData = true)
        assertNoWrite()
        current = current.copy(isDeletingLocalData = false)
        assertNull(session.begin {})
        assertNoWrite(ChatBackupExport({ current }) { 2L })
    }

    private suspend fun assertNoWrite(request: ChatBackupExport = session) {
        var opened = false
        val result = request.save({ opened = true; null }, { opened = true; null })
        assertFalse(opened)
        assertFalse(result == BackupNotice.SAVED)
    }

    @Test fun verifiedFileRestoresVersionsWithoutPrivatePathsDraftsOrTemporaryChats() = runTest {
        val hidden = message.copy(content = "earlier", attachments = listOf(
            AttachmentManifestItem("img", "folder/original.jpg", "image/jpeg", 2, "content://fixture/private")
        ))
        val staged = message.copy(id = "unsent", status = MessageStatus.STAGED, content = "staged")
        val shown = message.copy(otherVersions = listOf(MessageBranch(listOf(hidden, staged))))
        current = current.copy(
            draftText = "unsaved", conversations = listOf(
                chat.copy(messages = listOf(shown, staged)),
                chat.copy(id = "excluded", temporary = true)
            )
        )
        val out = ByteArrayOutputStream()
        val caller = Thread.currentThread()
        val request = ChatBackupExport({ current }) { check(caller !== Thread.currentThread()); 2L }
        assertNull(request.begin { assertTrue(caller === Thread.currentThread()) })
        assertEquals(BackupNotice.SAVED, request.save(
            { check(caller !== Thread.currentThread()); out },
            { object : ByteArrayInputStream(out.toByteArray()) {
                override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, minOf(3, len))
            } }
        ))
        val text = out.toString("UTF-8")
        for (value in listOf("folder/", "content:", "unsaved", "excluded", "staged")) assertFalse(value in text)
        val restored = ChatBackupCodec.decode(text) as ChatBackupCodec.DecodeResult.Success
        val item = restored.conversations.single().messages.single()
        assertEquals("earlier", item.otherVersions.single().messages.single().content)
        assertNoWrite(request)
    }

    @Test fun failedClosedTruncatedOrDifferentDocumentsNeverReportSuccess() = runTest {
        for (mode in listOf("missing", "truncated", "changed", "extra", "close", "empty-read", "write")) {
            assertNull(session.begin {})
            val out = object : ByteArrayOutputStream() {
                override fun close() { if (mode == "close") throw IOException("fixture") }
            }
            val result = session.save({
                if (mode == "write") throw SecurityException("fixture")
                out
            }, {
                val bytes = out.toByteArray()
                if (bytes.isEmpty()) bytes.inputStream() else when (mode) {
                    "missing" -> null
                    "truncated" -> bytes.copyOf(bytes.size - 1).inputStream()
                    "changed" -> bytes.apply { this[0] = 0 }.inputStream()
                    "extra" -> (bytes + 1.toByte()).inputStream()
                    "empty-read" -> object : ByteArrayInputStream(bytes) {
                        override fun read(b: ByteArray, off: Int, len: Int) = 0
                    }
                    else -> bytes.inputStream()
                }
            })
            assertFalse(mode, result == BackupNotice.SAVED)
            assertTrue(mode, result == BackupNotice.NOT_VERIFIED || result == BackupNotice.NOT_SAVED)
        }
    }

    @Test fun anExistingOrUnreadableDestinationIsNeverTruncated() = runTest {
        for (bytes in listOf("previous backup".toByteArray(), null)) {
            var wrote = false
            assertNull(session.begin {})
            val result = session.save({ wrote = true; ByteArrayOutputStream() }, { bytes?.inputStream() })
            assertFalse(wrote)
            assertFalse(result == BackupNotice.SAVED)
        }
    }

    @Test fun deletionWhileCheckingADestinationCancelsThePendingWrite() = runTest {
        assertNull(session.begin {})
        var wrote = false
        val result = session.save({ wrote = true; ByteArrayOutputStream() }, {
            current = current.copy(isDeletingLocalData = true)
            ByteArray(0).inputStream()
        })
        assertFalse(wrote)
        assertEquals(BackupNotice.CHATS_CHANGED, result)
    }

    @Test fun pickerFailureAndCancellationAllowAnotherExplicitAttempt() = runTest {
        assertNotNull(session.begin { throw IllegalStateException("fixture") })
        assertNoWrite()
        assertNull(session.begin {})
        try {
            session.save({ throw CancellationException() }, { ByteArray(0).inputStream() })
            error("Cancellation was swallowed")
        } catch (_: CancellationException) {
            assertNull(session.begin {})
        }
    }
}
