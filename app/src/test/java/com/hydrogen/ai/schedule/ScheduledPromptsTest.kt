package com.hydrogen.ai.schedule

import com.hydrogen.ai.desktop.SyncChats
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.network.TokenUsage
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScheduledPromptsTest {
    @get:Rule val folder = TemporaryFolder()
    private var zone = ZoneId.of("Europe/Berlin")
    private var clock = at(2026, 12, 23, 6, 0)
    private var key: String? = "sk-test-key"
    private val requests = mutableListOf<ChatDispatchRequest>()
    private val keys = mutableListOf<String?>()
    private val notes = mutableListOf<Pair<String, Boolean>>()
    private var wake: Long? = null
    private var wokenByRun = false
    private var answer: suspend (suspend (StreamDelta) -> Unit) -> ChatDispatchResult = { success }
    private val success = ChatDispatchResult.Success("Sunny.", "gpt-5-mini", usage = TokenUsage(100, 10, cachedInputTokens = 0, cacheWriteTokens = 0))
    private val config = RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = "https://api.openai.com/v1", modelId = "gpt-5-mini",
        rememberTokenInKeystore = true)
    private val chosen = ChatConnectionPreference.capture(config)!!
    private val file by lazy { File(folder.root, ScheduledPrompts.FILE) }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, where: ZoneId = ZoneId.of("Europe/Berlin")) =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, where).toInstant().toEpochMilli()

    private val backend = object : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult = error("Not used")
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?, onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            requests += request
            keys += bearerToken
            return answer(onStreamDelta)
        }
    }

    /** One run of Pagoda. The next one opens the same file. */
    private fun open() = ScheduledPrompts(file, object : ScheduleConnection {
        override fun config(chosen: ChatConnectionPreference) = chosen.applyTo(config)
        override fun key(config: RelayConfig) = key
    }, { backend }, { time, fromRun -> wake = time; wokenByRun = fromRun }, { name, answered -> notes += name to answered }, { clock }, { zone })

    private class Chats(var chats: List<Conversation>? = emptyList(), var refuse: Boolean = false) : SyncChats {
        override fun all() = chats
        override fun busy(chat: String) = refuse
        override suspend fun save(seen: Conversation?, next: Conversation, conflict: Conversation?): Boolean {
            assertNull(conflict)
            if (refuse) return false
            assertNull(seen)
            chats = chats!! + next
            return true
        }
    }

    private suspend fun ScheduledPrompts.add(minute: Int = 7 * 60, days: Set<Int> = (1..7).toSet(), text: String = "Weather in Berlin?") =
        assertTrue(save(null, "Morning", text, minute, days, chosen))
    private fun ScheduledPrompts.only() = state.value.prompts.single()
    private fun failure(category: ProviderErrorCategory, charged: Boolean = false) =
        ChatDispatchResult.Failure(ProviderError(category, userMessage = "No sk-test-key"), false, mayBeCharged = charged)

    @Test fun findsTheNextTimeAlsoWhenTheClocksChange() {
        val wednesday = at(2026, 12, 23, 7, 0)
        assertEquals(wednesday, nextTime(420, (1..7).toSet(), wednesday - 1, zone))
        assertEquals(at(2026, 12, 24, 7, 0), nextTime(420, (1..7).toSet(), wednesday, zone))
        assertEquals(at(2026, 12, 30, 7, 0), nextTime(420, setOf(3), wednesday, zone))
        assertEquals(at(2026, 12, 28, 7, 0), nextTime(420, setOf(1), wednesday, zone))
        // 02:30 doesn't exist on this day, so it runs an hour later on the clock and only once.
        val gap = nextTime(150, setOf(7), at(2027, 3, 27, 12, 0), zone)!!
        assertEquals(at(2027, 3, 28, 3, 30), gap)
        assertEquals(at(2027, 4, 4, 2, 30), nextTime(150, setOf(7), gap, zone))
        // 02:30 comes twice on this day and is used once.
        val twice = nextTime(150, setOf(7), at(2027, 10, 30, 12, 0), zone)!!
        assertEquals(at(2027, 11, 7, 2, 30), nextTime(150, setOf(7), twice, zone))
        assertNull(nextTime(420, emptySet(), clock, zone))
        assertNull(nextTime(1440, setOf(1), clock, zone))
    }

    @Test fun sendsAtTheChosenTimeAndSavesTheAnswerAsAChat() = runBlocking {
        val schedule = open()
        schedule.add()
        assertEquals(at(2026, 12, 23, 7, 0), wake)
        schedule.runDue()
        assertTrue("Too early", requests.isEmpty())
        clock = wake!! + 90_000
        schedule.runDue()
        val request = requests.single()
        assertEquals("sk-test-key", keys.single())
        assertEquals("Weather in Berlin?", request.messages.single { it.role == MessageRole.USER }.content)
        assertTrue(request.tools.isEmpty())
        assertEquals(RunNote.ANSWERED, schedule.only().last)
        assertEquals(at(2026, 12, 24, 7, 0), wake)
        assertTrue(wokenByRun)
        assertEquals(listOf("Morning" to true), notes)
        schedule.runDue()
        assertEquals(1, requests.size)

        val chats = Chats(refuse = true)
        schedule.deliver(chats)
        assertEquals("It waits until the chats can take it", 1, schedule.state.value.waiting)
        chats.refuse = false
        // The next run of Pagoda adds it, once.
        val later = open().also { it.load() }
        later.deliver(chats)
        later.deliver(chats)
        val chat = chats.chats!!.single()
        assertEquals("Morning", chat.title)
        assertEquals(listOf("Weather in Berlin?", "Sunny."), chat.messages.map { it.content })
        assertEquals(45_000L, chat.messages.last().spend.single().estimatedNanoUsd)
        assertEquals(0, later.state.value.waiting)
        assertFalse("sk-test-key" in file.readText())
    }

    @Test fun aLateRunIsSentOnceAndAVeryLateOneIsSkipped() = runBlocking {
        val schedule = open()
        schedule.add()
        clock = at(2026, 12, 23, 12, 59)
        schedule.runDue()
        assertEquals(1, requests.size)
        clock = at(2026, 12, 26, 15, 0)
        schedule.runDue()
        assertEquals("Days without a battery don't add up", 1, requests.size)
        assertEquals(RunNote.MISSED, schedule.only().last)
        assertEquals(at(2026, 12, 27, 7, 0), wake)
    }

    @Test fun triesAgainOnlyWhenNothingCanHaveBeenCharged() = runBlocking {
        val schedule = open()
        schedule.add()
        answer = { failure(ProviderErrorCategory.NETWORK_TIMEOUT) }
        clock = wake!!
        schedule.runDue()
        assertEquals(clock + ScheduledPrompts.TRY_AGAIN_MS, wake)
        clock = wake!!
        schedule.runDue()
        clock = wake!!
        schedule.runDue()
        assertEquals(3, requests.size)
        assertEquals(RunNote.NO_CONNECTION, schedule.only().last)
        assertEquals(at(2026, 12, 24, 7, 0), wake)
        answer = { failure(ProviderErrorCategory.NETWORK_TIMEOUT, charged = true) }
        clock = wake!!
        schedule.runDue()
        assertEquals(4, requests.size)
        assertEquals(at(2026, 12, 25, 7, 0), wake)
        val chats = Chats().also { schedule.deliver(it) }.chats!!
        assertEquals(listOf(false, true), chats.map { chat -> chat.messages.last().spend.any { it.unfinished } })
        assertFalse(chats.any { "sk-test-key" in it.messages.last().error!!.userMessage })
    }

    @Test fun aRunThatWasCutOffIsNeverSentAgain() = runBlocking {
        val first = open()
        first.add()
        clock = wake!!
        val sent = CompletableDeferred<Unit>()
        var saved = ""
        answer = { delta -> delta(StreamDelta("Half")); saved = file.readText(); sent.complete(Unit); CompletableDeferred<ChatDispatchResult>().await() }
        val run = launch { first.runDue() }
        sent.await()
        wake = null
        run.cancelAndJoin()
        assertNull("Android starts a stopped run again by itself", wake)
        assertEquals(RunNote.FAILED, first.only().last)
        val chats = Chats().also { first.deliver(it) }
        assertEquals("Half", chats.chats!!.single().messages.last().content)

        // Now the process ended in the middle, so only what was on disk before the request is left.
        file.writeText(saved)
        answer = { success }
        val second = open()
        second.runDue()
        assertEquals(1, requests.size)
        second.deliver(chats)
        val last = chats.chats!!.last().messages.last()
        assertEquals(MessageStatus.FAILED, last.status)
        assertTrue(last.spend.single().unfinished)
        assertEquals(at(2026, 12, 24, 7, 0), wake)
    }

    @Test fun withoutASavedKeyNothingIsSent() = runBlocking {
        val schedule = open()
        schedule.add()
        key = null
        assertEquals(RunNote.NO_KEY, schedule.problem(chosen))
        clock = wake!!
        schedule.runDue()
        assertTrue(requests.isEmpty())
        assertEquals(RunNote.NO_KEY, schedule.only().last)
        assertEquals(listOf("Morning" to false), notes)
        assertNull(schedule.problem(chosen.copy(baseUrl = "http://192.168.1.20:1234/v1")))
    }

    @Test fun changesDuringARunCount() = runBlocking {
        val schedule = open()
        schedule.add()
        clock = wake!!
        val sent = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<ChatDispatchResult>()
        answer = { sent.complete(Unit); reply.await() }
        val run = async { schedule.runDue() }
        sent.await()
        wake = null
        assertTrue(schedule.save(schedule.only().id, "Evening", "Tomorrow?", 20 * 60, setOf(4), chosen))
        assertNull("The run sets the time when it ends", wake)
        reply.complete(success)
        run.await()
        assertEquals("Evening", schedule.only().name)
        assertEquals(at(2026, 12, 24, 20, 0), wake)
        assertEquals("The answer that was paid for is kept", 1, schedule.state.value.waiting)
    }

    @Test fun deleteAllDataAlsoStopsTheRunInProgress() = runBlocking {
        val schedule = open()
        schedule.add()
        clock = wake!!
        val sent = CompletableDeferred<Unit>()
        val reply = CompletableDeferred<ChatDispatchResult>()
        answer = { sent.complete(Unit); reply.await() }
        val run = async { schedule.runDue() }
        sent.await()
        schedule.clear()
        assertNull(wake)
        reply.complete(success)
        run.await()
        assertFalse(file.exists())
        assertEquals(ScheduleState(loaded = true), schedule.state.value)
        assertTrue(notes.isEmpty())
        assertNull(wake)
    }

    @Test fun sevenInTheMorningFollowsThePhone() = runBlocking {
        val schedule = open()
        schedule.add()
        zone = ZoneId.of("America/New_York")
        clock = at(2026, 12, 23, 7, 0)
        schedule.runDue()
        assertTrue("It is one in the morning here", requests.isEmpty())
        assertEquals(at(2026, 12, 23, 7, 0, zone), wake)
    }

    @Test fun turnedOffOrRemovedPromptsDoNotRun() = runBlocking {
        val schedule = open()
        schedule.add()
        val id = schedule.only().id
        clock = wake!!
        assertTrue(schedule.setOn(id, false))
        assertNull(wake)
        schedule.runDue()
        assertTrue(schedule.setOn(id, true))
        assertEquals(at(2026, 12, 24, 7, 0), wake)
        assertTrue(schedule.remove(id))
        assertNull(wake)
        clock += 48 * 60 * 60_000L
        schedule.runDue()
        assertTrue(requests.isEmpty())
    }

    @Test fun refusesWhatCannotRunAndKeepsAnUnreadableListUntilANewOne() = runBlocking {
        val schedule = open()
        assertFalse(schedule.save(null, "", " ", 420, setOf(1), chosen))
        assertFalse(schedule.save(null, "", "Hi", 420, emptySet(), chosen))
        assertFalse(schedule.save(null, "", "Hi", 1440, setOf(1), chosen))
        assertFalse(schedule.save("gone", "", "Hi", 420, setOf(1), chosen))
        repeat(ScheduledPrompts.MAX_PROMPTS) { schedule.add(text = "Line one\nmore") }
        assertFalse(schedule.save(null, "", "Hi", 420, setOf(1), chosen))
        assertTrue(schedule.save(schedule.state.value.prompts[0].id, " ", "Line one\nmore", 420, setOf(1), chosen))
        assertEquals("Line one", schedule.state.value.prompts[0].name)
        file.writeText("{ not a list")
        val damaged = open()
        damaged.load()
        assertTrue(damaged.state.value.unreadable)
        damaged.runDue()
        assertEquals("{ not a list", file.readText())
        damaged.add()
        assertEquals(1, open().also { it.load() }.state.value.prompts.size)
    }
}
