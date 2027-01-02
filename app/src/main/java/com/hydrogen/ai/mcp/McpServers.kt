package com.hydrogen.ai.mcp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.hydrogen.ai.data.profileKeyAlias
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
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
import kotlinx.serialization.json.JsonObject

/** What Pagoda does when a model wants to use a tool. */
enum class ToolChoice { ASK, ALLOW, DENY }

@Serializable
data class SavedTool(
    val name: String,
    val title: String? = null,
    val description: String = "",
    val inputSchema: JsonObject,
    val choice: ToolChoice = ToolChoice.ASK
)

/** One tool server. [key] was typed by the person; [signIn] came from the browser. Only one of them is ever sent. */
@Serializable
data class McpServer internal constructor(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    internal val key: String? = null,
    internal val signIn: McpSignIn? = null,
    val tools: List<SavedTool> = emptyList()
) {
    val signedIn: Boolean get() = signIn != null
    val hasKey: Boolean get() = key != null
    /** Keeps keys out of logs and crash reports. */
    override fun toString() = "McpServer($id)"
}

@Serializable
internal data class SavedServers(val servers: List<McpServer> = emptyList(), val pending: PendingSignIn? = null)

/** One encrypted text. */
interface McpVault {
    fun read(): String?
    @Throws(IOException::class) fun write(text: String)
    @Throws(IOException::class) fun clear()
}

sealed interface McpNote {
    data class Server(val trouble: McpTrouble) : McpNote
    data class SignIn(val trouble: SignInTrouble) : McpNote
    data object Storage : McpNote
}

/** [busy] holds the servers being checked or signed in to. [notes] says what last went wrong with a server. */
data class McpState(
    val loaded: Boolean = false,
    val servers: List<McpServer> = emptyList(),
    val busy: Set<String> = emptySet(),
    val notes: Map<String, McpNote> = emptyMap()
)

/** The tool servers of the open profile. Addresses can hold secrets too, so the whole list is kept encrypted. */
class McpServers internal constructor(
    private val vault: McpVault,
    private val oauth: McpOAuth,
    private val limits: McpLimits = McpLimits(),
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
) {
    private val _state = MutableStateFlow(McpState())
    val state: StateFlow<McpState> = _state.asStateFlow()
    private val lock = Mutex()
    private val refreshing = Mutex()
    private var saved: SavedServers? = null

    suspend fun load() { lock.withLock { current() } }

    private suspend fun current(): SavedServers = saved ?: withContext(Dispatchers.IO) {
        // A list that can't be read, such as after Android lost the key, starts empty.
        vault.read()?.let { runCatching { json.decodeFromString<SavedServers>(it) }.getOrNull() } ?: SavedServers()
    }.also(::show)

    private fun show(value: SavedServers) {
        saved = value
        _state.update { it.copy(loaded = true, servers = value.servers, notes = it.notes.filterKeys { id -> value.servers.any { s -> s.id == id } }) }
    }

    /** Saves before it shows, so the screen never claims a choice that would be gone after a restart. */
    private suspend fun change(edit: (SavedServers) -> SavedServers): SavedServers = lock.withLock {
        val before = current()
        val after = edit(before)
        if (after != before) {
            withContext(Dispatchers.IO) { vault.write(json.encodeToString(SavedServers.serializer(), after)) }
            show(after)
        }
        after
    }

    private suspend fun edit(id: String, edit: (McpServer) -> McpServer) =
        change { all -> all.copy(servers = all.servers.map { if (it.id == id) edit(it) else it }) }

    private fun server(id: String) = saved?.servers?.firstOrNull { it.id == id }

    /** Adds a server and asks it for its tools. False when the address can't be used or nothing could be saved. */
    suspend fun add(address: String, name: String, key: String): Boolean {
        val url = mcpAddress(address) ?: return false
        val cleanKey = key.trim().removePrefix("Bearer ").trim()
        if (cleanKey.isNotEmpty() && !usableToken(cleanKey)) return false
        val id = UUID.randomUUID().toString()
        val server = McpServer(id, name.replace(Regex("[\\p{Cc}\\p{Cf}\\s]+"), " ").trim().take(MAX_NAME).ifEmpty { url.host }, address.trim(),
            key = cleanKey.ifEmpty { null })
        try {
            if (change { if (it.servers.size >= MAX_SERVERS) it else it.copy(servers = it.servers + server) }.servers.none { it.id == id }) return false
        } catch (_: IOException) {
            return false
        }
        check(id)
        return true
    }

    /** Connects and brings the tool list up to date. */
    suspend fun check(id: String) = work(id) {
        val server = server(id) ?: return@work
        val fresh = withMcpServer(server.url, tokenFor(server), limits) { tools() }
        edit(id) { it.copy(tools = merged(it.tools, fresh)) }
    }

    /** The page to open in the browser, or null when that didn't work and a note says why. */
    suspend fun beginSignIn(id: String): String? {
        var page: String? = null
        work(id) {
            val server = server(id) ?: return@work
            // The server says where to sign in when it is asked without a key.
            val hint = try {
                withMcpServer(server.url, null, limits) {}
                null
            } catch (problem: McpProblem) {
                if (problem.trouble == McpTrouble.UNREACHABLE) throw problem
                problem.signInHint
            }
            val (pending, address) = oauth.begin(id, server.url, hint)
            change { it.copy(pending = pending) }
            page = address
        }
        return page
    }

    /** [answer] is the address the browser opened. Any app or page can open one, so a stranger's is ignored. */
    suspend fun finishSignIn(answer: String) {
        load()
        val pending = saved?.pending?.takeIf { oauth.belongs(answer, it) } ?: return
        val id = pending.serverId
        work(id) {
            // Taken out first: one answer can be used once.
            change { it.copy(pending = null) }
            val server = server(id) ?: return@work
            val signIn = oauth.finish(answer, pending, server.url)
            edit(id) { it.copy(signIn = signIn) }
        }
        if (server(id)?.signedIn == true && _state.value.notes[id] == null) check(id)
    }

    suspend fun signOut(id: String) = work(id) { edit(id) { it.copy(signIn = null) } }
    suspend fun remove(id: String) = work(id) {
        change { all -> all.copy(servers = all.servers.filter { it.id != id }, pending = all.pending?.takeIf { it.serverId != id }) }
    }
    suspend fun setEnabled(id: String, enabled: Boolean) = work(id) { edit(id) { it.copy(enabled = enabled) } }
    suspend fun setChoice(id: String, tool: String, choice: ToolChoice) = work(id, quiet = true) {
        edit(id) { server -> server.copy(tools = server.tools.map { if (it.name == tool) it.copy(choice = choice) else it }) }
    }

    /** Runs a tool once. The caller has already asked the person when the tool's choice says so. */
    suspend fun call(id: String, tool: String, arguments: JsonObject): McpResult {
        load()
        val server = server(id)?.takeIf { it.enabled } ?: throw McpProblem(McpTrouble.NOT_FOUND)
        return withMcpServer(server.url, tokenFor(server), limits) { call(tool, arguments) }
    }

    /** For "Delete all local data". */
    suspend fun clear() = lock.withLock {
        withContext(Dispatchers.IO) { vault.clear() }
        show(SavedServers())
    }

    private suspend fun tokenFor(server: McpServer): String? {
        if (server.signIn == null) return server.key
        return refreshing.withLock {
            val signIn = server(server.id)?.signIn ?: return server.key
            if (!oauth.nearlyExpired(signIn) || signIn.refresh == null) return signIn.access
            val fresh = try {
                oauth.refresh(signIn, server.url)
            } catch (problem: SignInProblem) {
                throw McpProblem(if (problem.trouble == SignInTrouble.UNREACHABLE) McpTrouble.UNREACHABLE else McpTrouble.SIGN_IN)
            }
            // Only over the sign-in it came from: signing out meanwhile must stay signed out.
            edit(server.id) { if (it.signIn == signIn) it.copy(signIn = fresh) else it }
            fresh.access
        }
    }

    private suspend fun work(id: String, quiet: Boolean = false, block: suspend () -> Unit) {
        load()
        if (!quiet) _state.update { it.copy(busy = it.busy + id, notes = it.notes - id) }
        val note = try {
            block()
            null
        } catch (problem: McpProblem) {
            McpNote.Server(problem.trouble)
        } catch (problem: SignInProblem) {
            McpNote.SignIn(problem.trouble)
        } catch (_: IOException) {
            McpNote.Storage
        } finally {
            if (!quiet) _state.update { it.copy(busy = it.busy - id) }
        }
        if (note != null && server(id) != null) _state.update { it.copy(notes = it.notes + (id to note)) }
    }

    companion object {
        const val MAX_SERVERS = 20
        const val MAX_NAME = 40
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        fun open(context: Context) = McpServers(KeystoreMcpVault(context), McpOAuth(context.packageName + ":/tool-sign-in"))

        /** "Always allow" was given to the tool as it was. When the server changes what a tool says it does, Pagoda asks again. */
        internal fun merged(old: List<SavedTool>, fresh: List<McpTool>): List<SavedTool> = fresh.map { tool ->
            val before = old.firstOrNull { it.name == tool.name }
            val same = before?.description == tool.description && before.inputSchema == tool.inputSchema && before.title == tool.title
            val choice = if (before == null || (!same && before.choice == ToolChoice.ALLOW)) ToolChoice.ASK else before.choice
            SavedTool(tool.name, tool.title, tool.description, tool.inputSchema, choice)
        }
    }
}

internal class KeystoreMcpVault(context: Context, name: String = "orbit_tool_servers") : McpVault {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val alias = context.profileKeyAlias("${name}_key")

    override fun read(): String? = try {
        prefs.getString(LIST, null)?.split(':')?.let { (iv, data) ->
            val key = keystore().getKey(alias, null) as? SecretKey ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))) }
            cipher.doFinal(Base64.decode(data, Base64.NO_WRAP)).decodeToString()
        }
    } catch (_: Exception) {
        null
    }

    override fun write(text: String) {
        val packed = try {
            val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val data = cipher.doFinal(text.encodeToByteArray())
            Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
        } catch (error: GeneralSecurityException) {
            throw IOException(error)
        }
        if (!prefs.edit().putString(LIST, packed).commit()) throw IOException("Could not save the encrypted settings")
    }

    override fun clear() {
        try {
            keystore().run { if (containsAlias(alias)) deleteEntry(alias) }
        } catch (error: GeneralSecurityException) {
            throw IOException(error)
        } finally {
            if (!prefs.edit().clear().commit()) throw IOException("Could not delete the encrypted settings")
        }
    }

    private fun keystore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun key(): SecretKey = keystore().getKey(alias, null) as? SecretKey
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }

    private companion object {
        const val LIST = "servers"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/** Fire-and-forget from a screen, so closing the screen doesn't cut a check or a sign-in short. */
internal fun McpServers.start(work: suspend McpServers.() -> Unit) { scope.launch { work() } }
