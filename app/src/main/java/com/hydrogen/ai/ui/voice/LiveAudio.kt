package com.hydrogen.ai.ui.voice

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.hydrogen.ai.model.LiveProtocol
import java.util.ArrayDeque
import kotlin.concurrent.thread
import kotlin.math.sqrt

/** The microphone and the speaker of a live conversation. All calls come from the main thread. */
internal interface LiveAudio {
    /** False when the phone won't give Pagoda the microphone or the sound. [onSound] gets 16-bit mono at 24 kHz, off the main thread. */
    fun start(onSound: (ByteArray) -> Unit, onLost: () -> Unit): Boolean
    var muted: Boolean
    /** 0 to 1, how loud the person is. */
    val level: Float
    /** With headphones the microphone stays on while the model speaks, because it can't hear the model. */
    val headphones: Boolean
    fun play(item: String, pcm: ByteArray)
    /** The answer being heard right now, or null when nothing is left to play. */
    val playing: String?
    /** How much of [item] has been heard. */
    fun heardMs(item: String): Long
    /** Whether part of [item] is still to be heard. */
    fun waiting(item: String): Boolean
    /** Stops at once and drops what is left. */
    fun hush()
    fun close()
}

/** Which part of the played sound belongs to which answer. In frames, so it can be tested without a phone. */
internal class PlayedSound {
    private class Part(val item: String, val from: Long) { var until = from }
    private val parts = mutableListOf<Part>()
    private var written = 0L

    fun add(item: String, frames: Int) {
        val part = parts.lastOrNull()?.takeIf { it.item == item } ?: Part(item, written).also { parts += it }
        written += frames
        part.until = written
    }

    /** An empty name is silence Pagoda added itself. */
    fun playing(head: Long): String? = parts.firstOrNull { head < it.until && it.item.isNotEmpty() }?.item
    fun waiting(item: String, head: Long): Boolean = parts.any { it.item == item && head < it.until }
    fun heardMs(item: String, head: Long): Long =
        parts.filter { it.item == item }.sumOf { (head.coerceIn(it.from, it.until) - it.from) } * 1000 / LiveProtocol.SAMPLE_RATE
}

internal class PhoneLiveAudio(context: Context) : LiveAudio {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val focus = SpeechFocus(context)
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()
    private val queue = ArrayDeque<ByteArray>()
    private var sound = PlayedSound()
    private var recorder: AudioRecord? = null
    private var echo: AcousticEchoCanceler? = null
    private var track: AudioTrack? = null
    @Volatile private var open = false
    @Volatile override var muted = false
    @Volatile override var level = 0f
        private set
    @Volatile private var quietUntil = 0L

    override val headphones: Boolean
        get() = manager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty().any { it.type in HEADPHONES }

    @SuppressLint("MissingPermission") // Asked for by the caller; a refusal ends up in the catch below.
    override fun start(onSound: (ByteArray) -> Unit, onLost: () -> Unit): Boolean {
        val lost = { main.post { if (open) onLost() }; Unit }
        try {
            if (!focus.acquire { if (open) onLost() }) return false
            val inSize = AudioRecord.getMinBufferSize(LiveProtocol.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val outSize = AudioTrack.getMinBufferSize(LiveProtocol.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (inSize <= 0 || outSize <= 0) { close(); return false }
            val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, LiveProtocol.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(inSize, CHUNK * 4)).also { recorder = it }
            val speaker = AudioTrack.Builder().setAudioAttributes(focus.attributes)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(LiveProtocol.SAMPLE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(outSize, CHUNK * 2)).setTransferMode(AudioTrack.MODE_STREAM).build().also { track = it }
            if (mic.state != AudioRecord.STATE_INITIALIZED || speaker.state != AudioTrack.STATE_INITIALIZED) { close(); return false }
            if (AcousticEchoCanceler.isAvailable()) echo = AcousticEchoCanceler.create(mic.audioSessionId)?.also { it.enabled = true }
            mic.startRecording()
            if (mic.recordingState != AudioRecord.RECORDSTATE_RECORDING) { close(); return false }
            speaker.play()
            open = true
            thread(name = "orbit-live-mic") { listen(mic, onSound, lost) }
            thread(name = "orbit-live-speaker") { speak(speaker, lost) }
            return true
        } catch (_: RuntimeException) {
            close()
            return false
        }
    }

    private fun listen(mic: AudioRecord, onSound: (ByteArray) -> Unit, lost: () -> Unit) {
        val buffer = ByteArray(CHUNK)
        while (open) {
            val read = runCatching { mic.read(buffer, 0, buffer.size) }.getOrDefault(-1)
            if (!open) return
            if (read < 0) return lost()
            if (read == 0) continue
            // Without headphones the microphone would hear the model, so it sends silence until the model is done.
            val closed = muted || (SystemClock.elapsedRealtime() < quietUntil && !headphones)
            level = if (closed) 0f else loudness(buffer, read)
            onSound(if (closed) ByteArray(read) else buffer.copyOf(read))
        }
    }

    private fun speak(speaker: AudioTrack, lost: () -> Unit) {
        var emptySince = 0L
        while (open) {
            var failed = false
            val wrote = synchronized(lock) {
                if (!open) return
                if (sound.playing(head(speaker)) != null) quietUntil = SystemClock.elapsedRealtime() + ECHO_MS
                val next = queue.peekFirst()
                if (next == null) {
                    // Some phones hold back a short ending until their buffer is full. Fill it with silence.
                    val now = SystemClock.elapsedRealtime()
                    if (emptySince == 0L) emptySince = now
                    if (now - emptySince > STUCK_MS && sound.playing(head(speaker)) != null) {
                        val silence = ByteArray(speaker.bufferSizeInFrames * 2)
                        queue.addLast(silence)
                        sound.add("", silence.size / 2)
                    }
                    return@synchronized 0
                }
                emptySince = 0L
                val count = runCatching { speaker.write(next, 0, next.size, AudioTrack.WRITE_NON_BLOCKING) }.getOrDefault(-1)
                if (count < 0) failed = true
                if (count > 0) {
                    queue.removeFirst()
                    if (count < next.size) queue.addFirst(next.copyOfRange(count, next.size))
                }
                count
            }
            if (failed) return lost()
            if (wrote == 0) Thread.sleep(10)
        }
    }

    private fun head(speaker: AudioTrack): Long = speaker.playbackHeadPosition.toLong() and 0xffffffffL

    private fun loudness(buffer: ByteArray, size: Int): Float {
        var sum = 0.0
        for (i in 0 until size - 1 step 2) {
            val sample = (buffer[i + 1].toInt() shl 8) or (buffer[i].toInt() and 0xff)
            sum += sample.toDouble() * sample
        }
        return (sqrt(sum / (size / 2).coerceAtLeast(1)) / 6_000).toFloat().coerceIn(0f, 1f)
    }

    override fun play(item: String, pcm: ByteArray) {
        synchronized(lock) {
            if (!open || pcm.size < 2) return
            queue.addLast(pcm)
            sound.add(item, pcm.size / 2)
            quietUntil = SystemClock.elapsedRealtime() + ECHO_MS
        }
    }

    override val playing: String? get() = synchronized(lock) { track?.takeIf { open }?.let { sound.playing(head(it)) } }
    override fun waiting(item: String) = synchronized(lock) { track?.takeIf { open }?.let { sound.waiting(item, head(it)) } == true }
    override fun heardMs(item: String): Long = synchronized(lock) { track?.takeIf { open }?.let { sound.heardMs(item, head(it)) } ?: 0L }

    override fun hush() {
        synchronized(lock) {
            val speaker = track?.takeIf { open } ?: return
            queue.clear()
            // Stopping sets the player's own count back to zero, so the parts start again too.
            runCatching {
                speaker.pause()
                speaker.flush()
                speaker.play()
            }
            sound = PlayedSound()
        }
    }

    override fun close(): Unit = synchronized(lock) {
        open = false
        level = 0f
        queue.clear()
        focus.release()
        runCatching { echo?.release() }
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        runCatching { track?.pause(); track?.flush() }
        runCatching { track?.release() }
        echo = null
        recorder = null
        track = null
    }

    private companion object {
        /** 40 milliseconds. */
        const val CHUNK = LiveProtocol.SAMPLE_RATE * 2 * 40 / 1000
        /** The speaker is still sounding for a moment after the last of an answer was handed over. */
        const val ECHO_MS = 400L
        const val STUCK_MS = 150L
        val HEADPHONES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID)
    }
}
