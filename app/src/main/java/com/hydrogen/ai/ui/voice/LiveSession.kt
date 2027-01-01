package com.hydrogen.ai.ui.voice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.LiveCost
import com.hydrogen.ai.model.LiveEvent
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.LiveProtocol
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.network.LiveDial
import com.hydrogen.ai.network.LiveLine
import com.hydrogen.ai.network.RelayErrorClassifier
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** What a live conversation starts with. The key stays in memory only, for as long as it runs. */
internal class LiveTalk(
    val chatId: String, val key: String, val instructions: String, val history: List<ChatMessage>, val spentNanoUsd: Long, val capNanoUsd: Long?
)

/** One finished turn for the chat. [text] is empty only for a cost that belongs to no words. */
internal data class LiveTurn(val role: MessageRole, val text: String, val receipt: SpendReceipt? = null)

internal enum class LiveEnd { PERSON, QUIET, CAP, SOUND, NO_ANSWER, CHAT_GONE, REFUSED, FAILED, SERVICE_ENDED }

/**
 * One live conversation: sends the microphone, plays the answers and hands each finished turn to the chat in order.
 * Everything runs on one thread, [post] brings the connection's events to it, and [tick] has to be called several
 * times a second. The audio itself is never kept.
 */
internal class LiveSession(
    private val model: LiveModel,
    private val talk: LiveTalk,
    dial: LiveDial,
    private val audio: LiveAudio,
    private val now: () -> Long,
    private val post: (() -> Unit) -> Unit,
    /** Stands in for a turn the service couldn't write down. */
    private val unwritten: String,
    private val save: (LiveTurn) -> Boolean,
    private val onEnd: (LiveEnd, ProviderError?) -> Unit
) {
    private class Entry(val item: String, val role: MessageRole, val since: Long) {
        val words = StringBuilder()
        var done = false
        /** Set when the person cut the answer off: [words] then holds only what was heard. */
        var cut = false
        var soundMs = 0L
        var receipt: SpendReceipt? = null
    }

    var connecting by mutableStateOf(true)
        private set
    var speaking by mutableStateOf(false)
        private set
    var thinking by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
        private set
    var caption by mutableStateOf<String?>(null)
        private set
    var costNanoUsd by mutableLongStateOf(0L)
        private set
    var level by mutableStateOf(0f)
        private set
    var headphones by mutableStateOf(audio.headphones)
        private set

    @Volatile private var over = false
    private var answering = false
    private var talking = false
    /** The rest of an answer that was cut off still arrives for a moment. */
    private var ignoring = false
    private var lastActive = now()
    private val entries = mutableListOf<Entry>()
    private var transcriptNano = 0L
    private val line: LiveLine = dial.open(model.id, talk.key) { event -> post { if (!over) receive(event) } }

    val phase: VoiceConversation.Phase
        get() = when {
            speaking -> VoiceConversation.Phase.SPEAKING
            connecting || thinking -> VoiceConversation.Phase.THINKING
            else -> VoiceConversation.Phase.LISTENING
        }

    private fun receive(event: LiveLine.Event) {
        when (event) {
            LiveLine.Event.Open -> line.send(LiveProtocol.setup(model, talk.instructions))
            is LiveLine.Event.Message -> LiveProtocol.read(event.text, model)?.let(::handle)
            is LiveLine.Event.Closed -> end(if (event.error != null) LiveEnd.FAILED else LiveEnd.SERVICE_ENDED, event.error)
        }
    }

    private fun handle(event: LiveEvent) {
        when (event) {
            LiveEvent.Ready -> if (connecting) {
                talk.history.forEach { line.send(LiveProtocol.message(it)) }
                // The microphone opens only now, when there is someone to hear it.
                if (!audio.start({ pcm -> if (!over) line.send(LiveProtocol.sound(pcm)) }, { end(LiveEnd.SOUND) })) return end(LiveEnd.SOUND)
                audio.muted = muted
                connecting = false
                lastActive = now()
            }
            LiveEvent.TalkStarted -> {
                talking = true
                thinking = false
                stopAnswer()
            }
            LiveEvent.TalkStopped -> {
                talking = false
                thinking = true
                lastActive = now()
            }
            is LiveEvent.TurnKept -> entries += Entry(event.item, MessageRole.USER, now())
            is LiveEvent.Heard -> {
                transcriptNano += event.nanoUsd
                costNanoUsd += event.nanoUsd
                entries.firstOrNull { it.item == event.item && it.role == MessageRole.USER && !it.done }?.let {
                    it.words.append(event.text ?: unwritten)
                    it.done = true
                    if (!speaking && event.text != null) caption = event.text
                }
            }
            LiveEvent.AnswerStarted -> {
                answering = true
                ignoring = false
                thinking = true
            }
            is LiveEvent.Sound -> if (!ignoring) answer(event.item).let {
                it.soundMs += event.pcm.size / 2 * 1000L / LiveProtocol.SAMPLE_RATE
                audio.play(event.item, event.pcm)
            }
            is LiveEvent.Words -> if (!ignoring) answer(event.item).words.append(event.text)
            is LiveEvent.AnswerDone -> {
                answering = false
                thinking = false
                val answers = entries.filter { it.role == MessageRole.ASSISTANT && !it.done }
                val receipt = receipt(event.cost)
                // An answer that never got a word out still cost something.
                val last = answers.lastOrNull() ?: Entry("", MessageRole.ASSISTANT, now()).also { entries += it }
                last.receipt = receipt
                (answers + last).forEach { it.done = true }
                costNanoUsd += event.cost?.nanoUsd ?: 0L
                lastActive = now()
                if (event.failure != null) return end(LiveEnd.REFUSED, refusal(event.failure, ""))
            }
            // Before the start nothing works without it. Later ones are about a single message, such as stopping an answer that just ended.
            is LiveEvent.Problem -> if (connecting) return end(LiveEnd.REFUSED, refusal(event.code, event.message))
            LiveEvent.Other -> Unit
        }
        tick()
    }

    private fun refusal(code: String, message: String): ProviderError = RelayErrorClassifier.classifyHttpError(
        RelayErrorClassifier.statusForErrorType(code) ?: 500,
        buildJsonObject { putJsonObject("error") { put("code", code); put("message", message) } }.toString(), serviceName = SERVICE)

    private fun answer(item: String): Entry =
        entries.firstOrNull { it.item == item && it.role == MessageRole.ASSISTANT } ?: Entry(item, MessageRole.ASSISTANT, now()).also { entries += it }

    /** Adds the transcripts written since the last receipt, which are billed apart from the answer. */
    private fun receipt(cost: LiveCost?): SpendReceipt {
        val extra = transcriptNano
        transcriptNano = 0
        return if (cost == null) SpendReceipt(SERVICE, estimatedNanoUsd = extra.takeIf { it > 0 }, unfinished = true)
        else SpendReceipt(SERVICE, input = cost.input, output = cost.output, cacheRead = cost.cached, estimatedNanoUsd = cost.nanoUsd?.plus(extra))
    }

    /** Silences the answer and tells the model where. Returns false when nothing was being said. */
    private fun stopAnswer(): Boolean {
        val open = entries.filter { it.role == MessageRole.ASSISTANT && it.item.isNotEmpty() && !it.cut && (!it.done || audio.waiting(it.item)) }
        if (open.isEmpty() && !answering) return false
        open.forEach { entry ->
            // Never more than arrived: the service turns such a request down.
            val heard = minOf(audio.heardMs(entry.item), entry.soundMs)
            entry.cutAt(heard)
            if (entry.soundMs > 0) line.send(LiveProtocol.heardOnly(entry.item, heard))
        }
        audio.hush()
        ignoring = answering
        return true
    }

    private fun Entry.cutAt(heardMs: Long) {
        cut = true
        if (soundMs <= 0 || heardMs >= soundMs) return
        // The words arrive without times, so go by how much of the sound was heard, and end on a whole word.
        val length = (words.length * heardMs / soundMs).toInt()
        val whole = words.substring(0, length).let { part ->
            if (length == 0 || words[length].isWhitespace()) part else part.lastIndexOf(' ').let { if (it > 0) part.substring(0, it) else part }
        }.trimEnd()
        words.setLength(0)
        if (whole.isNotEmpty()) words.append(whole).append('…')
    }

    /** The person tapped to interrupt. */
    fun interrupt() {
        if (over) return
        if (answering) line.send(LiveProtocol.cancel())
        if (stopAnswer()) {
            thinking = false
            lastActive = now()
        }
        tick()
    }

    fun toggleMute() {
        muted = !muted
        audio.muted = muted
        lastActive = now()
    }

    fun tick() {
        if (over) return
        level = audio.level
        headphones = audio.headphones
        val playing = audio.playing
        speaking = playing != null
        if (playing != null) {
            thinking = false
            entries.firstOrNull { it.item == playing }?.takeIf { it.soundMs > 0 && it.words.isNotEmpty() }?.let {
                val at = (it.words.length * audio.heardMs(playing) / it.soundMs).toInt()
                caption = VoiceConversation.captionAt(it.words.toString(), at)
            }
        }
        val time = now()
        if (speaking || answering || talking) lastActive = time
        while (true) {
            val first = entries.firstOrNull() ?: break
            // A transcript that never comes must not hold back the rest.
            val late = first.role == MessageRole.USER && time - first.since > TRANSCRIPT_WAIT_MS
            val ready = first.done && (first.role == MessageRole.USER || first.cut || !audio.waiting(first.item))
            if (!ready && !late) break
            entries.removeAt(0)
            if (!keep(first)) return end(LiveEnd.CHAT_GONE)
        }
        when {
            connecting && time - lastActive > CONNECT_MS -> end(LiveEnd.NO_ANSWER)
            PhotoJobCost.reachesCap(talk.spentNanoUsd + costNanoUsd, null, talk.capNanoUsd) -> end(LiveEnd.CAP)
            time - lastActive > QUIET_MS -> end(LiveEnd.QUIET)
        }
    }

    private fun keep(entry: Entry): Boolean {
        val text = entry.words.toString().trim().ifEmpty { if (entry.role == MessageRole.USER) unwritten else "" }
        return if (text.isEmpty() && entry.receipt == null) true else save(LiveTurn(entry.role, text, entry.receipt))
    }

    fun end(reason: LiveEnd, error: ProviderError? = null) {
        if (over) return
        val open = entries.filter { it.role == MessageRole.ASSISTANT && !it.cut && it.item.isNotEmpty() && (!it.done || audio.waiting(it.item)) }
        open.forEach { it.cutAt(minOf(audio.heardMs(it.item), it.soundMs)) }
        over = true
        line.close()
        audio.close()
        speaking = false
        if (reason != LiveEnd.CHAT_GONE) {
            if (answering || transcriptNano > 0) {
                val rest = if (answering) receipt(null)
                    else SpendReceipt(SERVICE, estimatedNanoUsd = transcriptNano)
                val last = entries.lastOrNull { it.role == MessageRole.ASSISTANT && it.receipt == null }
                if (last != null) last.receipt = rest else entries += Entry("", MessageRole.ASSISTANT, now()).also { it.receipt = rest }
            }
            for (entry in entries) if (!keep(entry)) break
        }
        entries.clear()
        onEnd(reason, error)
    }

    companion object {
        const val SERVICE = "OpenAI"
        const val QUIET_MS = 120_000L
        const val CONNECT_MS = 20_000L
        const val TRANSCRIPT_WAIT_MS = 15_000L
    }
}
