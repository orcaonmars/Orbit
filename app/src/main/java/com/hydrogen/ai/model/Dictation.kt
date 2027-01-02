package com.hydrogen.ai.model

/**
 * Pure rules for in-app voice input: the dictation bar under the composer and the listening part of voice chat.
 * The phone's own speech recognizer runs inside Pagoda (no system popup); these rules turn its callbacks into
 * what the screen shows and decide when listening stops, so they can be unit tested without a device.
 */
object Dictation {
    /** Bars in the dictation waveform, oldest on the left. */
    const val BAR_COUNT = 28

    /** One new bar per tick, so the waveform shows about the last 2.2 seconds. */
    const val TICK_MS = 80L

    /**
     * The pause that ends one stretch of recognition. Dictation starts the next stretch at once, so a pause like this
     * never ends a dictation; it only tells the recognizer to hand over what it heard.
     */
    const val SEGMENT_SILENCE_MS = 3_000L

    /** Dictation keeps going through pauses. Only this much quiet, like a forgotten mic, stops it by itself. */
    const val SILENCE_STOP_MS = 120_000L

    /** Before the first word, people get a little longer to start talking. */
    const val FIRST_WORD_WAIT_MS = 20_000L

    /** Hard cap on one dictation, long enough for a half-hour talk, so a forgotten mic still never stays on. */
    const val MAX_DICTATION_MS = 45 * 60_000L

    /** Longest dictated text kept: about 45 minutes of fast speech. One recognizer stretch is still capped lower. */
    const val MAX_TRANSCRIPT_CHARS = 60_000

    /** Hard cap on one voice chat turn. */
    const val MAX_TURN_MS = 60_000L

    /** After the check button, how long to wait for the recognizer's final words before keeping what was heard. */
    const val FINISH_GRACE_MS = 1_500L

    /** Quietest bar, so silence still shows a calm row of dots instead of nothing. */
    const val MIN_LEVEL = 0.08f

    // SpeechRecognizer.onRmsChanged reports roughly -2 dB for silence and 6 to 12 dB for speech.
    private const val RMS_FLOOR_DB = -2f
    private const val RMS_CEIL_DB = 12f

    /**
     * Maps the recognizer's RMS dB to a level between [MIN_LEVEL] and 1. The S-curve keeps quiet sounds low and
     * lets loud ones reach the top, so loud and quiet speech look clearly different.
     */
    fun normalize(rmsDb: Float): Float {
        if (rmsDb.isNaN()) return MIN_LEVEL
        val t = ((rmsDb - RMS_FLOOR_DB) / (RMS_CEIL_DB - RMS_FLOOR_DB)).coerceIn(0f, 1f)
        return MIN_LEVEL + (1f - MIN_LEVEL) * (t * t * (3f - 2f * t))
    }

    /**
     * Turns the recognizer's coarse loudness (about 12 readings a second) into lively bars: an envelope that rises
     * quickly and falls gently, a gain that follows how loud this speaker is, and a steady variation between
     * neighbouring bars so speech never draws as a flat row.
     */
    class LevelMeter {
        private var envelope = MIN_LEVEL
        private var loudest = GAIN_FLOOR
        private var count = 0L

        /** The next bar from the loudest level heard since the last one. */
        fun next(peak: Float): Float {
            val target = if (peak.isNaN()) MIN_LEVEL else peak.coerceIn(MIN_LEVEL, 1f)
            envelope += (target - envelope) * (if (target > envelope) ATTACK else RELEASE)
            loudest = maxOf(GAIN_FLOOR, loudest * GAIN_DECAY, envelope)
            val shown = ((envelope - MIN_LEVEL) / (loudest - MIN_LEVEL)).coerceIn(0f, 1f)
            val bar = MIN_LEVEL + (1f - MIN_LEVEL) * shown * variation(count++)
            return bar.coerceIn(MIN_LEVEL, 1f)
        }

        private companion object {
            const val ATTACK = 0.7f
            const val RELEASE = 0.3f
            /** Quiet rooms stay quiet: the gain never stretches less than this to full height. */
            const val GAIN_FLOOR = 0.45f
            const val GAIN_DECAY = 0.985f
        }
    }

    /** A fixed, uneven pattern between 0.45 and 1, so neighbouring bars differ the way speech does. */
    internal fun variation(index: Long): Float {
        var x = index * -0x61c8864680b583ebL + 0x1234567L
        x = (x xor (x ushr 31)) * -0x40a7b892e31b1a47L
        x = x xor (x ushr 29)
        val unit = ((x ushr 40) and 0xFFFF).toFloat() / 0xFFFF
        return 0.45f + 0.55f * unit
    }

    /** Adds the newest level on the right and keeps the last [size]; the oldest drops off the left. */
    fun pushLevel(history: List<Float>, level: Float, size: Int = BAR_COUNT): List<Float> {
        val safeLevel = if (level.isNaN()) MIN_LEVEL else level.coerceIn(0f, 1f)
        val next = history + safeLevel
        return if (next.size > size) next.takeLast(size) else next
    }

    /** Exactly [size] bars to draw: quiet bars on the left until the history fills up. */
    fun bars(history: List<Float>, size: Int = BAR_COUNT): List<Float> {
        val recent = history.takeLast(size)
        return List(size - recent.size) { MIN_LEVEL } + recent
    }

    /** Eases the orb toward the newest level: quick to rise, slower to fall, so it doesn't flicker. */
    fun smooth(previous: Float, target: Float): Float {
        val base = if (previous.isNaN()) MIN_LEVEL else previous.coerceIn(0f, 1f)
        if (target.isNaN()) return base
        val weight = if (target > base) 0.55f else 0.2f
        return (base + (target - base) * weight).coerceIn(0f, 1f)
    }

    /** Timer text: "0:07", "1:05", "12:00". */
    fun formatElapsed(ms: Long): String {
        val seconds = ms.coerceAtLeast(0L) / 1_000L
        return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
    }

    /** What a screen reader hears for the waveform and timer: "Recording, 7 seconds". */
    fun recordingLabel(ms: Long): String {
        val seconds = (ms.coerceAtLeast(0L) / 1_000L).toInt()
        val minutes = seconds / 60
        val rest = seconds % 60
        fun unit(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"
        return when {
            minutes == 0 -> "Recording, ${unit(rest, "second")}"
            rest == 0 -> "Recording, ${unit(minutes, "minute")}"
            else -> "Recording, ${unit(minutes, "minute")} ${unit(rest, "second")}"
        }
    }

    /**
     * True when dictation should stop by itself: [SILENCE_STOP_MS] after the last word heard, [FIRST_WORD_WAIT_MS]
     * when nothing has been heard yet, and always at [MAX_DICTATION_MS].
     */
    fun shouldAutoStop(nowMs: Long, startedMs: Long, lastSpeechMs: Long?): Boolean {
        if (nowMs < startedMs) return true
        val elapsed = (nowMs - startedMs).toULong()
        if (elapsed >= MAX_DICTATION_MS.toULong()) return true
        return if (lastSpeechMs == null) {
            elapsed >= FIRST_WORD_WAIT_MS.toULong()
        } else {
            val clampedLastSpeech = lastSpeechMs.coerceIn(startedMs, nowMs)
            (nowMs - clampedLastSpeech).toULong() >= SILENCE_STOP_MS.toULong()
        }
    }

    /** Joins recognized pieces with single spaces, skipping blanks. */
    fun join(vararg parts: String?): String =
        parts.mapNotNull { part -> part?.trim()?.takeIf { it.isNotEmpty() } }.joinToString(" ")

    /** The text to keep when listening ends: what was heard so far, capped, or null if nothing. */
    fun transcript(committed: String, partial: String): String? {
        val text = VoiceInputPolicy.mergeIntoDraft(committed.trim(), partial)
        if (text.isEmpty()) return null
        val max = MAX_TRANSCRIPT_CHARS
        if (text.length <= max) return text
        val end = if (max > 0 && text[max - 1].isHighSurrogate()) max - 1 else max
        return text.substring(0, end).takeIf { it.isNotEmpty() }
    }

    /**
     * SpeechRecognizer error codes (same values as android.speech.SpeechRecognizer.ERROR_*), kept here so the
     * rules stay plain Kotlin.
     */
    object Error {
        const val NETWORK_TIMEOUT = 1
        const val NETWORK = 2
        const val AUDIO = 3
        const val SERVER = 4
        const val CLIENT = 5
        const val SPEECH_TIMEOUT = 6
        const val NO_MATCH = 7
        const val RECOGNIZER_BUSY = 8
        const val INSUFFICIENT_PERMISSIONS = 9
        const val TOO_MANY_REQUESTS = 10
        const val SERVER_DISCONNECTED = 11
        const val LANGUAGE_NOT_SUPPORTED = 12
        const val LANGUAGE_UNAVAILABLE = 13
        const val CANNOT_CHECK_SUPPORT = 14
        const val CANNOT_LISTEN_TO_DOWNLOAD_EVENTS = 15
    }

    /** The connection to the phone's speech service dropped or never came back. */
    fun isNetworkLoss(code: Int): Boolean =
        code == Error.NETWORK || code == Error.NETWORK_TIMEOUT || code == Error.SERVER_DISCONNECTED

    /**
     * True when a dictation that lost its connection should carry on with on-device recognition: only from the
     * phone's speech service, only once per dictation, and only when this phone can recognize speech by itself.
     * Moving to on-device keeps speech on the phone, so it never widens what the privacy note promised.
     */
    fun shouldSwitchToOnDevice(code: Int, onDevice: Boolean, onDeviceAvailable: Boolean, alreadySwitched: Boolean): Boolean =
        isNetworkLoss(code) && !onDevice && onDeviceAvailable && !alreadySwitched

    /** "Nothing was said" rather than a fault: dictation keeps listening, voice chat waits for you. */
    fun isNoSpeech(code: Int): Boolean = code == Error.NO_MATCH || code == Error.SPEECH_TIMEOUT

    /**
     * True when the on-device recognizer failed in a way the phone's regular speech service may not, for example
     * because the language pack isn't downloaded. Offer that service on a new mic tap, never mid-turn.
     */
    fun shouldFallBackToService(code: Int, onDevice: Boolean): Boolean = onDevice && code in setOf(
        Error.CLIENT, Error.SERVER, Error.SERVER_DISCONNECTED, Error.LANGUAGE_NOT_SUPPORTED,
        Error.LANGUAGE_UNAVAILABLE, Error.CANNOT_CHECK_SUPPORT, Error.CANNOT_LISTEN_TO_DOWNLOAD_EVENTS
    )

    const val NO_SPEECH_MESSAGE = "Didn't catch that. Try again."
    const val SERVICE_RETRY_MESSAGE = "On-device speech stopped. Tap to try your phone's speech recognition."
    const val MIC_PERMISSION_MESSAGE = "Pagoda needs the microphone to hear you."
    const val ON_DEVICE_NOTE = "Speech is turned into text on this phone."
    const val SERVICE_NOTE = "Your phone's speech recognition turns speech into text. Pagoda doesn't keep the audio."
    const val UNAVAILABLE_MESSAGE = "This phone has no speech recognition Pagoda can use."

    /** What happened plus the fix, in Pagoda's voice. */
    fun errorMessage(code: Int): String = when (code) {
        Error.NO_MATCH, Error.SPEECH_TIMEOUT -> NO_SPEECH_MESSAGE
        Error.NETWORK, Error.NETWORK_TIMEOUT ->
            "Your phone's speech recognition needs the internet. Check your network, then try again."
        Error.AUDIO -> "Couldn't use the microphone. Close other apps that are using it, then try again."
        Error.INSUFFICIENT_PERMISSIONS -> MIC_PERMISSION_MESSAGE
        Error.RECOGNIZER_BUSY, Error.TOO_MANY_REQUESTS ->
            "Your phone's speech recognition is busy. Wait a moment, then try again."
        Error.LANGUAGE_NOT_SUPPORTED, Error.LANGUAGE_UNAVAILABLE ->
            "Your phone's speech recognition doesn't have your language yet. Add it in the phone's settings."
        else -> "Speech input stopped. Try again."
    }
}
