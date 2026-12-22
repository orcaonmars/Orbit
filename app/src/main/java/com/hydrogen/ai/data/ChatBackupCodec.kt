package com.hydrogen.ai.data

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageBranch
import com.hydrogen.ai.model.MessageVersions
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.FileAttachPolicy
import java.io.InputStream
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.Required
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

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
    const val MAX_IMPORT_CHARS = 20_000_000
    /** The existing picker byte cap; separate from the String decoder's character cap. */
    const val MAX_IMPORT_BYTES = MAX_IMPORT_CHARS
    private const val MAX_VERSION_DEPTH = 64
    private const val NOT_READABLE = "This file isn't a readable Orbit chat backup."

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    sealed interface ReadResult {
        data class Success(val text: String) : ReadResult
        data class Failure(val reason: String) : ReadResult
    }

    /** Reads the picked backup without closing the caller's stream. JSON decoding stays separate. */
    fun readText(input: InputStream): ReadResult {
        return try {
            val bytes = FileAttachPolicy.readUpTo(input, MAX_IMPORT_BYTES)
            if (FileAttachPolicy.isTruncatedBySize(bytes.size, MAX_IMPORT_BYTES)) {
                ReadResult.Failure("The file is too large to import.")
            } else {
                ReadResult.Success(bytes.decodeToString(throwOnInvalidSequence = true))
            }
        } catch (_: IOException) {
            ReadResult.Failure("Import failed: could not read the file.")
        }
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
    @OptIn(ExperimentalSerializationApi::class)
    internal fun prepare(conversations: List<Conversation>, nowEpochMs: Long): ChatBackupFile {
        val saved = conversations.filter { chat ->
            !chat.temporary && chat.messages.any { it.status != MessageStatus.STAGED }
        }
        if (saved.isEmpty()) return ChatBackupFile.Failure(BackupNotice.NOTHING_TO_SAVE)
        // Project one chat at a time. A large history can hit the byte limit early.
        val portable = object : AbstractList<Conversation>() {
            override val size get() = saved.size
            override fun get(index: Int) = portableCopy(saved[index])
        }
        val invalid = ChatBackupFile.Failure(BackupNotice.NOT_PORTABLE)
        return try {
            val target = BackupBuffer()
            target.buffered(64 * 1024).use {
                json.encodeToStream(ChatBackup(exportedAtEpochMs = nowEpochMs, conversations = portable), it)
            }
            val file = target.snapshot()
            // Check the actual bytes against restore's version, identity and nested-history rules.
            val decoded = file.open().use { json.decodeFromStream<ChatBackup>(it) }
            // A UTF-8 writer can replace an unmatched surrogate without throwing. Check every
            // portable field before restore sanitizes paths, attachments and in-flight status.
            if (decoded.conversations != portable) return invalid
            val restored = validate(decoded)
            if (restored is DecodeResult.Success && restored.conversations.size == saved.size) file else invalid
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
            if (message.content.length > MAX_IMPORT_BYTES) throw BackupBuffer.TooLarge()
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

    fun decode(text: String): DecodeResult {
        if (text.length > MAX_IMPORT_CHARS) return DecodeResult.Failure("The file is too large to import.")
        val normalized = text.removePrefix("\uFEFF")
        if (normalized.isBlank()) return DecodeResult.Failure("The file is empty.")
        val backup = try {
            json.decodeFromString<ChatBackup>(normalized)
        } catch (_: Exception) {
            return salvage(normalized)
        } catch (_: StackOverflowError) {
            // Versions nest, so a crafted file could nest them deep enough to overflow the decoder.
            return DecodeResult.Failure(NOT_READABLE)
        }
        return validate(backup)
    }

    /** One damaged chat must not cost the rest of a backup, and a newer file must say so whatever its shape. */
    private fun salvage(text: String): DecodeResult {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (_: Exception) {
            null
        } catch (_: StackOverflowError) {
            null
        } ?: return DecodeResult.Failure(NOT_READABLE)
        val format = (root["format"] as? JsonPrimitive)?.contentOrNull
        val version = (root["version"] as? JsonPrimitive)?.intOrNull
        if (format == null || version == null) return DecodeResult.Failure(NOT_READABLE)
        headerProblem(format, version)?.let { return it }
        val items = root["conversations"] as? JsonArray ?: return DecodeResult.Failure(NOT_READABLE)
        val read = ConversationFileCodec.readChats(items, null, json)
        if (read.conversations.isEmpty()) return DecodeResult.Failure(NOT_READABLE)
        return when (val result = validate(ChatBackup(format, version, conversations = read.conversations))) {
            is DecodeResult.Failure -> result
            is DecodeResult.Success -> result.copy(
                damagedChats = result.damagedChats + (read.problem?.skippedChats ?: 0),
                damagedMessages = read.problem?.skippedMessages ?: 0
            )
        }
    }

    private fun headerProblem(format: String, version: Int): DecodeResult.Failure? = when {
        format != FORMAT -> DecodeResult.Failure("This file isn't an Orbit chat backup.")
        version > VERSION -> DecodeResult.Failure("This backup is from a newer version of Orbit. Update Orbit to restore it.")
        version != VERSION -> DecodeResult.Failure("Orbit can't read this backup version.")
        else -> null
    }

    private fun validate(backup: ChatBackup): DecodeResult {
        headerProblem(backup.format, backup.version)?.let { return it }
        // No count caps here: the file is already fully decoded (bounded by MAX_IMPORT_CHARS), so a count cap
        // would add no parsing safety and could refuse a large backup that this same app exported.
        val sources = backup.conversations.filter { it.id.isNotBlank() }.distinctBy { it.id }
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
            emptyChats = backup.conversations.size - restored.size - damaged, files = files)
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
