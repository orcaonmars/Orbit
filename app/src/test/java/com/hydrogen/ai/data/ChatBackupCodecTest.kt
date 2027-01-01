package com.hydrogen.ai.data

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PhotoCoverage
import java.io.ByteArrayInputStream
import java.io.IOException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exact portable file as text. */
internal fun ChatBackupCodec.encode(conversations: List<Conversation>, nowEpochMs: Long): String {
    val prepared = prepare(conversations, nowEpochMs) as ChatBackupFile.Ready
    return prepared.open().use { it.readBytes() }.decodeToString(throwOnInvalidSequence = true)
}

internal fun ChatBackupCodec.decode(text: String): ChatBackupCodec.DecodeResult = decode(text.byteInputStream())
internal fun ConversationFileCodec.decode(text: String, json: Json): ConversationFileCodec.Decoded = decode(text.byteInputStream(), json)

class ChatBackupCodecTest {
    private val tooLarge = ChatBackupCodec.DecodeResult.Failure("The file is too large to import.")
    private val emptyEnvelope get() = listOf(conversation("a", 5L, message("1")))

    private class Spaces(private var left: Long) : java.io.InputStream() {
        override fun read(): Int = if (left-- > 0) ' '.code else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = minOf(len.toLong(), left).toInt()
            b.fill(' '.code.toByte(), off, off + n)
            left -= n
            return n
        }
    }

    @Test
    fun theFileIsExactlyWhatEveryOlderVersionWrote() {
        val chats = listOf(conversation("a", 5L, message("1")), conversation("b", 6L, message("2").copy(content = "“中🚀\n\\")))
        val older = Json { encodeDefaults = true }.encodeToString(ChatBackup.serializer(), ChatBackup(exportedAtEpochMs = 42L, conversations = chats))
        assertEquals(older, ChatBackupCodec.encode(chats, 42L))
    }

    @Test
    fun aFortyMegabyteHistoryBacksUpAndRestores() {
        val text = "The lake was quiet and the light stayed long after supper. ".repeat(1_700)
        val chats = (0 until 400).map { i -> conversation("c$i", i + 1L, message("$i").copy(content = "$i $text")) }
        assertTrue(chats.sumOf { it.messages.single().content.length } > 40_000_000)
        val file = ChatBackupCodec.prepare(chats, 42L) as ChatBackupFile.Ready
        val written = java.io.ByteArrayOutputStream()
        assertTrue(file.writeVerified({ written }, { written.toByteArray().inputStream() }))
        assertTrue(written.size() > 40_000_000)
        val restored = ChatBackupCodec.decode(written.toByteArray().inputStream()) as ChatBackupCodec.DecodeResult.Success
        assertEquals(chats.map { it.id to it.messages.single().content.length }, restored.conversations.map { it.id to it.messages.single().content.length })
        assertEquals(0, restored.damagedChats)
    }

    private fun message(id: String, status: MessageStatus = MessageStatus.COMPLETED, withAttachment: Boolean = false) =
        ChatMessage(
            id = id,
            correlationId = "c-$id",
            role = MessageRole.USER,
            content = "text $id",
            createdAtEpochMs = 1L,
            status = status,
            hasSideEffectsInProgress = status == MessageStatus.STREAMING,
            attachments = if (withAttachment) {
                listOf(
                    AttachmentManifestItem(
                        id = "a-$id",
                        displayName = "photo.jpg",
                        mimeType = "image/jpeg",
                        sizeBytes = 3L,
                        localUri = "file:///data/user/0/com.hydrogen.ai/files/hydrogen_attachments/photo.jpg"
                    )
                )
            } else {
                emptyList()
            }
        )

    private fun conversation(id: String, updated: Long, vararg messages: ChatMessage) = Conversation(
        id = id,
        title = "Chat $id",
        createdAtEpochMs = 1L,
        updatedAtEpochMs = updated,
        messages = messages.toList()
    )

    @Test
    fun roundTripStripsLocalPathsSanitizesInFlightStateAndSkipsEmptyChats() {
        val source = listOf(
            conversation(
                "a", 5L,
                message("1", withAttachment = true),
                message("2", status = MessageStatus.STREAMING),
                message("3", status = MessageStatus.STAGED)
            ),
            conversation("empty", 9L)
        )

        val encoded = ChatBackupCodec.encode(source, nowEpochMs = 42L)
        assertFalse(encoded.contains("file://"))
        assertTrue(encoded.contains("\"format\":\"hydrogen-chat-backup\""))

        val decoded = ChatBackupCodec.decode(encoded) as ChatBackupCodec.DecodeResult.Success
        assertEquals(listOf("a"), decoded.conversations.map { it.id })
        val messages = decoded.conversations.single().messages
        assertEquals(listOf("1", "2"), messages.map { it.id })
        assertTrue(messages.all { it.attachments.isEmpty() && !it.hasSideEffectsInProgress })
        assertEquals(MessageStatus.CANCELLED, messages[1].status)
    }

    @Test fun restoredFilesKeepOnlyTheirNamesAndAreNeverAttachments() {
        val asked = message("1", withAttachment = true)
        val edited = com.hydrogen.ai.model.MessageVersions.addVersion(listOf(asked), 0, message("2"))
        val backup = ChatBackupCodec.encode(listOf(conversation("a", 5, *edited.toTypedArray())), 42)
        assertFalse("The backup format is unchanged", backup.contains("missingFiles"))

        val chat = (ChatBackupCodec.decode(backup) as ChatBackupCodec.DecodeResult.Success).conversations.single()
        val old = chat.messages.single().otherVersions.single().messages.single()
        assertTrue(old.attachments.isEmpty())
        assertEquals("photo.jpg", old.missingFiles.single().displayName)
        assertEquals("", old.missingFiles.single().localUri)

        val restored = chat.copy(messages = listOf(old))
        assertEquals(listOf(restored), com.hydrogen.ai.model.ConversationListTools.filter(listOf(restored), "photo.jpg"))
        assertTrue(com.hydrogen.ai.model.ConversationMarkdownExporter.export(restored).contains("photo.jpg"))
        val sent = com.hydrogen.ai.network.PreflightValidator.assess(restored.messages, com.hydrogen.ai.model.RelayConfig())
        assertTrue(sent.includedImages.isEmpty())
        assertTrue(sent.dispatchMessages.none { it.content.contains("photo.jpg") || it.attachments.isNotEmpty() })

        val again = ChatBackupCodec.encode(listOf(restored), 43)
        assertFalse(again.contains("missingFiles"))
        val second = ChatBackupCodec.decode(again) as ChatBackupCodec.DecodeResult.Success
        assertEquals(listOf(restored), second.conversations)
        assertEquals(mapOf("a" to 1), second.files)
    }

    @Test fun aCraftedMissingFileCannotCarryAPath() {
        val crafted = message("1").copy(missingFiles = listOf(
            AttachmentManifestItem("x", "../../secret.txt", "text/plain", -1L, "file:///data/secret.txt")))
        val text = kotlinx.serialization.json.Json { encodeDefaults = true }
            .encodeToString(ChatBackup.serializer(), ChatBackup(conversations = listOf(conversation("a", 5, crafted))))
        val file = (ChatBackupCodec.decode(text) as ChatBackupCodec.DecodeResult.Success)
            .conversations.single().messages.single().missingFiles.single()
        assertEquals("secret.txt", file.displayName)
        assertEquals("", file.localUri)
    }

    @Test fun restoreCannotOfferPhotoRetriesWithoutTheOriginals() {
        val answer = message("2").copy(role = MessageRole.ASSISTANT, photoCoverage = PhotoCoverage(listOf(1), emptyList()))
        val backup = ChatBackupCodec.encode(listOf(conversation("a", 5, message("1", withAttachment = true), answer)), 42)
        assertFalse(backup.contains("photoCoverage"))
        val older = backup.replace("\"text 2\"", "\"text 2\",\"photoCoverage\":{\"missing\":[1],\"overviewOnly\":[]}")
        assertTrue(older.contains("photoCoverage"))
        val restored = ChatBackupCodec.decode(older) as ChatBackupCodec.DecodeResult.Success
        assertNull(restored.conversations.single().messages.last().photoCoverage)
    }

    private fun open(text: String) = ChatBackupCodec.decode(text) as ChatBackupCodec.DecodeResult.Success

    @Test
    fun oneDamagedChatCostsNeitherTheOthersNorItsOwnReadableMessages() {
        val good = ChatBackupCodec.encode(listOf(
            conversation("a", 5L, message("1")), conversation("b", 6L, message("2"), message("3"))
        ), 42L)
        val oneMessage = open(good.replace("\"text 3\"", "[]"))
        assertEquals(listOf("a", "b"), oneMessage.conversations.map { it.id })
        assertEquals(listOf("2"), oneMessage.conversations.last().messages.map { it.id })
        assertEquals(1, oneMessage.damagedMessages)
        val wholeChat = open(good.replace("\"id\":\"b\"", "\"id\":[]"))
        assertEquals(listOf("a"), wholeChat.conversations.map { it.id })
        assertEquals(1, wholeChat.damagedChats)
        // Readable JSON, but a message without an ID can't be placed in a chat.
        val noId = open(good.replace("\"id\":\"3\"", "\"id\":\"\""))
        assertEquals(listOf("a"), noId.conversations.map { it.id })
        assertEquals(1, noId.damagedChats)
    }

    @Test
    fun aNewerBackupSaysSoEvenWhenItsChatsHaveAnotherShape() {
        val result = ChatBackupCodec.decode(
            """{"format":"hydrogen-chat-backup","version":2,"conversations":{"a":{"parts":[]}}}"""
        ) as ChatBackupCodec.DecodeResult.Failure
        assertTrue(result.reason, result.reason.contains("newer version"))
    }

    @Test
    fun aCutOffBackupIsRefusedAsAWhole() {
        val good = ChatBackupCodec.encode(listOf(conversation("a", 5L, message("1"))), 42L)
        for (end in listOf(1, good.length / 2, good.length - 1)) {
            assertTrue("cut at $end", ChatBackupCodec.decode(good.take(end)) is ChatBackupCodec.DecodeResult.Failure)
        }
    }

    @Test
    fun emptyRepeatedAndMissingFilesAreCounted() {
        val file = AttachmentManifestItem("p", "receipt.jpg", "image/jpeg", 5L, "")
        val chat = conversation("a", 5L, message("1").copy(attachments = listOf(file, file.copy(id = "q"))))
        val once = ChatBackupCodec.encode(listOf(chat), 42L)
        val row = once.substringAfter("\"conversations\":[").substringBeforeLast("]}")
        val empty = "{\"id\":\"e\",\"title\":\"E\",\"createdAtEpochMs\":1,\"updatedAtEpochMs\":1}"
        val result = open(once.replace(row, "$row,$row,$empty"))
        assertEquals(1, result.conversations.size)
        assertEquals(2, result.emptyChats)
        assertEquals(mapOf("a" to 2), result.files)
        val none = open("""{"format":"hydrogen-chat-backup","version":1,"conversations":[]}""")
        assertEquals(ChatBackupCodec.DecodeResult.Success(emptyList()), none)
    }

    @Test
    fun rejectsForeignNewerOrMalformedFiles() {
        assertTrue(ChatBackupCodec.decode("") is ChatBackupCodec.DecodeResult.Failure)
        assertTrue(ChatBackupCodec.decode("not json") is ChatBackupCodec.DecodeResult.Failure)
        assertTrue(
            ChatBackupCodec.decode("""{"format":"other","version":1}""") is ChatBackupCodec.DecodeResult.Failure
        )
        assertTrue(
            ChatBackupCodec.decode("""{"format":"hydrogen-chat-backup","version":99}""")
                is ChatBackupCodec.DecodeResult.Failure
        )
    }

    @Test
    fun aChatMarkedTemporaryInAHandmadeFileImportsAsASavedChat() {
        // Conversation.temporary is @Transient: never written, and a hand-added key is ignored on the way in.
        val encoded = ChatBackupCodec.encode(listOf(conversation("t", 5L, message("1"))), nowEpochMs = 42L)
        assertFalse(encoded.contains("\"temporary\""))
        val edited = encoded.replace("\"id\":\"t\"", "\"id\":\"t\",\"temporary\":true")
        assertTrue(edited.contains("\"temporary\":true"))

        val decoded = ChatBackupCodec.decode(edited) as ChatBackupCodec.DecodeResult.Success

        assertEquals(listOf("t"), decoded.conversations.map { it.id })
        assertFalse(decoded.conversations.single().temporary)
    }

    @Test
    fun mergeNeverOverwritesExistingConversations() {
        val existing = listOf(conversation("a", 5L, message("1")))
        val imported = listOf(
            conversation("a", 50L, message("x")),
            conversation("b", 7L, message("2"))
        )

        val result = ChatBackupCodec.merge(existing, imported)

        assertEquals(1, result.added)
        assertEquals(1, result.skipped)
        assertEquals(listOf("b", "a"), result.conversations.map { it.id })
        assertEquals("1", result.conversations.first { it.id == "a" }.messages.single().id)
    }

    @Test
    fun encodeSanitizesAttachmentMetadataWithoutRestoringOnImport() {
        val leaky = message("1").copy(
            attachments = listOf(
                AttachmentManifestItem(
                    id = "a-1",
                    displayName = "samples/notes\\report.pdf",
                    mimeType = "application/pdf",
                    sizeBytes = -12L,
                    localUri = "content://com.hydrogen.ai/files/report.pdf"
                )
            )
        )

        val encoded = ChatBackupCodec.encode(listOf(conversation("a", 5L, leaky)), nowEpochMs = 42L)
        assertFalse(encoded.contains("content://"))
        assertFalse(encoded.contains("samples"))
        assertFalse(encoded.contains("notes"))
        assertTrue(encoded.contains("\"displayName\":\"report.pdf\""))
        assertTrue(encoded.contains("\"sizeBytes\":0"))

        val decoded = ChatBackupCodec.decode(encoded) as ChatBackupCodec.DecodeResult.Success
        assertTrue(decoded.conversations.single().messages.single().attachments.isEmpty())
    }

    @Test
    fun decodeSkipsEmptyOrStagedOnlyConversationsAndClampsNegativeTimestamps() {
        val raw = """
            {
              "format": "hydrogen-chat-backup",
              "version": 1,
              "conversations": [
                {"id":"empty","title":"Empty","createdAtEpochMs":1,"updatedAtEpochMs":1,"messages":[]},
                {"id":"staged","title":"Staged","createdAtEpochMs":1,"updatedAtEpochMs":1,"messages":[{"id":"m1","correlationId":"c1","role":"USER","content":"hi","createdAtEpochMs":1,"status":"STAGED"}]},
                {"id":"valid","title":"  ","createdAtEpochMs":-5,"updatedAtEpochMs":-9,"messages":[{"id":"m2","correlationId":"c2","role":"USER","content":"ok","createdAtEpochMs":-3,"status":"COMPLETED"}]}
              ]
            }
        """.trimIndent()

        val decoded = ChatBackupCodec.decode(raw) as ChatBackupCodec.DecodeResult.Success
        val chat = decoded.conversations.single()
        assertEquals("valid", chat.id)
        assertEquals("Imported chat", chat.title)
        assertEquals(0L, chat.createdAtEpochMs)
        assertEquals(0L, chat.updatedAtEpochMs)
        assertEquals(0L, chat.messages.single().createdAtEpochMs)
    }

    @Test
    fun largeBackupExportedByThisAppStillImports() {
        // Data preservation: a backup within MAX_BACKUP_BYTES must not be refused for its conversation/message count.
        // 5,001 chats x 10 messages exceeds the caps a reviewed candidate proposed (5,000 chats / 50,000 messages).
        val chats = (0 until 5_001).map { i ->
            conversation("c$i", i.toLong(), *(0 until 10).map { j -> message("${i}_$j") }.toTypedArray())
        }
        val encoded = ChatBackupCodec.encode(chats, nowEpochMs = 1L)
        assertTrue(encoded.length <= ChatBackupCodec.MAX_BACKUP_BYTES)
        val decoded = ChatBackupCodec.decode(encoded) as ChatBackupCodec.DecodeResult.Success
        assertEquals(5_001, decoded.conversations.size)
        assertEquals(50_010, decoded.conversations.sumOf { it.messages.size })
    }

    @Test
    fun oversizedFileIsStillRejectedBeforeParsing() {
        assertEquals(tooLarge, ChatBackupCodec.decode(Spaces(ChatBackupCodec.MAX_BACKUP_BYTES + 1L)))
    }

    @Test
    fun oversizedMultibyteExportReportsTooLargeInsteadOfInvalidJson() {
        val payload = "\u4E2D".repeat(ChatBackupCodec.MAX_CHAT_BYTES / 3 + 10)
        val oversized = conversation("a", 5L, message("1").copy(content = payload))
        val result = ChatBackupCodec.prepare(listOf(oversized), 42L) as ChatBackupFile.Failure
        assertEquals(BackupNotice.TOO_LARGE, result.notice)
        // A file made by an older build still receives the original precise import error.
        val encoded = Json.encodeToString(ChatBackup.serializer(), ChatBackup(conversations = listOf(oversized)))
        assertTrue(encoded.length < ChatBackupCodec.MAX_CHAT_BYTES)
        assertEquals(tooLarge, ChatBackupCodec.decode(encoded))
    }

    @Test
    fun exactUtf8BackupFitsAndOneMoreByteFailsBeforeSaving() {
        fun source(text: String) = listOf(conversation("a", 5L, message("1").copy(content = text)))
        val sample = "\u4E2D\uD83D\uDE80\n\""
        val around = ChatBackupCodec.encode(emptyEnvelope, 42L).toByteArray().size - Json { encodeDefaults = true }
            .encodeToString(Conversation.serializer(), emptyEnvelope.single()).toByteArray().size
        val remaining = ChatBackupCodec.MAX_CHAT_BYTES + around - ChatBackupCodec.encode(source(sample), 42L).toByteArray().size
        val text = sample + "\u4E2D".repeat(remaining / 3) + "x".repeat(remaining % 3)
        val document = ChatBackupCodec.prepare(source(text), 42L) as ChatBackupFile.Ready
        assertEquals(ChatBackupCodec.MAX_CHAT_BYTES + around, document.open().use { it.readBytes() }.size)
        val restored = document.open().use(ChatBackupCodec::decode) as ChatBackupCodec.DecodeResult.Success
        assertTrue(text == restored.conversations.single().messages.single().content)
        assertTrue(ChatBackupCodec.prepare(source(text + "x"), 42L) is ChatBackupFile.Failure)
    }

    @Test
    fun backupWithUnrestorableIdsIsNeverOfferedToThePicker() {
        val chat = conversation("a", 5L, message("1"))
        assertTrue(ChatBackupCodec.prepare(listOf(chat, chat), 42L) is ChatBackupFile.Failure)
        assertTrue(ChatBackupCodec.prepare(listOf(chat.copy(id = "")), 42L) is ChatBackupFile.Failure)
        assertTrue(ChatBackupCodec.prepare(listOf(chat.copy(messages = chat.messages + chat.messages)), 42L)
            is ChatBackupFile.Failure)
    }

    @Test
    fun byteLimitPlusOneIsRejectedBeforeDecoding() {
        val good = ChatBackupCodec.encode(listOf(conversation("a", 5L, message("1"))), nowEpochMs = 42L).toByteArray()
        val padded = java.io.SequenceInputStream(good.inputStream(), Spaces(ChatBackupCodec.MAX_BACKUP_BYTES + 1L - good.size))
        assertEquals(tooLarge, ChatBackupCodec.decode(padded))
    }

    @Test
    fun exactByteLimitStillReadsAndDecodesCompleteBackup() {
        val content = "\u4E2D\uD83D\uDE80"
        val encoded = ChatBackupCodec.encode(
            listOf(conversation("a", 5L, message("1").copy(content = content))), nowEpochMs = 42L
        ).toByteArray(Charsets.UTF_8)
        val padded = java.io.SequenceInputStream(encoded.inputStream(), Spaces(ChatBackupCodec.MAX_BACKUP_BYTES.toLong() - encoded.size))
        val decoded = ChatBackupCodec.decode(padded) as ChatBackupCodec.DecodeResult.Success
        assertEquals(content, decoded.conversations.single().messages.single().content)
    }

    @Test
    fun zeroProgressStreamFailsWithoutDecodingOrRetrying() {
        val encoded = ChatBackupCodec.encode(listOf(conversation("a", 5L, message("1"))), nowEpochMs = 42L)
        var calls = 0
        val input = object : ByteArrayInputStream(encoded.toByteArray(Charsets.UTF_8)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                calls++
                return if (calls == 1) 0 else super.read(b, off, len)
            }
        }
        assertEquals(
            ChatBackupCodec.DecodeResult.Failure("Import failed: could not read the file."),
            ChatBackupCodec.decode(input)
        )
        assertEquals(1, calls)
    }

    @Test
    fun shortPositiveReadsPreserveBomAndUnicodeWithoutClosingStream() {
        val content = "\u4E2D\uD83D\uDE80"
        val encoded = "\uFEFF" + ChatBackupCodec.encode(
            listOf(conversation("a", 5L, message("1").copy(content = content))), nowEpochMs = 42L
        )
        var closed = false
        val input = object : ByteArrayInputStream(encoded.toByteArray(Charsets.UTF_8)) {
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                super.read(b, off, minOf(7, len))

            override fun close() { closed = true }
        }
        val decoded = ChatBackupCodec.decode(input) as ChatBackupCodec.DecodeResult.Success
        assertFalse(closed)
        assertEquals(content, decoded.conversations.single().messages.single().content)
    }

    @Test
    fun readFailureAfterPartialTextNeverExposesAnIncompleteBackup() {
        val input = object : java.io.InputStream() {
            var calls = 0
            override fun read(): Int = error("Bulk read expected")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (++calls > 1) throw IOException("synthetic failure")
                b[off] = '{'.code.toByte()
                return 1
            }
        }
        assertEquals(
            ChatBackupCodec.DecodeResult.Failure("Import failed: could not read the file."),
            ChatBackupCodec.decode(input)
        )
    }

    @Test
    fun decodeAcceptsUtf8BomPrefixedBackupAndRejectsBomOnly() {
        val encoded = ChatBackupCodec.encode(listOf(conversation("a", 5L, message("1"))), nowEpochMs = 42L)
        val decoded = ChatBackupCodec.decode("\uFEFF$encoded") as ChatBackupCodec.DecodeResult.Success
        assertEquals(listOf("a"), decoded.conversations.map { it.id })
        assertTrue(ChatBackupCodec.decode("\uFEFF") is ChatBackupCodec.DecodeResult.Failure)
    }

    @Test
    fun conversationFileCodecAcceptsUtf8BomPrefixedFile() {
        val json = Json { ignoreUnknownKeys = true }
        val raw = """{"conversations":[{"id":"a","title":"Chat a","createdAtEpochMs":1,"updatedAtEpochMs":5,"messages":[{"id":"1","correlationId":"c-1","role":"USER","content":"hi","createdAtEpochMs":1,"status":"COMPLETED"}]}]}"""
        val decoded = ConversationFileCodec.decode("\uFEFF$raw", json)
        assertNull(decoded.problem)
        assertEquals(listOf("a"), decoded.conversations.map { it.id })

        val empty = ConversationFileCodec.decode("\uFEFF   ", json)
        assertNull(empty.problem)
        assertTrue(empty.conversations.isEmpty())
    }
}
