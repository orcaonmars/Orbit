package com.hydrogen.ai.desktop

import com.hydrogen.ai.data.SafeFileReplace
import com.hydrogen.ai.model.Conversation
import java.io.File
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/** One chat the owner chose. [revision] and [digest] name the last version both sides had. */
@Serializable
internal data class ChatLink(val chat: String, val revision: String? = null, val digest: String? = null, val title: String? = null,
    /** Turned off or deleted on this phone, so the PC's list doesn't bring it back. */
    val stopped: Boolean = false)

/** Off until the owner turns it on, and only for the PC that was paired then. Holds no words of any chat. */
@Serializable
internal data class ChatSyncRecord(val on: Boolean = false, val pc: String = "", val links: List<ChatLink> = emptyList())

internal interface ChatSyncStore {
    suspend fun load(): ChatSyncRecord
    suspend fun save(record: ChatSyncRecord)
}

internal class FileChatSyncStore(private val file: File, private val io: CoroutineDispatcher = Dispatchers.IO) : ChatSyncStore {
    private val json = Json { ignoreUnknownKeys = true }
    /** An unreadable file means off. Nothing syncs until the owner turns it on again. */
    override suspend fun load() = withContext(io) {
        runCatching { json.decodeFromString<ChatSyncRecord>(file.readText()) }.getOrDefault(ChatSyncRecord())
    }
    override suspend fun save(record: ChatSyncRecord) = withContext(io) {
        SafeFileReplace.writeText(file, json.encodeToString(ChatSyncRecord.serializer(), record))
    }

    companion object {
        const val NAME = "orbit_chat_sync.json"
    }
}

/** The PC side of the link, as far as chats go. */
internal interface SyncPc {
    suspend fun follow(): List<SyncedChat>
    suspend fun read(chat: String): SyncedView
    suspend fun save(chat: String, base: String?, title: String, messages: JsonArray): SyncReceipt
}

/** The phone's chats. */
internal interface SyncChats {
    /** Null until the saved chats are loaded, so an empty start never looks like deleted chats. */
    fun all(): List<Conversation>?
    fun busy(chat: String): Boolean
    /** Stores [next] and any [conflict] together only while the chat is still exactly [seen]; null means it must not exist yet. */
    suspend fun save(seen: Conversation?, next: Conversation, conflict: Conversation? = null): Boolean
}

internal enum class SyncState { OFF, CONNECTING, ON, OFF_ON_PC, UPDATE_PC, OFFLINE }

/** [refused] names chosen chats the PC doesn't take: not chosen there any more, or too long. */
internal data class ChatSyncView(val on: Boolean = false, val state: SyncState = SyncState.OFF,
    val chosen: Set<String> = emptySet(), val refused: Set<String> = emptySet())

/** What the PC's event says. A null list means the owner turned sync off there. */
internal fun JsonObject.syncEvent(): Result<List<SyncedChat>?>? =
    if (get("event")?.toString() != "\"chats\"") null else runCatching { get("chats")?.syncedChats() }

private const val PC_OFF = "denied"

/** Keeps chosen chats the same on this phone and one paired PC while Pagoda is open. */
internal class ChatSync(
    private val chats: SyncChats,
    private val store: ChatSyncStore,
    private val compute: CoroutineContext = Dispatchers.Default,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private val shown = MutableStateFlow(ChatSyncView())
    val view = shown.asStateFlow()
    private val lock = Mutex()
    private var record: ChatSyncRecord? = null
    // Disconnects outstanding reads, writes and retries even after a quick off/on for the same PC.
    private var generation = 0L
    private fun active(session: Long) = generation == session && record?.on == true
    private val refused = mutableSetOf<String>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    /** Ends a pause between two attempts when the owner uses the switch. */
    private val switched = Channel<Unit>(Channel.CONFLATED)
    private val digests = HashMap<String, Pair<Conversation, String>>()

    /** Something changed on the phone. */
    fun changed() { wake.trySend(Unit) }

    private suspend fun current() = record ?: store.load().also { record = it; show(it) }

    private fun show(next: ChatSyncRecord, state: SyncState = shown.value.state) {
        shown.value = ChatSyncView(next.on, if (next.on) state else SyncState.OFF,
            next.links.filterNot { it.stopped }.mapTo(mutableSetOf()) { it.chat }, refused.toSet())
    }

    private fun state(value: SyncState) { record?.let { show(it, value) } }

    private suspend fun edit(session: Long? = null, change: (ChatSyncRecord) -> ChatSyncRecord) = lock.withLock {
        if (session != null && !active(session)) return@withLock
        val before = current()
        val next = change(before)
        if (next != before) {
            store.save(next)
            if (next.on != before.on || next.pc != before.pc) {
                generation++
                refused.clear()
                digests.clear()
            }
            record = next
        }
        show(next)
        if (before.on && next.on && next.pc != before.pc) changed()
    }

    /** The owner still wants this chat's words to travel. Asked again right before they do. */
    private fun wanted(session: Long, chat: String) = record?.let { now -> active(session) && now.links.none { it.chat == chat && it.stopped } } == true

    suspend fun load() { lock.withLock { current() } }

    /** [pc] names the pairing the owner is looking at. Another PC starts with nothing chosen. */
    suspend fun turnOn(pc: String) {
        val here = chats.all()?.mapTo(mutableSetOf()) { it.id }
        edit { old ->
            // Turning it on again also brings back chats that were deleted here but are still chosen on the PC.
            if (old.pc != pc) ChatSyncRecord(true, pc) else old.copy(on = true, links = old.links.filter { !it.stopped || here == null || it.chat in here })
        }
        switched.trySend(Unit)
    }

    suspend fun turnOff() { edit { it.copy(on = false) }; changed(); switched.trySend(Unit) }

    /** The pairing or everything on this phone is being deleted. */
    suspend fun clear() { edit { ChatSyncRecord() }; changed(); switched.trySend(Unit) }

    suspend fun choose(chat: String, sync: Boolean) = choose(chat, sync, null)

    private suspend fun choose(chat: String, sync: Boolean, session: Long?) {
        edit(session) { old ->
            // Choosing starts over: compare with what the PC has now, or offer the chat as new.
            old.copy(links = old.links.filterNot { it.chat == chat } + ChatLink(chat, stopped = !sync))
        }
        if (session != null && !active(session)) return
        refused.remove(chat)
        record?.let { show(it) }
        changed()
    }

    private suspend fun keep(session: Long, link: ChatLink) = edit(session) { old ->
        // The owner may have stopped this chat while its words were on their way.
        val stopped = old.links.firstOrNull { it.chat == link.chat }?.stopped ?: false
        old.copy(links = old.links.filterNot { it.chat == link.chat } + link.copy(stopped = stopped))
    }

    /** Connects while the owner has sync on. [connect] opens the link to the paired PC and closes it when the block ends. */
    suspend fun run(paired: suspend () -> String?, connect: suspend (Channel<List<SyncedChat>?>, suspend (DeskInfo, SyncPc) -> Unit) -> Unit) {
        load()
        var failures = 0
        while (true) {
            if (record?.on != true) { switched.receive(); failures = 0; continue }
            val session = generation
            if (failures == 0) state(SyncState.CONNECTING)
            try {
                if (paired() != record?.pc) {
                    // A choice made for one PC never carries over to another.
                    edit(session) { it.copy(on = false) }
                    continue
                }
                if (!active(session)) continue
                val events = Channel<List<SyncedChat>?>(Channel.CONFLATED)
                connect(events) { info, link ->
                    // The vault can change between checking the pairing and opening the link.
                    if (!active(session)) return@connect
                    if (paired() != record?.pc) {
                        edit(session) { it.copy(on = false) }
                        return@connect
                    }
                    if (!active(session)) return@connect
                    failures = 0
                    if (!info.chatSync) throw DeskRefusal("Update Pagoda on your PC to sync chats.", "unsupported")
                    serve(link, events)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (refusal: DeskRefusal) {
                if (active(session)) state(when (refusal.code) { PC_OFF -> SyncState.OFF_ON_PC; "unsupported" -> SyncState.UPDATE_PC; else -> SyncState.OFFLINE })
            } catch (_: Exception) {
                if (active(session)) state(SyncState.OFFLINE)
            }
            if (!active(session)) { failures = 0; continue }
            withTimeoutOrNull(minOf(60_000L, 5_000L shl minOf(failures++, 4))) { switched.receive() }
        }
    }

    /** Returns when the owner turns sync off on the phone. Throws the PC's refusal when it is off there. */
    suspend fun serve(pc: SyncPc, events: Channel<List<SyncedChat>?>) {
        val session = generation
        if (!active(session)) return
        var list: List<SyncedChat>? = pc.follow()
        while (active(session)) {
            state(SyncState.ON)
            var tries = 0
            // A conflict means the PC moved on in the meantime: read its list again and combine once more.
            while (reconcile(pc, checkNotNull(list), session) && active(session) && tries++ < 3) list = pc.follow()
            if (!active(session)) return
            list = select {
                events.onReceive { it ?: throw DeskRefusal("Chat sync is off on your PC.", PC_OFF) }
                wake.onReceive { list }
            }
        }
    }

    private suspend fun digest(chat: Conversation): String {
        digests[chat.id]?.let { (seen, value) -> if (seen === chat) return value }
        return withContext(compute) { ChatSyncRules.digest(chat) }.also { digests[chat.id] = chat to it }
    }

    /** One pass over the chosen chats. True when the PC changed while it ran. */
    internal suspend fun reconcile(pc: SyncPc, list: List<SyncedChat>, session: Long = generation): Boolean {
        if (!active(session)) return false
        val here = chats.all()?.associateBy { it.id } ?: return false
        val offered = list.associateBy { it.id }
        val known = checkNotNull(record).links.associateBy { it.chat }
        var again = false
        for (link in known.values) {
            if (link.stopped || !wanted(session, link.chat)) continue
            val chat = here[link.chat]
            if (chat == null) choose(link.chat, false, session)
            else if (!chat.temporary && !chats.busy(chat.id)) again = sync(session, pc, link, chat, offered[link.chat]) || again
        }
        for (chat in list) {
            if (chat.id in known || !wanted(session, chat.id)) continue
            val own = here[chat.id]
            if (own == null) receive(session, pc, chat)
            else if (!own.temporary && !chats.busy(own.id)) again = sync(session, pc, ChatLink(chat.id), own, chat) || again
        }
        return again
    }

    private suspend fun receive(session: Long, pc: SyncPc, offered: SyncedChat) {
        val theirs = guarded(session, offered.id) { pc.read(offered.id) } ?: return
        val now = clock()
        val incoming = Conversation(id = offered.id, title = theirs.title, createdAtEpochMs = now, updatedAtEpochMs = now)
        val chat = merge(session, incoming, theirs)?.current ?: return
        if (wanted(session, offered.id) && chats.save(null, chat)) keep(session, ChatLink(chat.id, theirs.revision, digest(chat), chat.title))
    }

    private suspend fun sync(session: Long, pc: SyncPc, link: ChatLink, chat: Conversation, offered: SyncedChat?): Boolean {
        val digest = digest(chat)
        if (!wanted(session, chat.id)) return false
        val changedHere = digest != link.digest
        // Not offered: the owner unticked or deleted it on the PC. Both copies stay as they are.
        if (offered == null) {
            if (link.revision == null) return push(session, pc, link, chat, null)
            refuse(chat.id)
            return false
        }
        if (offered.revision == link.revision) {
            if (changedHere) return push(session, pc, link, chat, link.revision)
            accept(chat.id)
            return false
        }
        val theirs = guarded(session, link.chat) { pc.read(link.chat) } ?: return false
        val (merged, conflict) = merge(session, chat, theirs, link.takeIf { changedHere }) ?: return false
        // The chat changed in the meantime, or the phone couldn't save. Its next change tries again.
        if (!wanted(session, chat.id) || (merged !== chat && !chats.save(chat, merged, conflict))) return false
        if (changedHere && !ChatSyncRules.matches(merged, theirs)) return push(session, pc, link, merged, theirs.revision)
        keep(session, link.copy(revision = theirs.revision, digest = digest(merged), title = merged.title))
        return false
    }

    /** True on a conflict: the PC saved nothing, because it has something newer. */
    private suspend fun push(session: Long, pc: SyncPc, link: ChatLink, chat: Conversation, base: String?): Boolean {
        val messages = withContext(compute) { ChatSyncRules.wire(chat) }
        if (!wanted(session, chat.id)) return false
        if (messages == null) { refuse(chat.id); return false }
        val receipt = guarded(session, chat.id) { pc.save(chat.id, base, ChatSyncRules.title(chat), messages) } ?: return false
        if (receipt.conflict) return true
        keep(session, link.copy(revision = receipt.revision, digest = digest(chat), title = chat.title))
        return false
    }

    private suspend fun merge(session: Long, chat: Conversation, theirs: SyncedView, base: ChatLink? = null): ChatMerge? = try {
        withContext(compute) { ChatSyncRules.combine(chat, theirs, clock(), base) }
    } catch (_: IllegalArgumentException) {
        // A message that changed sides. Both copies stay as they are.
        if (wanted(session, chat.id)) refuse(chat.id)
        null
    }

    private fun refuse(chat: String) { if (refused.add(chat)) record?.let { show(it) } }
    private fun accept(chat: String) { if (refused.remove(chat)) record?.let { show(it) } }

    /** A refusal about one chat doesn't stop the others. The next change tries again. */
    private suspend fun <T> guarded(session: Long, chat: String, work: suspend () -> T): T? = try {
        work().takeIf { wanted(session, chat) }?.also { accept(chat) }
    } catch (refusal: DeskRefusal) {
        // Busy or just unticked on the PC: its next list says when to look again.
        if (wanted(session, chat) && (refusal.code == PC_OFF || refusal.code == "bad-request")) refuse(chat)
        null
    } catch (_: IllegalArgumentException) {
        if (wanted(session, chat)) refuse(chat)
        null
    }

    companion object {
        /** Opens the saved pairing for one connection. The pairing's keys are gone from memory once it is up. */
        suspend fun connect(vault: DeskStorage, events: Channel<List<SyncedChat>?>, use: suspend (DeskInfo, SyncPc) -> Unit) {
            val expected = vault.generation
            val pair = withContext(Dispatchers.IO) { vault.load() } ?: throw IOException("Not paired")
            try {
                DeskClient().use { client ->
                    client.run(pair.target, pair.identity, offer = null, onEvent = { event ->
                        event.syncEvent()?.let { events.trySend(it.getOrThrow()) }
                    }) { info ->
                        pair.close()
                        if (vault.generation != expected) throw IOException("The pairing changed")
                        use(info, client)
                        throw Finished()
                    }
                }
            } catch (_: Finished) {
                // The owner turned sync off. Leaving run() closed the connection.
            } finally {
                pair.close()
            }
        }

        private class Finished : Exception()
    }
}
