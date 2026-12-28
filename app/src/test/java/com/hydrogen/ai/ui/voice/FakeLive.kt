package com.hydrogen.ai.ui.voice

import com.hydrogen.ai.network.LiveDial
import com.hydrogen.ai.network.LiveLine

/** A connection and a phone without any network or sound. */
internal class FakeLine : LiveDial, LiveLine {
    val sent = mutableListOf<String>()
    var key: String? = null
    var closed = false
    private lateinit var listener: (LiveLine.Event) -> Unit
    override fun open(model: String, key: String, onEvent: (LiveLine.Event) -> Unit): LiveLine {
        this.key = key
        listener = onEvent
        return this
    }
    override fun send(text: String): Boolean { sent += text; return true }
    override fun close() { closed = true }
    fun event(event: LiveLine.Event) = listener(event)
    fun says(json: String) = event(LiveLine.Event.Message(json))
    fun types() = sent.map { it.substringAfter("\"type\":\"").substringBefore('"') }

    fun connect() { event(LiveLine.Event.Open); says("""{"type":"session.updated"}""") }
    fun hears(item: String, text: String) {
        says("""{"type":"input_audio_buffer.speech_started","item_id":"$item"}""")
        says("""{"type":"input_audio_buffer.speech_stopped","item_id":"$item"}""")
        says("""{"type":"input_audio_buffer.committed","item_id":"$item"}""")
        written(item, text)
    }
    fun written(item: String, text: String) =
        says("""{"type":"conversation.item.input_audio_transcription.completed","item_id":"$item","transcript":"$text","usage":{"type":"duration","seconds":2}}""")
    /** One second of sound for each of [seconds]. */
    fun answers(item: String, text: String, seconds: Int = 1) {
        says("""{"type":"response.created"}""")
        says("""{"type":"response.output_audio_transcript.delta","item_id":"$item","delta":"$text"}""")
        repeat(seconds) { says("""{"type":"response.output_audio.delta","item_id":"$item","delta":"$SECOND"}""") }
    }
    /** 100 tokens in and 50 out, all sound: US$0.002 with the smaller model. */
    fun done(status: String = "completed") =
        says("""{"type":"response.done","response":{"status":"$status","usage":{"input_tokens":100,"output_tokens":50}}}""")

    private companion object { val SECOND: String = java.util.Base64.getEncoder().encodeToString(ByteArray(48_000)) }
}

internal class FakeAudio : LiveAudio {
    var allowed = true
    var opened = false
    var closed = false
    var onSound: (ByteArray) -> Unit = {}
    var onLost: () -> Unit = {}
    private var sound = PlayedSound()
    /** Frames heard so far. */
    var head = 0L
    override var muted = false
    override val level = 0.4f
    override var headphones = false
    override fun start(onSound: (ByteArray) -> Unit, onLost: () -> Unit): Boolean {
        this.onSound = onSound; this.onLost = onLost; opened = allowed
        return allowed
    }
    override fun play(item: String, pcm: ByteArray) = sound.add(item, pcm.size / 2)
    override val playing get() = sound.playing(head)
    override fun heardMs(item: String) = sound.heardMs(item, head)
    override fun waiting(item: String) = sound.waiting(item, head)
    override fun hush() { sound = PlayedSound(); head = 0 }
    override fun close() { closed = true }
}
