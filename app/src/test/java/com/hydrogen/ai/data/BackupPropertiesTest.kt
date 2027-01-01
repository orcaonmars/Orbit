package com.hydrogen.ai.data

import com.hydrogen.ai.backup.SealedBackup
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import java.io.IOException
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Random chats and damaged backups. The seeds are fixed, so a failure can be run again. */
class BackupPropertiesTest {
    private val words = listOf("Hello", " ", "\n", "\"", "\\", "é", "中文", "🙂", "{\"id\":1}", "</x>", "\u0001", "")

    private fun text(random: Random) = List(random.nextInt(6)) { words[random.nextInt(words.size)] }.joinToString("")

    private fun message(random: Random, id: String, depth: Int): ChatMessage = ChatMessage(
        id = id, correlationId = "c-$id", role = MessageRole.entries[random.nextInt(MessageRole.entries.size)], content = text(random),
        createdAtEpochMs = random.nextInt(1_000_000).toLong(), status = MessageStatus.entries[random.nextInt(MessageStatus.entries.size)],
        attachments = List(random.nextInt(2)) { AttachmentManifestItem("a-$id", "photo $id.jpg", "image/jpeg", 3L, "file:///data/user/0/x/$id.jpg") },
        otherVersions = if (depth > 2) emptyList() else List(random.nextInt(3)) { branch ->
            MessageBranch(List(random.nextInt(3)) { message(random, "$id-$branch-$it", depth + 1) })
        }
    )

    private fun chats(random: Random) = List(1 + random.nextInt(4)) { chat ->
        Conversation(id = "chat$chat", title = "Chat " + text(random), createdAtEpochMs = 1L, updatedAtEpochMs = random.nextInt(1_000).toLong(),
            messages = List(1 + random.nextInt(4)) { message(random, "m$chat-$it", 0) }, systemPrompt = text(random), pinned = random.nextBoolean())
    }

    /** What has to be true of anything a restore accepts, whatever the file said. */
    private fun checkRestored(chats: List<Conversation>) {
        assertEquals(chats.size, chats.map { it.id }.distinct().size)
        for (chat in chats) {
            assertTrue(chat.id.isNotBlank() && chat.title.isNotBlank() && chat.messages.isNotEmpty())
            assertTrue(chat.preferredConnection == null && chat.costCapNanoUsd == null)
            for (message in MessageVersions.everyMessage(chat.messages)) {
                assertTrue(message.attachments.isEmpty() && message.missingFiles.all { it.localUri.isEmpty() })
                assertTrue(message.status !in listOf(MessageStatus.STAGED, MessageStatus.DISPATCHED, MessageStatus.STREAMING))
                assertTrue(message.spend.isEmpty() && !message.hasSideEffectsInProgress)
                assertTrue(message.versionIndex in 0..message.otherVersions.size)
            }
        }
    }

    @Test fun everyBackupOrbitWritesCanBeRestored() {
        val random = Random(12)
        repeat(1_500) { round ->
            val chats = chats(random)
            val file = ChatBackupCodec.prepare(chats, 5L)
            val saved = chats.filter { chat -> chat.messages.any { it.status != MessageStatus.STAGED } }
            if (saved.isEmpty()) return@repeat
            assertTrue("round $round: $file", file is ChatBackupFile.Ready)
            val text = (file as ChatBackupFile.Ready).open().use { it.readBytes().decodeToString() }
            val restored = ChatBackupCodec.decode(text) as ChatBackupCodec.DecodeResult.Success
            checkRestored(restored.conversations)
            assertEquals(saved.map { it.id }, restored.conversations.map { it.id })
            for ((before, after) in saved.zip(restored.conversations)) {
                val kept = before.messages.filter { it.status != MessageStatus.STAGED }
                assertEquals("round $round", kept.map { it.content }, after.messages.map { it.content })
            }
        }
    }

    @Test(timeout = 120_000) fun aDamagedBackupNeverThrowsAndStaysSafe() {
        val random = Random(13)
        val scraps = listOf("\"", ",", ":", "[", "]", "{", "}", "null", "-1", "1e999", "\"STREAMING\"", "\"id\":\"\",", "\\u0000", "[[[[", "true")
        repeat(15_000) { round ->
            val chats = chats(random)
            val file = ChatBackupCodec.prepare(chats, 5L) as? ChatBackupFile.Ready ?: return@repeat
            val text = StringBuilder(file.open().use { it.readBytes().decodeToString() })
            repeat(1 + random.nextInt(4)) {
                val at = random.nextInt(text.length)
                when (random.nextInt(5)) {
                    0 -> text.setCharAt(at, (32 + random.nextInt(95)).toChar())
                    1 -> text.insert(at, scraps[random.nextInt(scraps.size)])
                    2 -> text.delete(at, minOf(text.length, at + 1 + random.nextInt(30)))
                    3 -> text.insert(at, text.substring(at, minOf(text.length, at + random.nextInt(200))))
                    else -> if (random.nextInt(4) == 0) text.setLength(at + 1)
                }
                if (text.isEmpty()) text.append(' ')
            }
            val result = try {
                ChatBackupCodec.decode(text.toString())
            } catch (error: Throwable) {
                throw AssertionError("round $round: $text", error)
            }
            if (result is ChatBackupCodec.DecodeResult.Success) checkRestored(result.conversations)
        }
    }

    @Test(timeout = 60_000) fun aSealedBackupWithAnyChangeStaysShut() {
        val random = Random(14)
        val key = SealedBackup.newKey("correct horse", rounds = 1_000)
        val plain = "the chats".repeat(40).toByteArray()
        val sealed = SealedBackup.seal(plain.inputStream(), key)
        assertArrayEquals(plain, SealedBackup.open(sealed, key, 10_000))
        repeat(sealed.size * 4) {
            val changed = sealed.copyOf(if (random.nextInt(4) == 0) random.nextInt(sealed.size) else sealed.size)
            val at = if (changed.isEmpty()) 0 else random.nextInt(changed.size)
            if (changed.isNotEmpty()) changed[at] = (changed[at] + 1 + random.nextInt(255)).toByte()
            try {
                SealedBackup.fits(changed, key)
                SealedBackup.open(changed, key, 10_000)
            } catch (_: IOException) {
                return@repeat
            }
            throw AssertionError("A backup changed at byte $at opened")
        }
    }
}
