package com.hydrogen.ai.data

import com.hydrogen.ai.model.AttachmentManifestItem
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.InputStream
import java.security.DigestOutputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

@Serializable
data class PendingDraftMessage(val id: String, val text: String, val attachments: List<AttachmentManifestItem> = emptyList())

@Serializable
data class StoredChatDraft(
    val text: String,
    val attachments: List<AttachmentManifestItem> = emptyList(),
    /** A send isn't handed off until history is durable. IDs prevent duplicate recovery after a completed save. */
    val pendingMessages: List<PendingDraftMessage> = emptyList(),
    /** Changes to sent messages that were not sent. An older Pagoda ignores them. */
    val edits: List<StoredEdit> = emptyList(),
    /** Messages waiting for a reply to finish. An older Pagoda ignores them. */
    val queued: List<String> = emptyList()
)

@Serializable
data class StoredEdit(
    val messageId: String,
    val text: String,
    val attachments: List<AttachmentManifestItem> = emptyList(),
    /** It was in the message box when the chat was last open. */
    val open: Boolean = false
)

interface ChatDraftStore {
    suspend fun load(): Map<String, StoredChatDraft>
    suspend fun save(drafts: Map<String, StoredChatDraft>)
    suspend fun clearForPrivacy()
    fun lastLoadNotice(): String? = null
}

class InMemoryChatDraftStore(private var drafts: Map<String, StoredChatDraft> = emptyMap()) : ChatDraftStore {
    override suspend fun load() = drafts.toMap()
    override suspend fun save(drafts: Map<String, StoredChatDraft>) { this.drafts = drafts.toMap() }
    override suspend fun clearForPrivacy() { drafts = emptyMap() }
}

/** Decodes only the version, skipping unknown fields without assuming the v1 draft shape. */
@Serializable
private data class ChatDraftSchema(val schemaVersion: Int = 1)

@Serializable
private data class ChatDraftEnvelope(val schemaVersion: Int = 1, val drafts: Map<String, StoredChatDraft>)

/** Normal unsent drafts only. Separate from history so typing never rewrites a large conversation file. */
class FileChatDraftStore(
    private val dir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    /** Null means the filesystem cannot determine existence; injectable without changing permissions. */
    private val probePresence: (Path) -> Boolean? = { path ->
        when { Files.exists(path) -> true; Files.notExists(path) -> false; else -> null }
    },
    /** Failure injection before classifying an existing file; production leaves this unset. */
    private val beforeRead: (() -> Unit)? = null,
    /** Failure injection for preserving damaged bytes; neither hook is used by production. */
    private val recoveryWrite: ((File, OutputStream) -> Unit)? = null,
    private val recoveryReplace: ((Path, Path) -> Unit)? = null,
    private val openDraftInput: (File) -> InputStream = { it.inputStream() },
    private val replaceFile: ((Path, Path) -> Unit)? = null
) : ChatDraftStore {
    private val file get() = File(dir, "orbit_drafts.json")
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private var checked = false
    private var protected = false
    @Volatile private var notice: String? = null
    override fun lastLoadNotice() = notice

    override suspend fun load() = mutex.withLock { withContext(ioDispatcher) { readExisting() } }

    @OptIn(ExperimentalSerializationApi::class)
    private fun readExisting(): Map<String, StoredChatDraft> {
        checked = true
        // Only a positively classified file, or a verified durable recovery copy, permits a save.
        // Even an Error that escapes below must leave subsequent replacements/deletions protected.
        protected = true
        notice = "Pagoda couldn't safely read your unsent drafts. The original is unchanged."
        try {
            when (probePresence(file.toPath())) {
                false -> { protected = false; notice = null; return emptyMap() }
                null -> return protect("Pagoda couldn't check your unsent draft file. The original is unchanged and new drafts can't be saved.")
                true -> Unit
            }
            if (Files.size(file.toPath()) > MAX_FILE_BYTES) return protect("Your unsent draft file is too large to read. The original is unchanged, but new drafts can't be saved for now.")
            beforeRead?.invoke()
            val schema = openDraftInput(file).buffered().use { json.decodeFromStream<ChatDraftSchema>(it) }
            if (schema.schemaVersion > 1) return protect("Your unsent drafts came from a newer Pagoda. Update Pagoda before saving them. The original is unchanged.")
            val envelope = openDraftInput(file).buffered().use { json.decodeFromStream<ChatDraftEnvelope>(it) }
            // Protect a newer file even if another writer changed it between the two bounded reads.
            if (envelope.schemaVersion > 1) return protect("Your unsent drafts came from a newer Pagoda. Update Pagoda before saving them. The original is unchanged.")
            protected = false
            notice = null
            return envelope.drafts
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: SerializationException) {
            return preserveDamagedDrafts()
        } catch (_: IOException) {
            return protect("Pagoda couldn't read your unsent drafts. The original is unchanged and new drafts can't be saved.")
        } catch (_: StackOverflowError) {
            return protect("Pagoda couldn't safely read your unsent drafts. The original is unchanged.")
        } catch (_: OutOfMemoryError) {
            return protect("Pagoda couldn't safely read your unsent drafts. The original is unchanged.")
        } catch (_: Exception) {
            // An unexpected reader failure is not proof of damage. Do not quarantine and overwrite valid data.
            return protect("Pagoda couldn't safely read your unsent drafts. The original is unchanged.")
        }
    }

    private fun preserveDamagedDrafts(): Map<String, StoredChatDraft> {
        try {
            val expected = digest(file)
            val kept = File(dir, "orbit_drafts.unreadable-$expected.json")
            val stale = dir.listFiles { entry -> entry.isFile && entry.name.startsWith("orbit_drafts.unreadable-") && entry.name.endsWith(".tmp") }
                ?: throw IOException("Cannot list draft recovery temporaries")
            stale.forEach { Files.deleteIfExists(it.toPath()) }
            if (!kept.isFile || digest(kept) != expected) {
                val copy: (OutputStream) -> Unit = { output ->
                    val copied = MessageDigest.getInstance("SHA-256")
                    val verified = DigestOutputStream(output, copied)
                    if (recoveryWrite != null) recoveryWrite.invoke(file, verified)
                    else file.inputStream().buffered().use { it.copyTo(verified) }
                    verified.flush()
                    if (copied.digest().joinToString("") { "%02x".format(it) } != expected)
                        throw IOException("Draft recovery copy differs from the original")
                }
                // Repair legacy partial copies as well as creating new ones. The original is never moved/deleted.
                if (recoveryReplace == null) SafeFileReplace.writeStream(kept, durable = true, write = copy)
                else SafeFileReplace.writeStream(kept, recoveryReplace, durable = true, write = copy)
            } else {
                // Matching copies can predate durable writes; flush their existing data before authorizing replacement.
                FileOutputStream(kept, true).use { it.fd.sync() }
            }
            if (digest(kept) != expected || digest(file) != expected) throw IOException("Draft recovery verification failed")
            protected = false
            notice = "Your unsent drafts couldn't be restored. A copy is kept on this phone."
            return emptyMap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return protect("Pagoda couldn't preserve the damaged unsent draft file. New drafts can't be saved. Free up storage and restart Pagoda.")
        } catch (_: OutOfMemoryError) {
            return protect("Pagoda couldn't safely preserve your unsent drafts. The original is unchanged.")
        } catch (_: StackOverflowError) {
            return protect("Pagoda couldn't safely preserve your unsent drafts. The original is unchanged.")
        }
    }

    private fun protect(message: String): Map<String, StoredChatDraft> {
        protected = true
        notice = message
        return emptyMap()
    }

    @OptIn(ExperimentalSerializationApi::class)
    override suspend fun save(drafts: Map<String, StoredChatDraft>) = mutex.withLock {
        withContext(ioDispatcher) {
            if (!checked) readExisting()
            if (protected) throw IOException("Unsent draft file is protected")
            if (drafts.isEmpty()) {
                SafeFileReplace.deleteSnapshot(file)
            } else {
                val snapshot = ChatDraftEnvelope(drafts = drafts)
                val write: (OutputStream) -> Unit = { target ->
                    var count = 0L
                    val limited = object : OutputStream() {
                        override fun write(value: Int) {
                            if (count >= MAX_FILE_BYTES) throw IOException("Unsent drafts exceed the local size limit")
                            target.write(value); count++
                        }
                        override fun write(bytes: ByteArray, offset: Int, length: Int) {
                            if (length > MAX_FILE_BYTES - count) throw IOException("Unsent drafts exceed the local size limit")
                            target.write(bytes, offset, length); count += length
                        }
                        override fun flush() = target.flush()
                    }
                    json.encodeToStream(snapshot, limited)
                }
                if (replaceFile == null) SafeFileReplace.writeStream(file, write = write)
                else SafeFileReplace.writeStream(file, replaceFile, write = write)
            }
            Unit
        }
    }

    override suspend fun clearForPrivacy() = mutex.withLock {
        withContext(ioDispatcher) {
            val attempts = DeletionAttempts()
            attempts.run { SafeFileReplace.deleteSnapshot(file) }
            val kept = dir.listFiles { entry -> entry.name.startsWith("orbit_drafts.unreadable-") && entry.isFile }
            if (dir.exists() && kept == null) throw IOException("Cannot list draft recovery copies")
            kept.orEmpty().forEach { copy -> attempts.run { SafeFileReplace.deleteSnapshot(copy) } }
            attempts.finish()
            checked = true; protected = false; notice = null
        }
    }

    private fun digest(source: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        source.inputStream().buffered().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object { const val MAX_FILE_BYTES = 4L * 1024 * 1024 }
}
