package com.hydrogen.ai.schedule

import com.hydrogen.ai.data.SafeFileReplace
import com.hydrogen.ai.desktop.SyncChats
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ReplyRequestProfile
import com.hydrogen.ai.model.WebSearch
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ReplyPricing
import com.hydrogen.ai.network.SecretRedactor
import java.io.File
import java.io.IOException
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How the last planned time went. Nothing here says what was asked or answered. */
@Serializable
internal enum class RunNote { ANSWERED, FAILED, MISSED, NO_KEY, NO_CONNECTION }

/** A message that Pagoda sends by itself on chosen days. [days] are ISO weekdays, Monday is 1. */
@Serializable
internal data class ScheduledPrompt(
    val id: String,
    val name: String,
    val text: String,
    /** Minutes after midnight, where the phone is. */
    val minute: Int,
    val days: Set<Int>,
    /** The service and model chosen when this was saved. The key stays in the key store. */
    val connection: ChatConnectionPreference,
    val on: Boolean = true,
    /** The planned time that comes next, and when to try it. They differ only while a try is put off. */
    val dueAt: Long? = null,
    val tryAt: Long? = null,
    val tries: Int = 0,
    /** Saved before the request goes out. If Pagoda ends meanwhile, the request is never sent a second time. */
    val sentAt: Long? = null,
    val last: RunNote? = null,
    val lastAt: Long? = null
)

/** An answer that waits here until the chats are open. The background run never writes the chat file itself. */
@Serializable
internal data class FinishedRun(val chat: Conversation)

@Serializable
internal data class SavedSchedule(val zone: String = "", val prompts: List<ScheduledPrompt> = emptyList(), val finished: List<FinishedRun> = emptyList())

internal data class ScheduleState(val loaded: Boolean = false, val prompts: List<ScheduledPrompt> = emptyList(), val waiting: Int = 0, val unreadable: Boolean = false)

/** The next time on one of [days] at [minute], after [afterMs]. A time that a clock change skips moves to the next valid one. */
internal fun nextTime(minute: Int, days: Set<Int>, afterMs: Long, zone: ZoneId): Long? {
    if (minute !in 0 until 24 * 60) return null
    val today = Instant.ofEpochMilli(afterMs).atZone(zone).toLocalDate()
    return (0L..7L).asSequence().map { today.plusDays(it) }.filter { DayOfWeek.from(it).value in days }
        .map { it.atTime(LocalTime.of(minute / 60, minute % 60)).atZone(zone).toInstant().toEpochMilli() }
        .firstOrNull { it > afterMs }
}

/** Asks Android to wake Pagoda. [fromRun] is true when the background run itself asks, just before it ends. */
internal fun interface WakeUp { fun at(epochMs: Long?, fromRun: Boolean) }

/** Where a run finds its service and key, read fresh each time. Both come from the profile that is open. */
internal interface ScheduleConnection {
    fun config(chosen: ChatConnectionPreference): RelayConfig?
    fun key(config: RelayConfig): String?
}

internal class ScheduledPrompts(
    private val file: File,
    private val connection: ScheduleConnection,
    private val backend: () -> ChatBackend,
    private val wakeUp: WakeUp,
    private val notify: (name: String, answered: Boolean) -> Unit = { _, _ -> },
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault
) {
    private val _state = MutableStateFlow(ScheduleState())
    val state: StateFlow<ScheduleState> = _state.asStateFlow()
    private val lock = Mutex()
    private val oneRun = Mutex()
    private var saved: SavedSchedule? = null
    private var running = false
    private var wipes = 0
    /** [wipes] when the current run began. After Delete all data, that run must not write anything back. */
    private var runWipes = 0

    /** Call when the app opens. It also sets the alarm again after a restore, an update or a change of profile. */
    suspend fun load() = lock.withLock { current(); arrange() }

    /** False when it can't be used or saved. A null [id] adds one. */
    suspend fun save(id: String?, name: String, text: String, minute: Int, days: Set<Int>, chosen: ChatConnectionPreference): Boolean {
        val clean = text.trim()
        val label = name.replace(Regex("[\\p{Cc}\\p{Cf}\\s]+"), " ").trim().ifEmpty { clean.lineSequence().first().trim() }.take(MAX_NAME)
        if (clean.isEmpty() || clean.length > MAX_TEXT || minute !in 0 until 24 * 60 || days.isEmpty() || days.any { it !in 1..7 }) return false
        return edit { all ->
            val old = all.prompts.firstOrNull { it.id == id }
            if (old == null && (id != null || all.prompts.size >= MAX_PROMPTS)) return@edit null
            val next = (old ?: ScheduledPrompt(UUID.randomUUID().toString(), label, clean, minute, days, chosen))
                .copy(name = label, text = clean, minute = minute, days = days, connection = chosen, on = true).planned()
            all.copy(prompts = if (old == null) all.prompts + next else all.prompts.map { if (it.id == id) next else it })
        }
    }

    suspend fun setOn(id: String, on: Boolean): Boolean = edit { all ->
        all.copy(prompts = all.prompts.map { if (it.id == id) it.copy(on = on).planned() else it })
    }

    suspend fun remove(id: String): Boolean = edit { all -> all.copy(prompts = all.prompts.filter { it.id != id }) }

    /** For Delete all data. */
    suspend fun clear() = lock.withLock {
        wipes++
        saved = SavedSchedule()
        show()
        wakeUp.at(null, fromRun = false)
        withContext(Dispatchers.IO) { SafeFileReplace.deleteSnapshot(file) }
    }

    /** Can a run use this without the app open? Null means yes. */
    fun problem(chosen: ChatConnectionPreference): RunNote? {
        val config = connection.config(chosen) ?: return RunNote.NO_KEY
        // The PC answers for its own models. It needs no key, only the pairing.
        if (config.route == com.hydrogen.ai.model.ProviderRoute.PC_MODEL) return null
        return if (connection.key(config).isNullOrBlank() && !LocalServerPresets.isPrivateServer(config.effectiveBaseUrl)) RunNote.NO_KEY else null
    }

    /** The background run: sends every prompt whose time has come, one after the other. */
    suspend fun runDue() = oneRun.withLock {
        lock.withLock { current(); running = true; runWipes = wipes }
        var stopped = false
        try {
            lock.withLock { current() }.prompts.filter { it.sentAt != null }.forEach { settle(it, interrupted(it), RunNote.FAILED) }
            while (true) {
                val time = now()
                val due = lock.withLock { current() }.prompts.filter { it.on && it.sentAt == null && (it.tryAt ?: Long.MAX_VALUE) <= time }.minByOrNull { it.tryAt!! } ?: break
                run(due, time)
            }
        } catch (cancelled: CancellationException) {
            // Android ends the run, such as when the network goes away, and starts it again later by itself.
            stopped = true
            throw cancelled
        } finally {
            withContext(NonCancellable) { lock.withLock { running = false; if (!stopped) arrange(fromRun = true) } }
        }
    }

    private suspend fun run(prompt: ScheduledPrompt, time: Long) {
        if (time - prompt.dueAt!! > TOO_LATE_MS) return settle(prompt, null, RunNote.MISSED)
        val config = connection.config(prompt.connection)
        if (config == null || problem(prompt.connection) != null) return settle(prompt, null, RunNote.NO_KEY)
        val sending = prompt.copy(sentAt = time)
        // Without this note on disk, a later run could send and pay for the same request again.
        if (!edit { all -> if (prompt !in all.prompts) null else all.copy(prompts = all.prompts.map { if (it == prompt) sending else it }) }) {
            // It was changed or removed a moment ago, or storage is full. Only the second one would come back at once.
            if (lock.withLock { prompt in current().prompts }) settle(prompt, null, RunNote.FAILED)
            return
        }
        val question = message(sending, MessageRole.USER, prompt.text, time, config)
        val key = connection.key(config)
        val turn = WebSearch.forTurn(config, listOf(question))
        // Personal details, memory, projects and tools stay out of messages that nobody is watching.
        val style = if (WebSearch.enabled(turn)) OrbitInstructions.WEB_STYLE else OrbitInstructions.DEFAULT_STYLE
        var partial = ""
        val result = try {
            backend().sendChat(ChatDispatchRequest(question.correlationId, turn.modelId, OrbitInstructions.applyTo(listOf(question), style, time),
                emptyList(), stream = turn.streamingEnabled), turn, key) { partial += it.textDelta }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { settle(sending, interrupted(sending, partial), RunNote.FAILED) }
            throw cancelled
        } catch (failure: Exception) {
            ChatDispatchResult.Failure(ProviderError(ProviderErrorCategory.UNKNOWN_PROTOCOL, userMessage = "Something went wrong.",
                technicalDetail = failure::class.java.simpleName), true, mayBeCharged = true)
        }
        val answer = message(sending, MessageRole.ASSISTANT, "", time + 1, config)
        when (result) {
            is ChatDispatchResult.Success -> settle(sending, answer.copy(content = result.assistantText, modelId = result.modelId,
                spend = listOf(ReplyPricing.capture(turn, result, now())), turnMetadata = result.turnMetadata), RunNote.ANSWERED)
            is ChatDispatchResult.Failure -> {
                val free = !result.mayBeCharged && !result.started && !result.unsafeToRepeat && partial.isEmpty()
                if (free && result.error.category in PASSING && sending.tries < MAX_TRIES - 1) return putOff(sending)
                val error = result.error.copy(userMessage = SecretRedactor.redact(result.error.userMessage, listOf(key)),
                    technicalDetail = SecretRedactor.redact(result.error.technicalDetail, listOf(key)))
                settle(sending, answer.copy(status = MessageStatus.FAILED, content = partial, error = error,
                    spend = if (free) emptyList() else listOf(ReplyPricing.unfinished(turn, false))),
                    if (free && result.error.category == ProviderErrorCategory.NETWORK_TIMEOUT) RunNote.NO_CONNECTION else RunNote.FAILED)
            }
        }
    }

    /** Nothing was charged and it may work soon, so the same planned time gets another try. */
    private suspend fun putOff(prompt: ScheduledPrompt) = keep { all ->
        all.copy(prompts = all.prompts.map { if (it.id == prompt.id && it.sentAt == prompt.sentAt) it.copy(sentAt = null, tries = it.tries + 1, tryAt = now() + TRY_AGAIN_MS) else it })
    }

    /** Ends one planned time: keeps what came back as a new chat and plans the next one, in a single write. */
    private suspend fun settle(prompt: ScheduledPrompt, answer: ChatMessage?, note: RunNote) {
        val time = now()
        val chat = answer?.let {
            val question = message(prompt, MessageRole.USER, prompt.text, prompt.sentAt ?: time, null)
            Conversation(UUID.randomUUID().toString(), prompt.name, question.createdAtEpochMs, time, prompt.connection.modelId, prompt.connection.route,
                listOf(question, it), preferredConnection = prompt.connection)
        }
        keep { all -> all.copy(
            // The prompt may have been edited or removed meanwhile. An answer that was paid for is kept either way.
            prompts = all.prompts.map { if (it.id == prompt.id) it.copy(sentAt = null, last = note, lastAt = time).planned() else it },
            finished = if (chat == null) all.finished else all.finished + FinishedRun(chat)
        ) }
        if (runWipes == wipes && (chat != null || note == RunNote.NO_KEY)) runCatching { notify(prompt.name, note == RunNote.ANSWERED) }
    }

    /** Adds finished answers to the chats. One that can't be added yet stays for the next call. */
    suspend fun deliver(chats: SyncChats) {
        for (run in lock.withLock { current() }.finished) {
            val all = chats.all() ?: return
            if (all.none { it.id == run.chat.id } && !chats.save(null, run.chat)) return
            if (!edit { saved -> saved.copy(finished = saved.finished.filter { it.chat.id != run.chat.id }) }) return
        }
    }

    private fun interrupted(prompt: ScheduledPrompt, partial: String = ""): ChatMessage {
        val config = connection.config(prompt.connection)
        return message(prompt, MessageRole.ASSISTANT, partial, prompt.sentAt!! + 1, config).copy(status = MessageStatus.FAILED,
            error = ProviderError(ProviderErrorCategory.INTERRUPTED, userMessage = "Android stopped Pagoda before the reply was complete. It wasn't sent again."),
            spend = listOfNotNull(config?.let { ReplyPricing.unfinished(it, false) }))
    }

    private fun message(prompt: ScheduledPrompt, role: MessageRole, text: String, at: Long, config: RelayConfig?) =
        ChatMessage(UUID.randomUUID().toString(), "scheduled-" + prompt.id + "-" + prompt.sentAt, role, text, at, modelId = prompt.connection.modelId,
            requestProfile = if (role == MessageRole.ASSISTANT && config != null) ReplyRequestProfile.from(config) else null)

    private fun ScheduledPrompt.planned(): ScheduledPrompt {
        val next = if (on) nextTime(minute, days, now(), zone()) else null
        return copy(dueAt = next, tryAt = next, tries = 0)
    }

    private suspend fun current(): SavedSchedule {
        val known = saved ?: withContext(Dispatchers.IO) {
            if (!file.exists()) SavedSchedule() else try { json.decodeFromString(SavedSchedule.serializer(), file.readText()) } catch (_: IOException) { null }
                catch (_: IllegalArgumentException) { null }
        }
        // An unreadable list sends nothing, and it isn't replaced until the owner saves a new one.
        if (known == null) { _state.value = ScheduleState(loaded = true, unreadable = true); return SavedSchedule() }
        // Seven in the morning means where the phone is now, also after a flight.
        val here = zone().id
        val placed = if (known.zone == here) known else known.copy(zone = here,
            prompts = if (known.zone.isEmpty()) known.prompts else known.prompts.map { if (it.sentAt == null) it.planned() else it })
        if (placed !== saved) { saved = placed; show() }
        return placed
    }

    private fun show() { _state.value = saved!!.let { ScheduleState(true, it.prompts, it.finished.size) } }

    /** Saves before it shows. False when [change] gives nothing or storage fails. */
    private suspend fun edit(change: (SavedSchedule) -> SavedSchedule?): Boolean = lock.withLock {
        val before = current()
        val after = change(before) ?: return@withLock false
        try {
            withContext(Dispatchers.IO) { SafeFileReplace.writeText(file, json.encodeToString(SavedSchedule.serializer(), after)) }
        } catch (_: IOException) { return@withLock false }
        saved = after
        show()
        arrange()
        true
    }

    /** What already happened counts for this run of Pagoda even when storage is full, so nothing is sent twice. */
    private suspend fun keep(change: (SavedSchedule) -> SavedSchedule) {
        if (!edit { if (runWipes == wipes) change(it) else null }) lock.withLock { if (runWipes == wipes) { saved = change(current()); show() } }
    }

    private fun arrange(fromRun: Boolean = false) {
        // A run in progress sets the next time itself when it ends.
        if (!running) wakeUp.at(saved?.prompts?.filter { it.on }?.mapNotNull { it.tryAt }?.minOrNull(), fromRun)
    }

    companion object {
        const val MAX_PROMPTS = 10
        const val MAX_NAME = 60
        const val MAX_TEXT = 8_000
        const val MAX_TRIES = 3
        const val TRY_AGAIN_MS = 30 * 60_000L
        const val TOO_LATE_MS = 6 * 60 * 60_000L
        const val FILE = "orbit_scheduled_prompts.json"
        private val PASSING = setOf(ProviderErrorCategory.NETWORK_TIMEOUT, ProviderErrorCategory.OVERLOADED, ProviderErrorCategory.SERVER_5XX,
            ProviderErrorCategory.QUOTA_RATE_TPM_RPM_429)
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
