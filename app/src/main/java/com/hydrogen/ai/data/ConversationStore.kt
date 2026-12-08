package com.hydrogen.ai.data

import com.hydrogen.ai.model.Conversation
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream

interface ConversationStore {
    suspend fun loadConversations(): List<Conversation>
    suspend fun saveConversations(conversations: List<Conversation>)

    /** Explicit Delete all data operation; ordinary saves must retain forward-schema/recovery protection. */
    suspend fun resetForPrivacy(conversations: List<Conversation>) = saveConversations(conversations)

    /** What the last [loadConversations] could not read; null when everything was read. */
    fun lastLoadProblem(): ChatsLoadProblem? = null

    /** Removes copies of a chats file an earlier load could not fully read (Delete all data). */
    suspend fun deleteKeptCopies() {}
}

/** Wraps [inner] so a temporary chat is never written, whichever code path saves the list. */
class SavedChatsOnly(private val inner: ConversationStore) : ConversationStore {
    override suspend fun loadConversations(): List<Conversation> = inner.loadConversations().filterNot { it.temporary }
    override suspend fun saveConversations(conversations: List<Conversation>) =
        inner.saveConversations(conversations.filterNot { it.temporary })
    override suspend fun resetForPrivacy(conversations: List<Conversation>) =
        inner.resetForPrivacy(conversations.filterNot { it.temporary })
    override fun lastLoadProblem(): ChatsLoadProblem? = inner.lastLoadProblem()
    override suspend fun deleteKeptCopies() = inner.deleteKeptCopies()
}

@Serializable
private data class ConversationEnvelope(
    val schemaVersion: Int = 1,
    val conversations: List<Conversation>
)

class FileConversationStore(
    private val storageDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Test seam for the final move; null uses the normal atomic replace. */
    private val replaceFile: ((java.nio.file.Path, java.nio.file.Path) -> Unit)? = null,
    /** Test seam for low-storage copy failures; null uses the normal non-replacing copy. */
    private val copyFile: ((java.nio.file.Path, java.nio.file.Path) -> Unit)? = null
) : ConversationStore {

    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    @Volatile private var loadProblem: ChatsLoadProblem? = null
    private var unpreservedDamagedPrimary = false
    private var checkedExistingPrimary = false
    private var newerSchemaVersion: Int? = null

    private val storeFile: File
        get() = File(storageDir, "conversations.json")

    /**
     * Never throws for a damaged file: whatever can be read is returned (see [ConversationFileCodec]). When anything
     * could not be read, the file is first copied byte for byte to conversations.unreadable-<time>.json, so the next
     * save can't lose what was left out.
     */
    override suspend fun loadConversations(): List<Conversation> = mutex.withLock {
        withContext(ioDispatcher) {
            loadProblem = null
            unpreservedDamagedPrimary = false
            newerSchemaVersion = null
            checkedExistingPrimary = true
            if (!storeFile.exists()) return@withContext emptyList()
            val decoded = decodeExistingPrimary()
            newerSchemaVersion = decoded.problem?.newerSchemaVersion
            if (decoded.problem != null) {
                unpreservedDamagedPrimary = !preserveDamagedPrimary()
                loadProblem = decoded.problem.copy(preservationFailed = unpreservedDamagedPrimary)
            }
            decoded.conversations.sortedByDescending { it.updatedAtEpochMs }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun decodeExistingPrimary(): ConversationFileCodec.Decoded {
        try {
            val envelope = storeFile.inputStream().buffered().use { input ->
                input.mark(3)
                val prefix = ByteArray(3)
                val count = input.read(prefix)
                if (count != 3 || prefix[0] != 0xEF.toByte() || prefix[1] != 0xBB.toByte() || prefix[2] != 0xBF.toByte()) input.reset()
                json.decodeFromStream<ConversationEnvelope>(input)
            }
            val problem = envelope.schemaVersion.takeIf { it > ConversationFileCodec.SCHEMA_VERSION }
                ?.let { ChatsLoadProblem(newerSchemaVersion = it) }
            return ConversationFileCodec.Decoded(envelope.conversations, problem)
        } catch (_: SerializationException) {
            // Damaged files still get the established per-chat/per-message salvage path below.
        } catch (_: IOException) {
            return ConversationFileCodec.Decoded(emptyList(), ChatsLoadProblem(unreadable = true))
        } catch (_: StackOverflowError) {
            return limitedRecovery()
        } catch (_: OutOfMemoryError) {
            // Do not try another allocation-heavy decoder or permit a blank snapshot to erase the original.
            return limitedRecovery()
        }
        // Recovery builds a JSON tree; unlike normal typed streaming, bound its extra allocations explicitly.
        if (storeFile.length() > MAX_RECOVERY_TREE_BYTES) return limitedRecovery()
        val raw = try {
            storeFile.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
        return if (raw == null) {
            ConversationFileCodec.Decoded(emptyList(), ChatsLoadProblem(unreadable = true))
        } else {
            ConversationFileCodec.decode(raw, json)
        }
    }

    private fun limitedRecovery() = ConversationFileCodec.Decoded(emptyList(),
        ChatsLoadProblem(unreadable = true, recoveryLimited = true))

    /** Keep the primary in place if copying fails; a rename can strand salvaged chats across a restart. */
    private fun preserveDamagedPrimary(): Boolean {
        // Reading without making changes must not add a full history-sized backup on every launch.
        val existing = storageDir.listFiles { file -> file.name.startsWith(KEPT_PREFIX) && file.isFile }.orEmpty()
        if (existing.any { kept -> runCatching { sameContents(storeFile, kept) }.getOrDefault(false) }) return true
        val kept = File(storageDir, "$KEPT_PREFIX${clock()}.json").toPath()
        return runCatching {
            if (copyFile != null) copyFile.invoke(storeFile.toPath(), kept) else Files.copy(storeFile.toPath(), kept)
        }.isSuccess
    }

    /** Bounded-memory byte comparison: a recovery copy only counts if it holds the exact original. */
    private fun sameContents(primary: File, kept: File): Boolean {
        if (primary.length() != kept.length()) return false
        primary.inputStream().buffered().use { left ->
            kept.inputStream().buffered().use { right ->
                val a = ByteArray(8192)
                val b = ByteArray(8192)
                while (true) {
                    val size = left.read(a)
                    if (size < 0) return right.read() < 0
                    var offset = 0
                    while (offset < size) {
                        val count = right.read(b, offset, size - offset)
                        if (count < 0) return false
                        offset += count
                    }
                    for (i in 0 until size) if (a[i] != b[i]) return false
                }
            }
        }
    }

    override fun lastLoadProblem(): ChatsLoadProblem? = loadProblem

    override suspend fun deleteKeptCopies() {
        mutex.withLock {
            withContext(ioDispatcher) {
                if (Files.notExists(storageDir.toPath())) return@withContext
                val copies = storageDir.listFiles { file ->
                    file.name.startsWith(KEPT_PREFIX) || file.name == "conversations.json.tmp" ||
                        (file.name.startsWith("conversations.json.") && file.name.endsWith(".tmp"))
                } ?: throw IOException("Cannot list chat recovery copies")
                val attempts = DeletionAttempts()
                copies.forEach { file -> attempts.run { Files.deleteIfExists(file.toPath()) } }
                attempts.finish()
            }
        }
    }

    private companion object {
        const val KEPT_PREFIX = "conversations.unreadable-"
        const val MAX_RECOVERY_TREE_BYTES = 2L * 1024 * 1024
    }

    override suspend fun saveConversations(conversations: List<Conversation>) {
        mutex.withLock {
            withContext(ioDispatcher) {
                if (!checkedExistingPrimary) {
                    if (storeFile.exists()) {
                        val decoded = decodeExistingPrimary()
                        newerSchemaVersion = decoded.problem?.newerSchemaVersion
                        if (decoded.problem != null) {
                            unpreservedDamagedPrimary = true
                            loadProblem = decoded.problem.copy(preservationFailed = true)
                        }
                    }
                    checkedExistingPrimary = true
                }
                if (newerSchemaVersion != null) {
                    throw IOException("Cannot replace chats from newer schema $newerSchemaVersion")
                }
                if (loadProblem?.recoveryLimited == true) throw IOException("Cannot replace chats requiring bounded recovery")
                if (unpreservedDamagedPrimary) {
                    // Retry when the device can write again, without losing the original bytes.
                    if (!preserveDamagedPrimary()) {
                        throw IOException("Cannot overwrite damaged conversations before preserving them")
                    }
                    unpreservedDamagedPrimary = false
                    loadProblem = loadProblem?.copy(preservationFailed = false)
                }
                if (!storageDir.exists()) {
                    storageDir.mkdirs()
                }
                writeSnapshot(conversations)
            }
        }
    }

    override suspend fun resetForPrivacy(conversations: List<Conversation>) = mutex.withLock {
        withContext(ioDispatcher) {
            // Only this explicit destructive operation may replace a protected history.
            // Keep every guard intact if the atomic replacement fails.
            writeSnapshot(conversations)
            newerSchemaVersion = null
            loadProblem = null
            unpreservedDamagedPrimary = false
            checkedExistingPrimary = true
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun writeSnapshot(conversations: List<Conversation>) {
        val snapshot = ConversationEnvelope(ConversationFileCodec.SCHEMA_VERSION,
            conversations.sortedByDescending { it.updatedAtEpochMs })
        if (replaceFile != null) SafeFileReplace.writeStream(storeFile, replaceFile) { json.encodeToStream(snapshot, it) }
        else SafeFileReplace.writeStream(storeFile) { json.encodeToStream(snapshot, it) }
    }
}
