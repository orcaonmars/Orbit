package com.hydrogen.ai.desktop

import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatSyncTest {
    private class Memory(var record: ChatSyncRecord = ChatSyncRecord()) : ChatSyncStore {
        override suspend fun load() = record
        override suspend fun save(record: ChatSyncRecord) { this.record = record }
    }

    private class Phone(vararg start: Conversation) : SyncChats {
        val list = start.toMutableList()
        var loaded = true
        val busy = mutableSetOf<String>()
        var beforeSave: () -> Unit = {}
        override fun all() = list.toList().takeIf { loaded }
        override fun busy(chat: String) = chat in busy
        override suspend fun save(seen: Conversation?, next: Conversation, conflict: Conversation?): Boolean {
            beforeSave()
            if (list.firstOrNull { it.id == next.id } !== seen) return false
            list.removeAll { it.id == next.id }
            if (conflict != null) list.add(conflict)
            list.add(0, next)
            return true
        }
        fun chat(id: String) = list.first { it.id == id }
        fun put(next: Conversation) { list.removeAll { it.id == next.id }; list.add(0, next) }
        fun say(id: String, message: String, text: String) = chat(id).let { put(it.copy(messages = it.messages + said(message, text))) }
    }

    /** Behaves like the PC: names a version, and saves only on top of the one it has. */
    private class Pc : SyncPc {
        class Chat(var title: String, var messages: List<SyncedMessage>)
        val chats = linkedMapOf<String, Chat>()
        val unchosen = mutableSetOf<String>()
        val calls = mutableListOf<String>()
        var beforeSave: () -> Unit = {}
        var beforeRead: suspend () -> Unit = {}
        var refusal: String? = null
        private fun revision(chat: Chat) = "%032x".format((chat.title to chat.messages.map { it.id to it.text }).hashCode().toLong() and 0xffffffffL)
        fun list() = chats.map { (id, chat) -> SyncedChat(id, chat.title, revision(chat)) }
        fun say(id: String, message: String, text: String) = chats.getValue(id).let {
            it.messages += SyncedMessage(message, if (message.startsWith("u")) MessageRole.USER else MessageRole.ASSISTANT, text)
        }
        override suspend fun follow(): List<SyncedChat> {
            calls += "follow"
            refusal?.let { throw DeskRefusal("no", it) }
            return list()
        }
        override suspend fun read(chat: String): SyncedView {
            calls += "read $chat"
            beforeRead()
            val found = chats[chat] ?: throw DeskRefusal("gone", "not-found")
            return SyncedView(chat, found.title, revision(found), found.messages)
        }
        override suspend fun save(chat: String, base: String?, title: String, messages: JsonArray): SyncReceipt {
            calls += "save $chat"
            beforeSave()
            if (chat in unchosen) throw DeskRefusal("no", "denied")
            val found = chats[chat]
            if (found == null && base != null) throw DeskRefusal("gone", "not-found")
            if (found != null && revision(found) != base) return SyncReceipt(revision(found), true)
            val words = messages.map { it.jsonObject }.map {
                SyncedMessage(it.string("id"), if (it.string("role") == "user") MessageRole.USER else MessageRole.ASSISTANT, it.string("text"))
            }
            chats[chat] = Chat(title, words)
            return SyncReceipt(revision(chats.getValue(chat)), false)
        }
        fun texts(id: String) = chats.getValue(id).messages.map { it.text }
    }

    private val garden = chatOf(said("u1", "Beans?"), said("a1", "In May.")).copy(id = "garden")
    private fun texts(chat: Conversation) = chat.messages.map { it.content }

    private suspend fun ready(phone: Phone, store: Memory = Memory(), vararg chosen: String): ChatSync {
        val sync = ChatSync(phone, store, EmptyCoroutineContext) { 50L }
        sync.turnOn("pc")
        chosen.forEach { sync.choose(it, true) }
        return sync
    }

    @Test fun nothingConnectsUntilTheOwnerTurnsItOn() = runTest {
        var connections = 0
        val sync = ChatSync(Phone(garden), Memory())
        val job = launch { sync.run({ "pc" }) { _, _ -> connections++; awaitCancellation() } }
        delay(600_000)
        sync.choose("garden", true)
        sync.changed()
        delay(600_000)
        assertEquals(0, connections)
        assertEquals(SyncState.OFF, sync.view.value.state)
        sync.turnOn("pc")
        delay(1)
        assertEquals(1, connections)
        job.cancelAndJoin()
    }

    @Test fun onlyChosenChatsTravel() = runTest {
        val pc = Pc()
        val sync = ready(Phone(garden, garden.copy(id = "private"), garden.copy(id = "hidden", temporary = true)), Memory(), "garden", "hidden")
        assertFalse(sync.reconcile(pc, pc.follow()))
        assertEquals(setOf("garden"), pc.chats.keys)
        assertEquals(listOf("follow", "save garden"), pc.calls)
    }

    @Test fun eachSideGetsWhatTheOtherAdded() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        sync.reconcile(pc, pc.list())
        pc.say("garden", "u2", "Peas?")
        sync.reconcile(pc, pc.list())
        assertEquals(listOf("Beans?", "In May.", "Peas?"), texts(phone.chat("garden")))
        phone.say("garden", "a2", "Earlier.")
        sync.reconcile(pc, pc.list())
        assertEquals(listOf("Beans?", "In May.", "Peas?", "Earlier."), pc.texts("garden"))
        // Nothing changed since: no words move.
        pc.calls.clear()
        sync.reconcile(pc, pc.list())
        assertEquals(emptyList<String>(), pc.calls)
    }

    @Test fun whenBothSidesWentOnThePcVersionShowsAndThePhonesIsKept() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        sync.reconcile(pc, pc.list())
        phone.say("garden", "u-phone", "From the phone")
        pc.say("garden", "u-pc", "From the PC")
        assertFalse(sync.reconcile(pc, pc.list()))
        assertEquals(listOf("Beans?", "In May.", "From the PC"), texts(phone.chat("garden")))
        assertEquals("From the phone", phone.chat("garden").messages.last().otherVersions.single().messages.single().content)
        assertEquals(listOf("Beans?", "In May.", "From the PC"), pc.texts("garden"))
        pc.calls.clear()
        sync.reconcile(pc, pc.list())
        assertEquals(emptyList<String>(), pc.calls)
    }

    @Test fun simultaneousEditsToTheSameMessageKeepThePhonesWordsInOneUnchosenCopy() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val store = Memory()
        val sync = ready(phone, store, "garden")
        sync.reconcile(pc, pc.list())
        phone.put(garden.copy(messages = garden.messages.map { if (it.id == "a1") it.copy(content = "In April.") else it }))
        pc.chats.getValue("garden").let { it.messages = it.messages.map { m -> if (m.id == "a1") m.copy(text = "In June.") else m } }
        assertFalse(sync.reconcile(pc, pc.list()))
        val restarted = ready(phone, store)
        assertFalse(restarted.reconcile(pc, pc.list()))
        assertEquals("In June.", texts(phone.chat("garden")).last())
        assertEquals(2, phone.list.size)
        val copy = phone.list.single { it.id != "garden" }
        assertTrue(copy.syncConflict)
        assertFalse(phone.chat("garden").syncConflict)
        assertEquals("In April.", texts(copy).last())
        assertEquals(setOf("garden"), restarted.view.value.chosen)
        assertEquals(setOf("garden"), pc.chats.keys)
        assertEquals("In June.", pc.texts("garden").last())
    }

    @Test fun simultaneousRenamesKeepBothFullTitles() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        sync.reconcile(pc, pc.list())
        val title = "Garden " + "a".repeat(73)
        phone.put(garden.copy(title = title))
        pc.chats.getValue("garden").title = "Balcony"
        sync.reconcile(pc, pc.list())
        assertEquals("Balcony", pc.chats.getValue("garden").title)
        assertEquals("Balcony", phone.chat("garden").title)
        assertEquals(title, phone.list.single { it.id != "garden" }.title)
    }

    @Test fun aPhoneEditAndPcRenameCombineWithoutMakingACopy() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        sync.reconcile(pc, pc.list())
        phone.put(garden.copy(messages = garden.messages.map { if (it.id == "u1") it.copy(content = "Peas?") else it }))
        pc.chats.getValue("garden").title = "Balcony"
        sync.reconcile(pc, pc.list())
        assertEquals("Balcony", phone.list.single().title)
        assertEquals("Peas?", texts(phone.list.single()).first())
        assertEquals("Peas?", pc.texts("garden").first())
    }

    @Test fun aConflictReadsAgainInsteadOfOverwriting() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        sync.reconcile(pc, pc.list())
        phone.put(phone.chat("garden").copy(title = "Phone title"))
        pc.beforeSave = { pc.beforeSave = {}; pc.say("garden", "u2", "Just now") }
        assertTrue(sync.reconcile(pc, pc.list()))
        assertFalse(sync.reconcile(pc, pc.list()))
        assertEquals("Phone title", pc.chats.getValue("garden").title)
        assertEquals("Just now", pc.texts("garden").last())
        assertEquals("Just now", texts(phone.chat("garden")).last())
    }

    @Test fun aChatChosenOnThePcArrivesOnceAndADeletedOneStaysDeleted() = runTest {
        val phone = Phone()
        val pc = Pc().apply { chats["fromPc"] = Pc.Chat("Trip", listOf(SyncedMessage("u1", MessageRole.USER, "Pack?"))) }
        val sync = ready(phone)
        sync.reconcile(pc, pc.list())
        sync.reconcile(pc, pc.list())
        assertEquals("Trip", phone.list.single().title)
        assertEquals(setOf("fromPc"), sync.view.value.chosen)
        phone.list.clear()
        sync.reconcile(pc, pc.list())
        sync.reconcile(pc, pc.list())
        assertTrue(phone.list.isEmpty())
        assertEquals(1, pc.chats.size)
        // Turning sync off and on again is how it comes back.
        sync.turnOff()
        sync.turnOn("pc")
        sync.reconcile(pc, pc.list())
        assertEquals("Trip", phone.list.single().title)
    }

    @Test fun anUnloadedHistoryIsNotADeletedOne() = runTest {
        val phone = Phone(garden)
        val sync = ready(phone, Memory(), "garden")
        phone.loaded = false
        phone.list.clear()
        sync.reconcile(Pc(), emptyList())
        assertEquals(setOf("garden"), sync.view.value.chosen)
    }

    @Test fun stoppingHereSendsNothingMoreAndChoosingAgainMakesNoCopy() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        sync.reconcile(pc, pc.list())
        sync.choose("garden", false)
        phone.say("garden", "u2", "Private")
        pc.say("garden", "u3", "From the PC")
        pc.calls.clear()
        sync.reconcile(pc, pc.list())
        assertEquals(emptyList<String>(), pc.calls)
        assertEquals("Private", texts(phone.chat("garden")).last())
        sync.choose("garden", true)
        sync.reconcile(pc, pc.list())
        assertEquals(1, pc.chats.size)
        assertEquals("From the PC", texts(phone.chat("garden")).last())
    }

    @Test fun turningItOffDuringAPassStopsTheRest() = runTest {
        val phone = Phone(garden, garden.copy(id = "second"))
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden", "second")
        pc.beforeSave = { pc.beforeSave = {}; runBlocking { sync.turnOff() } }
        sync.reconcile(pc, pc.list())
        assertEquals(listOf("save garden"), pc.calls)
    }

    @Test fun stoppingDuringAReadDropsTheResultAndAnOffPhoneDoesNotFollow() = runTest {
        val phone = Phone(garden)
        val sync = ready(phone, Memory(), "garden")
        val pc = Pc()
        sync.reconcile(pc, pc.list())
        phone.put(garden.copy(title = "From here"))
        pc.chats.getValue("garden").title = "From there"
        pc.beforeRead = { sync.choose("garden", false) }
        sync.reconcile(pc, pc.list())
        assertEquals("From here", phone.list.single().title)
        assertEquals("From there", pc.chats.getValue("garden").title)

        pc.chats["new"] = Pc.Chat("New", listOf(SyncedMessage("u1", MessageRole.USER, "Pack?")))
        pc.beforeRead = { sync.turnOff() }
        sync.reconcile(pc, pc.list())
        assertEquals("garden", phone.list.single().id)
        pc.calls.clear()
        sync.serve(pc, Channel(Channel.CONFLATED))
        assertTrue(pc.calls.isEmpty())
    }

    @Test fun oneRefusedChatIsNamedAndTheOthersGoOn() = runTest {
        val phone = Phone(garden, garden.copy(id = "second"))
        val pc = Pc().apply { unchosen += "garden" }
        val sync = ready(phone, Memory(), "garden", "second")
        sync.reconcile(pc, pc.list())
        assertEquals(setOf("second"), pc.chats.keys)
        assertEquals(setOf("garden"), sync.view.value.refused)
        // The owner stops syncing the other one on the PC. The phone keeps its copy and sends nothing.
        pc.chats.clear()
        pc.unchosen += "second"
        phone.say("second", "u2", "Still here")
        pc.calls.clear()
        sync.reconcile(pc, emptyList())
        assertEquals(setOf("garden", "second"), sync.view.value.refused)
        assertEquals(listOf("save garden"), pc.calls)
        assertEquals(2, phone.list.size)
    }

    @Test fun aChatThatCannotFitDoesNotEndTheConnection() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        sync.reconcile(pc, pc.list())
        pc.chats.getValue("garden").messages = listOf(SyncedMessage("u1", MessageRole.ASSISTANT, "Changed sides"))
        assertFalse(sync.reconcile(pc, pc.list()))
        assertEquals(setOf("garden"), sync.view.value.refused)
        assertEquals(texts(garden), texts(phone.chat("garden")))
    }

    @Test fun waitsForABusyChatAndNeverReplacesAMessageSentMeanwhile() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val store = Memory()
        val sync = ready(phone, store, "garden")
        sync.reconcile(pc, pc.list())
        pc.say("garden", "u2", "From the PC")
        phone.busy += "garden"
        pc.calls.clear()
        sync.reconcile(pc, pc.list())
        assertEquals(emptyList<String>(), pc.calls)
        phone.busy.clear()
        val before = store.record
        phone.beforeSave = { phone.beforeSave = {}; phone.say("garden", "u3", "Sent meanwhile") }
        sync.reconcile(pc, pc.list())
        assertEquals("Sent meanwhile", texts(phone.chat("garden")).last())
        assertEquals(before, store.record)
    }

    private fun TestScope.running(sync: ChatSync, pc: Pc, info: DeskInfo = DeskInfo("PC", "1", emptyList(), chatSync = true),
        paired: () -> String? = { "pc" }, connected: (Channel<List<SyncedChat>?>) -> Unit = {}) = launch {
        sync.run({ paired() }) { events, use -> connected(events); use(info, pc) }
    }

    @Test fun followsEventsAndSaysWhenThePcTurnedItOff() = runTest {
        val phone = Phone(garden)
        val pc = Pc()
        val sync = ready(phone, Memory(), "garden")
        lateinit var events: Channel<List<SyncedChat>?>
        val job = running(sync, pc) { events = it }
        delay(1)
        assertEquals(SyncState.ON, sync.view.value.state)
        pc.say("garden", "u2", "Peas?")
        events.send(pc.list())
        delay(1)
        assertEquals("Peas?", texts(phone.chat("garden")).last())
        pc.refusal = "denied"
        events.send(null)
        delay(1)
        assertEquals(SyncState.OFF_ON_PC, sync.view.value.state)
        pc.refusal = null
        delay(61_000)
        assertEquals(SyncState.ON, sync.view.value.state)
        job.cancelAndJoin()
    }

    @Test fun anOlderPcIsNamedAndAskedForNothing() = runTest {
        val pc = Pc()
        val sync = ready(Phone(garden), Memory(), "garden")
        val job = running(sync, pc, DeskInfo("PC", "1", emptyList()))
        delay(1)
        assertEquals(SyncState.UPDATE_PC, sync.view.value.state)
        assertEquals(emptyList<String>(), pc.calls)
        job.cancelAndJoin()
    }

    @Test fun aLostNetworkIsRetriedLessAndLessOftenAndTheSwitchEndsTheWait() = runTest {
        var attempts = 0
        val sync = ready(Phone(garden))
        val job = launch { sync.run({ "pc" }) { _, _ -> attempts++; throw IOException("offline") } }
        delay(1)
        assertEquals(SyncState.OFFLINE, sync.view.value.state)
        delay(600_000)
        assertTrue("$attempts", attempts in 10..15)
        val before = attempts
        sync.turnOff()
        delay(1)
        assertEquals(SyncState.OFF, sync.view.value.state)
        sync.turnOn("pc")
        delay(1)
        assertEquals(before + 1, attempts)
        job.cancelAndJoin()
    }

    @Test fun aLiveConnectionNeverSendsANewPairingsChoicesToThePreviousPc() = runTest {
        val sync = ready(Phone(garden))
        val previous = Pc()
        val next = Pc()
        var paired = "pc"
        val job = launch {
            sync.run({ paired }) { _, use ->
                use(DeskInfo("PC", "1", emptyList(), chatSync = true), if (paired == "pc") previous else next)
            }
        }
        delay(1)
        assertEquals(listOf("follow"), previous.calls)
        paired = "new"
        sync.turnOn(paired)
        sync.choose("garden", true)
        delay(1)
        job.cancelAndJoin()
        assertEquals(listOf("follow"), previous.calls)
        assertEquals(texts(garden), next.texts("garden"))
    }

    @Test fun aConflictRefreshCannotContinueWithADifferentPairingsChoices() = runTest {
        val phone = Phone(garden, garden.copy(id = "private"))
        val sync = ready(phone, Memory(), "garden")
        val old = Pc()
        old.beforeSave = { old.chats["garden"] = Pc.Chat("Old", emptyList()) }
        var calls = 0
        val connection = object : SyncPc by old {
            override suspend fun follow(): List<SyncedChat> {
                if (++calls == 2) {
                    sync.turnOn("replacement")
                    sync.choose("private", true)
                }
                return old.follow()
            }
        }
        val job = launch { sync.serve(connection, Channel(Channel.CONFLATED)) }
        delay(1)
        job.cancelAndJoin()
        assertEquals(listOf("follow", "save garden", "follow"), old.calls)
        assertEquals(setOf("private"), sync.view.value.chosen)
    }

    @Test fun anOldReadCannotImportAChatAfterSwitchingOrQuicklyRestartingSync() = runTest {
        for (replacement in listOf("other", "pc")) {
            val phone = Phone()
            val sync = ready(phone)
            val pc = Pc()
            pc.chats["old"] = Pc.Chat("Old", listOf(SyncedMessage("u1", MessageRole.USER, "old")))
            pc.beforeRead = { sync.turnOff(); sync.turnOn(replacement) }
            sync.reconcile(pc, pc.list())
            assertTrue(phone.list.isEmpty())
            assertTrue(sync.view.value.chosen.isEmpty())
        }
    }

    @Test fun aLateReceiptCannotChooseOrRefuseAChatForAnotherPc() = runTest {
        for (deny in listOf(false, true)) {
            val pc = Pc()
            if (deny) pc.unchosen += "garden"
            val store = Memory()
            val sync = ready(Phone(garden), store, "garden")
            pc.beforeSave = { runBlocking { sync.turnOn("replacement") } }
            sync.reconcile(pc, pc.list())
            assertEquals(ChatSyncRecord(true, "replacement"), store.record)
            assertTrue(sync.view.value.refused.isEmpty())
        }
    }

    @Test fun switchingPairingsClearsTheOldPcsRefusals() = runTest {
        val pc = Pc().apply { unchosen += "garden" }
        val sync = ready(Phone(garden), Memory(), "garden")
        sync.reconcile(pc, pc.list())
        assertEquals(setOf("garden"), sync.view.value.refused)
        sync.turnOn("replacement")
        assertTrue(sync.view.value.refused.isEmpty())
        assertTrue(sync.view.value.chosen.isEmpty())
    }

    @Test fun changingThePairingDuringConnectionDoesNotSendOrDisableANewChoice() = runTest {
        val sync = ready(Phone(garden))
        val previous = Pc()
        val next = Pc()
        var paired = "pc"
        val job = launch {
            sync.run({ paired }) { _, use ->
                val first = paired == "pc"
                if (first) {
                    paired = "replacement"
                    sync.turnOn(paired)
                    sync.choose("garden", true)
                }
                use(DeskInfo("PC", "1", emptyList(), chatSync = true), if (first) previous else next)
            }
        }
        delay(1)
        job.cancelAndJoin()
        assertTrue(previous.calls.isEmpty())
        assertTrue(sync.view.value.on)
        assertEquals(texts(garden), next.texts("garden"))
    }

    @Test fun aNewPairingStartsOffWithNothingChosen() = runTest {
        val pc = Pc()
        val store = Memory()
        val sync = ready(Phone(garden), store, "garden")
        val job = running(sync, pc, paired = { "another" })
        delay(1)
        assertFalse(sync.view.value.on)
        assertEquals(emptyList<String>(), pc.calls)
        job.cancelAndJoin()
        sync.turnOn("another")
        assertEquals(ChatSyncRecord(true, "another"), store.record)
        sync.clear()
        assertEquals(ChatSyncRecord(), store.record)
    }

    @Test fun theSavedFileHoldsNoWordsAndADamagedOneMeansOff() = runBlocking {
        val folder = Files.createTempDirectory("orbit-sync").toFile()
        try {
            val file = File(folder, FileChatSyncStore.NAME)
            val sync = ChatSync(Phone(garden), FileChatSyncStore(file))
            sync.turnOn("pc")
            sync.choose("garden", true)
            val pc = Pc()
            sync.reconcile(pc, pc.list())
            assertFalse(file.readText().contains("Beans?"))
            assertEquals(setOf("garden"), ChatSync(Phone(garden), FileChatSyncStore(file)).also { it.load() }.view.value.chosen)
            file.writeText("{\"on\":true,")
            assertEquals(ChatSyncRecord(), FileChatSyncStore(file).load())
        } finally {
            folder.deleteRecursively()
        }
    }

    private class Vault(private val target: DeskTarget, private val key: ByteArray) : DeskStorage {
        override val generation = 0L
        override fun load() = DeskPair(target, DeskIdentity(key.copyOf()))
        override fun forget() = error("Unexpected forget")
        override fun save(pair: DeskPair, expectedGeneration: Long) = error("Unexpected write")
    }

    @Test fun worksOverTheEncryptedLinkAndHangsUpWhenTurnedOff() = runBlocking {
        withTimeout(20_000) {
            DeskTestPeer().use { peer ->
                val key = DeskIdentity.create().privateKey
                val phone = Phone(garden)
                val sync = ready(phone, Memory(), "garden")
                val revision = "0123456789abcdef0123456789abcdef"
                val next = "f".repeat(32)
                val host = async(Dispatchers.IO) {
                    peer.accept { expectClose() }
                    peer.accept(pairing = false, chatSync = true) {
                        read("chats.follow"); reply("""{"chats":[]}""")
                        val put = read("chats.put")
                        check(put.keys == setOf("id", "type", "chat", "title", "messages") && put.string("chat") == "garden")
                        reply("""{"revision":"$revision"}""")
                        send("""{"type":"event","event":"chats","chats":[{"id":"garden","title":"Garden plan","updated":2,"revision":"$next","count":3}]}""")
                        check(read("chats.get").string("chat") == "garden")
                        reply("""{"id":"garden","title":"Garden plan","updated":2,"revision":"$next","messages":[""" +
                            """{"id":"u1","role":"user","text":"Beans?"},{"id":"a1","role":"assistant","text":"In May."},{"id":"u2","role":"user","text":"Peas?"}]}""")
                        expectClose()
                    }
                }
                DeskIdentity(key.copyOf()).use { identity ->
                    runCatching { DeskClient().use { it.run(peer.target, identity, peer.offer, {}) { throw IOException("paired") } } }
                }
                val job = launch { sync.run({ "pc" }) { events, use -> ChatSync.connect(Vault(peer.target, key), events, use) } }
                while (texts(phone.chat("garden")).last() != "Peas?") delay(10)
                sync.turnOff()
                host.await()
                job.cancelAndJoin()
                assertNull(sync.view.value.refused.firstOrNull())
            }
        }
    }
}
