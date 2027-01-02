package com.hydrogen.ai.data

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageStatus
import java.io.InputStream
import java.io.IOException
import java.nio.charset.CharacterCodingException
import kotlinx.serialization.Serializable
import kotlinx.serialization.Required
import kotlinx.serialization.json.Json

@Serializable
data class ChatBackup(
    @Required val format: String = ChatBackupCodec.FORMAT,
    @Required val version: Int = ChatBackupCodec.VERSION,
    val exportedAtEpochMs: Long = 0L,
    @Required val conversations: List<Conversation> = emptyList()
)

/**
 * Portable, user-owned chat backup (JSON). Pure and Android-free so it is unit-testable.
 *
 * Safety: device-local attachment paths are never exported, and imported attachments are dropped,
 * so a backup file can never make the app read or delete arbitrary local files. Only their names are kept, as
 * [ChatMessage.missingFiles]. Imported messages
 * that were mid-flight are marked cancelled, and existing conversations are never overwritten.
 */
object ChatBackupCodec {
    const val FORMAT = "hydrogen-chat-backup"
    const val VERSION = 1
    /** One chat. Chats are written and read one at a time, so this is what bounds memory. */
    const val MAX_CHAT_BYTES = ConversationFileCodec.MAX_CHAT_BYTES
    /** The whole file. */
    const val MAX_BACKUP_BYTES = 200_000_000
    private const val MAX_VERSION_DEPTH = 64
    private const val TOO_LARGE = "The file is too large to import."
    private const val NOT_READABLE = "This file isn't a readable Pagoda chat backup."

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    sealed interface DecodeResult {
        data class Success(
            val conversations: List<Conversation>,
            /** Chats and messages in the file that are damaged and can't be restored. */
            val damagedChats: Int = 0,
            val damagedMessages: Int = 0,
            /** Chats with no messages, or that the file lists twice. */
            val emptyChats: Int = 0,
            /** How many photos and files each chat had. A backup names them but never holds them. */
            val files: Map<String, Int> = emptyMap()
        ) : DecodeResult
        data class Failure(val reason: String) : DecodeResult
    }

    data class MergeResult(val conversations: List<Conversation>, val added: Int, val skipped: Int)

    /** Run before opening the picker. No document or temporary file exists for a rejected export. */
    internal fun prepare(conversations: List<Conversation>, nowEpochMs: Long): ChatBackupFile {
        val saved = conversations.filter { chat ->
            !chat.temporary && chat.messages.any { it.status != MessageStatus.STAGED }
        }
        if (saved.isEmpty()) return ChatBackupFile.Failure(BackupNotice.NOTHING_TO_SAVE)
        val invalid = ChatBackupFile.Failure(BackupNotice.NOT_PORTABLE)
        return try {
            val target = BackupBuffer()
            target.write("""{"format":"$FORMAT","version":$VERSION,"exportedAtEpochMs":$nowEpochMs,"conversations":[""".toByteArray())
            val ids = HashSet<String>()
            saved.forEachIndexed { index, chat ->
                val portable = portableCopy(chat)
                val bytes = json.encodeToString(Conversation.serializer(), portable).toByteArray()
                if (bytes.size > MAX_CHAT_BYTES) throw BackupBuffer.TooLarge()
                // Check the actual bytes against restore's identity and nested-history rules. A UTF-8 writer can
                // replace an unmatched surrogate without throwing, so compare every portable field too.
                val decoded = json.decodeFromString(Conversation.serializer(), bytes.decodeToString())
                if (decoded != portable || decoded.id.isBlank() || !ids.add(decoded.id)) return invalid
                if (sanitize(decoded).messages.isEmpty()) return invalid
                if (index > 0) target.write(','.code)
                target.write(bytes)
            }
            target.write("]}".toByteArray())
            target.snapshot()
        } catch (_: BackupBuffer.TooLarge) {
            ChatBackupFile.Failure(BackupNotice.TOO_LARGE)
        } catch (_: Exception) {
            invalid
        } catch (_: StackOverflowError) {
            invalid
        } catch (_: OutOfMemoryError) {
            ChatBackupFile.Failure(BackupNotice.OUT_OF_MEMORY)
        }
    }

    private fun portableCopy(conversation: Conversation) = conversation.copy(
        preferredConnection = null,
        costCapNanoUsd = null,
        messages = portableMessages(conversation.messages, 0)
    )

    // Hidden versions get the same privacy checks as the visible transcript.
    private fun portableMessages(messages: List<ChatMessage>, depth: Int): List<ChatMessage> {
        require(depth <= MAX_VERSION_DEPTH)
        return messages.mapNotNull { message ->
            if (message.status == MessageStatus.STAGED) return@mapNotNull null
            // A single outsized field must not become the serializer's new scratch buffer.
            if (message.content.length > MAX_CHAT_BYTES) throw BackupBuffer.TooLarge()
            message.copy(
                spend = emptyList(),
                photoCoverage = null,
                otherVersions = message.otherVersions.map { MessageBranch(portableMessages(it.messages, depth + 1)) },
                // Files already missing on this phone are written the way every version reads them.
                attachments = (message.attachments + message.missingFiles).map(::nameOnly),
                missingFiles = emptyList()
            )
        }
    }

    private fun nameOnly(attachment: AttachmentManifestItem) = attachment.copy(
        displayName = attachment.displayName.substringAfterLast('/').substringAfterLast('\\').trim(),
        sizeBytes = attachment.sizeBytes.coerceAtLeast(0L),
        localUri = ""
    )

    /**
     * Reads the picked backup chat by chat, without closing the caller's stream. One damaged chat must not cost the rest,
     * but a file that breaks off is refused as a whole: nobody could tell what is missing from it.
     */
    fun decode(input: InputStream): DecodeResult {
        var format: String? = null
        var version: Int? = null
        var tooLarge = false
        var notText = false
        val read = ConversationFileCodec.ChatReader(json)
        val end = try {
            ChatListScan(Limited(input), MAX_CHAT_BYTES).run(
                field = { name, value ->
                    if (name == "format") format = value else if (name == "version") version = value.toIntOrNull()
                    if ('\uFFFD' in name + value) notText = true
                },
                chat = { bytes ->
                    if (bytes == null) tooLarge = true
                    else read.add(try { bytes.decodeToString(throwOnInvalidSequence = true) } catch (_: CharacterCodingException) { null })
                    if (read.memoryRanOut) throw OutOfMemoryError()
                }
            )
        } catch (_: BackupBuffer.TooLarge) {
            return DecodeResult.Failure(TOO_LARGE)
        } catch (_: IOException) {
            return DecodeResult.Failure("Import failed: could not read the file.")
        }
        if (end == ChatListScan.End.BLANK) return DecodeResult.Failure("The file is empty.")
        val foundFormat = format
        val foundVersion = version
        if (end == ChatListScan.End.BROKEN || notText || foundFormat == null || foundVersion == null) return DecodeResult.Failure(NOT_READABLE)
        // A newer file must say so whatever its shape.
        headerProblem(foundFormat, foundVersion)?.let { return it }
        if (tooLarge) return DecodeResult.Failure(TOO_LARGE)
        if (end == ChatListScan.End.NO_LIST || (read.kept.isEmpty() && read.skippedChats > 0)) return DecodeResult.Failure(NOT_READABLE)
        return when (val result = validate(read.kept)) {
            is DecodeResult.Failure -> result
            is DecodeResult.Success -> result.copy(
                damagedChats = result.damagedChats + read.skippedChats,
                damagedMessages = read.skippedMessages
            )
        }
    }

    /** Stops at the size limit, so an endless file ends too. */
    private class Limited(private val input: InputStream) : InputStream() {
        private var remaining = MAX_BACKUP_BYTES.toLong()
        override fun read(): Int = error("Read in blocks")
        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            val n = input.read(bytes, offset, length)
            if (n > 0) remaining -= n
            if (remaining < 0) throw BackupBuffer.TooLarge()
            return n
        }
    }

    private fun headerProblem(format: String, version: Int): DecodeResult.Failure? = when {
        format != FORMAT -> DecodeResult.Failure("This file isn't a Pagoda chat backup.")
        version > VERSION -> DecodeResult.Failure("This backup is from a newer version of Pagoda. Update Pagoda to restore it.")
        version != VERSION -> DecodeResult.Failure("Pagoda can't read this backup version.")
        else -> null
    }

    private fun validate(conversations: List<Conversation>): DecodeResult {
        // No count caps here: a count cap could refuse a large backup that this same app exported.
        val sources = conversations.filter { it.id.isNotBlank() }.distinctBy { it.id }
        val restored = mutableListOf<Conversation>()
        val files = mutableMapOf<String, Int>()
        var damaged = 0
        for (source in sources) {
            val clean = try {
                sanitize(source)
            } catch (_: IllegalArgumentException) {
                damaged++
                continue
            } catch (_: StackOverflowError) {
                damaged++
                continue
            }
            if (clean.messages.isEmpty()) continue
            restored += clean
            val count = MessageVersions.everyMessage(source.messages).sumOf { it.attachments.size }
            if (count > 0) files[clean.id] = count
        }
        if (restored.isEmpty() && damaged > 0) {
            return DecodeResult.Failure("Some message versions in this backup are damaged or nested too deeply to load.")
        }
        return DecodeResult.Success(restored, damagedChats = damaged,
            emptyChats = conversations.size - restored.size - damaged, files = files)
    }

    fun merge(existing: List<Conversation>, imported: List<Conversation>): MergeResult {
        val existingIds = existing.map { it.id }.toHashSet()
        val fresh = imported.filter { it.id.isNotBlank() && existingIds.add(it.id) }
        return MergeResult(
            conversations = (existing + fresh).sortedByDescending { it.updatedAtEpochMs },
            added = fresh.size,
            skipped = imported.size - fresh.size
        )
    }

    private fun sanitize(conversation: Conversation): Conversation = conversation.copy(
        preferredConnection = null,
        costCapNanoUsd = null,
        title = ConversationListTools.normalizeTitle(conversation.title) ?: "Imported chat",
        createdAtEpochMs = conversation.createdAtEpochMs.coerceAtLeast(0L),
        updatedAtEpochMs = conversation.updatedAtEpochMs.coerceAtLeast(0L),
        messages = sanitizePath(conversation.messages, mutableSetOf(), 0, topLevel = true)
    )

    private fun sanitizePath(
        messages: List<ChatMessage>,
        prefix: MutableSet<String>,
        depth: Int,
        topLevel: Boolean
    ): List<ChatMessage> {
        require(depth <= MAX_VERSION_DEPTH)
        val inserted = mutableListOf<String>()
        try {
            return messages.filterNot { topLevel && it.status == MessageStatus.STAGED }.map { message ->
                require(message.id.isNotBlank() && message.id !in prefix)
                // The loop below walks raw slots, including empty branches. Subtract those once.
                val originalPosition = message.versionIndex.coerceIn(0, message.otherVersions.size)
                var keptBeforePosition = 0
                val versions = message.otherVersions.mapIndexedNotNull { index, branch ->
                    val clean = sanitizePath(branch.messages, prefix, depth + 1, topLevel = false)
                    if (clean.isEmpty()) null else {
                        if (index < originalPosition) keptBeforePosition++
                        MessageBranch(clean)
                    }
                }
                // The alternative branch replaces this message; its IDs may equal this message's
                // ID, but never any earlier message on the same visible path.
                prefix.add(message.id)
                inserted.add(message.id)
                message.copy(
                    createdAtEpochMs = message.createdAtEpochMs.coerceAtLeast(0L),
                    attachments = emptyList(),
                    missingFiles = (message.attachments + message.missingFiles).map(::nameOnly),
                    turnMetadata = message.turnMetadata?.let { metadata ->
                        val search = metadata.webSearch
                        if (search == null) metadata else metadata.copy(webSearch = search.copy(sources = search.safeSources()))
                    },
                    hasSideEffectsInProgress = false,
                    spend = emptyList(),
                    // A backup doesn't restore photo files, so it cannot offer a batch retry.
                    photoCoverage = null,
                    status = when (message.status) {
                        MessageStatus.STAGED, MessageStatus.DISPATCHED, MessageStatus.STREAMING -> MessageStatus.CANCELLED
                        else -> message.status
                    },
                    otherVersions = versions,
                    versionIndex = keptBeforePosition
                )
            }
        } finally {
            inserted.forEach { prefix.remove(it) }
        }
    }
}
