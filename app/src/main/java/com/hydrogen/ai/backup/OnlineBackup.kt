package com.hydrogen.ai.backup

import android.content.Context
import com.hydrogen.ai.data.BackupNotice
import com.hydrogen.ai.data.ChatBackupCodec
import com.hydrogen.ai.data.ChatBackupFile
import com.hydrogen.ai.mcp.KeystoreMcpVault
import com.hydrogen.ai.mcp.McpVault
import com.hydrogen.ai.model.Conversation
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Everything here is secret, and is kept encrypted. The backup password is not in it, only the key made from it. */
@Serializable
internal data class SavedFolder(
    val address: String, val user: String, val password: String,
    val salt: String, val rounds: Int, val key: String,
    val lastAt: Long? = null, val lastPrint: String? = null
) {
    override fun toString() = "SavedFolder"
}

internal enum class BackupCopy(val file: String) {
    LATEST("orbit-chats.orbitbackup"), EARLIER("orbit-chats-earlier.orbitbackup")
}

internal sealed interface OnlineNote {
    data class Folder(val trouble: FolderTrouble) : OnlineNote
    data class Chats(val notice: BackupNotice) : OnlineNote
    data object Address : OnlineNote
    data object Saved : OnlineNote
    data object NotVerified : OnlineNote
    data object NoneYet : OnlineNote
    data object NotABackup : OnlineNote
    data object Newer : OnlineNote
    data object WrongPassword : OnlineNote
    data object Storage : OnlineNote
}

internal data class OnlineBackupState(
    val loaded: Boolean = false,
    val address: String? = null,
    val lastAt: Long? = null,
    val busy: Boolean = false,
    val note: OnlineNote? = null,
    /** The latest backup there was not made by this phone, so replacing it needs a yes. */
    val unknownThere: Boolean = false,
    /** This backup was sealed with another password, which has to be typed. */
    val asksFor: BackupCopy? = null
)

/**
 * Chat backups in a folder of the person's own server, sealed on this phone before they leave it. Nothing runs by itself:
 * every request starts with a tap. The folder holds the latest backup and the one before it.
 */
internal class OnlineBackup(
    private val vault: McpVault,
    private val clock: () -> Long = System::currentTimeMillis,
    private val rounds: Int = SealedBackup.ROUNDS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _state = MutableStateFlow(OnlineBackupState())
    val state: StateFlow<OnlineBackupState> = _state.asStateFlow()
    private val lock = Mutex()
    private var saved: SavedFolder? = null

    /** Survives closing the screen, so a half-finished backup isn't cut off. */
    fun start(work: suspend OnlineBackup.() -> Unit) { scope.launch { work() } }

    suspend fun load() = lock.withLock {
        if (_state.value.loaded) return@withLock
        show(withContext(Dispatchers.IO) { vault.read() }?.let { runCatching { Json.decodeFromString<SavedFolder>(it) }.getOrNull() })
    }

    private fun show(value: SavedFolder?) {
        saved = value
        _state.update { it.copy(loaded = true, address = value?.address, lastAt = value?.lastAt) }
    }

    private suspend fun keep(value: SavedFolder) {
        withContext(Dispatchers.IO) { vault.write(Json.encodeToString(SavedFolder.serializer(), value)) }
        show(value)
    }

    /** Checks the sign-in with one read, then keeps the folder. */
    suspend fun connect(address: String, user: String, password: String, secret: String): Boolean = work {
        val url = WebDavFolder.address(address) ?: return@work OnlineNote.Address
        WebDavFolder(url, user.trim(), password).read(BackupCopy.LATEST.file)
        val key = withContext(Dispatchers.Default) { SealedBackup.newKey(secret, rounds) }
        keep(SavedFolder(url.toString(), user.trim(), password, key.salt.text(), key.rounds, key.bytes.text()))
        null
    }

    /** Forgets the folder on this phone. The backups in it stay. */
    suspend fun disconnect() = work {
        withContext(Dispatchers.IO) { vault.clear() }
        show(null)
        null
    }

    /** For **Delete all local data**. */
    @Throws(IOException::class)
    suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) { vault.clear() }
        saved = null
        _state.value = OnlineBackupState(loaded = true)
    }

    /** Copies the latest backup aside, then replaces it, and reads each one back. [replace] is a yes to [OnlineBackupState.unknownThere]. */
    suspend fun save(chats: List<Conversation>?, replace: Boolean = false): Boolean = work {
        val folder = saved ?: return@work OnlineNote.Storage
        if (chats == null) return@work OnlineNote.Chats(BackupNotice.CHATS_UPDATING)
        val now = clock()
        val file = when (val made = withContext(Dispatchers.Default) { ChatBackupCodec.prepare(chats, now) }) {
            is ChatBackupFile.Failure -> return@work OnlineNote.Chats(made.notice)
            is ChatBackupFile.Ready -> withContext(Dispatchers.Default) { made.open().use { SealedBackup.seal(it, folder.sealKey()) } }
        }
        // Past this, the copy could be written but never read back.
        if (file.size > WebDavFolder.MAX_BYTES) return@work OnlineNote.Chats(BackupNotice.TOO_LARGE)
        val remote = folder.remote()
        val latest = remote.read(BackupCopy.LATEST.file)
        val worth = latest != null && withContext(Dispatchers.Default) { worthKeeping(latest.bytes, folder.sealKey()) }
        if (latest != null && worth && !replace && fingerprint(latest.bytes) != folder.lastPrint) {
            _state.update { it.copy(unknownThere = true) }
            return@work null
        }
        if (latest != null && worth && !remote.writeAndCheck(BackupCopy.EARLIER, latest.bytes, remote.read(BackupCopy.EARLIER.file))) {
            return@work OnlineNote.NotVerified
        }
        if (!remote.writeAndCheck(BackupCopy.LATEST, file, latest)) return@work OnlineNote.NotVerified
        keep(folder.copy(lastAt = now, lastPrint = fingerprint(file)))
        OnlineNote.Saved
    }

    /** False for what an upload that broke off left behind. It must never take the place of the good backup before it. */
    private fun worthKeeping(bytes: ByteArray, own: SealedBackup.Key): Boolean = try {
        if (SealedBackup.fits(bytes, own)) SealedBackup.check(bytes, own)
        true
    } catch (_: SealedBackup.Locked) {
        false
    } catch (_: SealedBackup.NotABackup) {
        bytes.isNotEmpty() && !String(bytes, 0, minOf(bytes.size, 7), Charsets.ISO_8859_1).let("ORBITBK"::startsWith)
    } catch (_: SealedBackup.Newer) {
        true
    }

    private suspend fun WebDavFolder.writeAndCheck(copy: BackupCopy, bytes: ByteArray, over: WebDavFolder.Found?): Boolean {
        write(copy.file, bytes, over)
        return read(copy.file)?.bytes.contentEquals(bytes)
    }

    /** The opened backup, or null with a note or a question for its password. Restoring it is the caller's next step. */
    suspend fun fetch(copy: BackupCopy, password: String? = null): ByteArray? {
        var opened: ByteArray? = null
        work {
            val folder = saved ?: return@work OnlineNote.Storage
            val sealed = folder.remote().read(copy.file)?.bytes ?: return@work OnlineNote.NoneYet
            val own = folder.sealKey()
            val key = when {
                SealedBackup.fits(sealed, own) -> own
                password != null -> withContext(Dispatchers.Default) { SealedBackup.keyFor(sealed, password) }
                else -> {
                    _state.update { it.copy(asksFor = copy) }
                    return@work null
                }
            }
            try {
                opened = withContext(Dispatchers.Default) { SealedBackup.open(sealed, key, ChatBackupCodec.MAX_BACKUP_BYTES) }
            } catch (locked: SealedBackup.Locked) {
                if (password != null) _state.update { it.copy(asksFor = copy) }
                throw locked
            }
            null
        }
        return opened
    }

    fun dismissQuestions() = _state.update { it.copy(unknownThere = false, asksFor = null) }

    /** One thing at a time. A second tap while something runs does nothing. True when nothing went wrong. */
    private suspend fun work(step: suspend () -> OnlineNote?): Boolean {
        if (!lock.tryLock()) return false
        _state.update { it.copy(busy = true, note = null, unknownThere = false, asksFor = null) }
        var note: OnlineNote? = null
        try {
            note = step()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (problem: FolderProblem) {
            note = OnlineNote.Folder(problem.trouble)
        } catch (_: SealedBackup.Newer) {
            note = OnlineNote.Newer
        } catch (_: SealedBackup.Locked) {
            note = OnlineNote.WrongPassword
        } catch (_: SealedBackup.NotABackup) {
            note = OnlineNote.NotABackup
        } catch (_: IOException) {
            note = OnlineNote.Storage
        } catch (_: OutOfMemoryError) {
            note = OnlineNote.Chats(BackupNotice.OUT_OF_MEMORY)
        } finally {
            _state.update { it.copy(busy = false, note = note) }
            lock.unlock()
        }
        return note == null || note == OnlineNote.Saved
    }

    private fun SavedFolder.remote() = WebDavFolder(checkNotNull(WebDavFolder.address(address)), user, password)
    private fun SavedFolder.sealKey() = SealedBackup.Key(salt.bytes(), rounds, key.bytes())
    private fun ByteArray.text() = Base64.getEncoder().encodeToString(this)
    private fun String.bytes() = Base64.getDecoder().decode(this)
    private fun fingerprint(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).text()

    companion object {
        const val MIN_SECRET = 10

        fun open(context: Context) = OnlineBackup(KeystoreMcpVault(context, "orbit_online_backup"))
    }
}
