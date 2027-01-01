package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.components.OrbitNotices
import androidx.compose.runtime.mutableFloatStateOf
import android.content.Context
import androidx.annotation.StringRes
import com.hydrogen.ai.R
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.hydrogen.ai.ui.math.mathSpeech
import com.hydrogen.ai.ui.voice.SpeechFocus
import com.hydrogen.ai.model.PlaybackGeneration
import com.hydrogen.ai.model.ReplyPlaybackPolicy
import com.hydrogen.ai.model.SpeakableText
import com.hydrogen.ai.model.TtsVoiceRanker
import com.hydrogen.ai.model.VoiceConversation

/**
 * Reads replies aloud with the phone's own text-to-speech engine (on-device, free, no network of ours).
 * The engine is only started the first time someone taps "Read aloud". [speakingId] is the message
 * currently being read, so its button can turn into Stop.
 */
class MessageSpeaker(context: Context) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private val focus = SpeechFocus(appContext)
    private val initTimeout = Runnable { if (!ready) engineFailed() }
    private var ready = false

    var speakingId by mutableStateOf<String?>(null)
        private set

    /**
     * The sentence being read right now, for the voice chat caption. Follows the engine word by word where it
     * reports progress (onRangeStart); otherwise it shows the start of the part being read.
     */
    var caption by mutableStateOf<String?>(null)
        private set
    private var currentChunks: List<String> = emptyList()
    private var currentChunk = 0
    private var currentOffset = 0
    var paused by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    private val playback = PlaybackGeneration()

    /**
     * Called on the main thread with the message id when reading ends by itself: [finished] is true when
     * the whole message was read, false on an engine error. Not called after [stop]. Voice chat uses it to
     * listen again.
     */
    var onFinished: ((messageId: String, finished: Boolean) -> Unit)? = null

    /** Starts reading [markdown] for [messageId], or stops if that message is already being read. */
    fun toggle(messageId: String, markdown: String) {
        if (speakingId == messageId) {
            stop()
            return
        }
        speak(messageId, markdown)
    }

    /** Reads [markdown] aloud from the start. False when there is nothing speakable in it. */
    fun speak(messageId: String, markdown: String): Boolean {
        val chunks = SpeakableText.chunk(SpeakableText.fromMarkdown(markdown, codeNote = null, formula = ::mathSpeech))
        if (chunks.isEmpty()) return false
        playback.advance()
        paused = false
        currentChunks = chunks
        currentChunk = 0
        currentOffset = 0
        speakingId = messageId
        caption = null
        if (ready) speakNow() else ensureEngine()
        return true
    }

    fun stop() {
        playback.advance()
        paused = false
        currentChunks = emptyList()
        currentChunk = 0
        speakingId = null
        caption = null
        runCatching { tts?.stop() }
        focus.release()
    }

    /** Android speech has no pause primitive. Save the most recent word and flush the queue. */
    fun pause() {
        if (speakingId == null || paused) return
        playback.advance()
        paused = true
        runCatching { tts?.stop() }
        focus.release()
    }

    fun resume() {
        if (speakingId == null || !paused || currentChunks.isEmpty()) return
        paused = false
        playback.advance()
        currentChunks = ReplyPlaybackPolicy.remaining(currentChunks, currentChunk, currentOffset)
        currentChunk = 0
        currentOffset = 0
        if (ready) speakNow() else ensureEngine()
    }

    fun setPlaybackSpeed(value: Float) {
        val next = ReplyPlaybackPolicy.normalizeSpeed(value)
        if (next == speed) return
        speed = next
        runCatching { tts?.setSpeechRate(speed) }
        // Apply immediately from the last reported word.
        if (speakingId != null && !paused && ready) {
            pause()
            resume()
        }
    }

    fun shutdown() {
        stop()
        main.removeCallbacks(initTimeout)
        runCatching { tts?.shutdown() }
        tts = null
        ready = false
    }

    private fun engineFailed(@StringRes reason: Int = R.string.locale_read_aloud_needs_a_text_to_speech_engine) {
        val id = speakingId
        shutdown()
        if (id != null) {
            OrbitNotices.show(reason)
            onFinished?.invoke(id, false)
        }
    }

    private fun ensureEngine() {
        if (tts != null) return
        var created: TextToSpeech? = null
        try {
            created = TextToSpeech(appContext) { status ->
                main.post {
                    val engine = tts ?: return@post
                    if (!isCurrentEngine(engine, created) || ready) return@post
                    main.removeCallbacks(initTimeout)
                    if (status != TextToSpeech.SUCCESS) return@post engineFailed()
                    try {
                        if (engine.setOnUtteranceProgressListener(listener) != TextToSpeech.SUCCESS) {
                            return@post engineFailed()
                        }
                        engine.setAudioAttributes(focus.attributes)
                        engine.setSpeechRate(speed)
                        chooseBestVoice(engine)
                    } catch (_: RuntimeException) {
                        return@post engineFailed()
                    }
                    ready = true
                    if (!paused && speakingId != null) speakNow()
                }
            }
            tts = created
            main.postDelayed(initTimeout, ENGINE_INIT_MS)
        } catch (_: RuntimeException) {
            engineFailed()
        }
    }

    /** Swaps the engine's default voice for its best installed on-device voice in the phone's language, if any. */
    private fun chooseBestVoice(engine: TextToSpeech) {
        val locale = java.util.Locale.getDefault()
        val voices = engine.voices?.toList().orEmpty()
        val candidates = voices.map { v ->
            TtsVoiceRanker.Candidate(
                name = v.name,
                language = v.locale.language,
                country = v.locale.country,
                quality = v.quality,
                latency = v.latency,
                needsNetwork = v.isNetworkConnectionRequired,
                notInstalled = v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
            )
        }
        val best = TtsVoiceRanker.pick(candidates, locale.language, locale.country)
        voices.firstOrNull { it.name == best?.name }?.let { engine.voice = it }
    }

    private fun speakNow() {
        val engine = tts ?: return
        // A service may reject a voice change or silently revert to a network-only default.
        val voice = runCatching { engine.voice }.getOrNull()
        if (voice == null || voice.isNetworkConnectionRequired ||
            voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true
        ) {
            engineFailed(R.string.locale_install_an_offline_voice_in_your_phone_s)
            return
        }
        if (!focus.acquire(::stop)) {
            engineFailed(R.string.locale_another_app_is_using_audio_try_again_when)
            return
        }
        caption = VoiceConversation.captionAt(currentChunks.first(), 0)
        currentChunks.forEachIndexed { index, chunk ->
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = playback.utteranceId(index)
            val result = runCatching { engine.speak(chunk, mode, null, utteranceId) }
            if (result.getOrNull() != TextToSpeech.SUCCESS) {
                fail(utteranceId)
                return
            }
        }
    }

    private fun chunkIndex(utteranceId: String?): Int? =
        playback.indexOf(utteranceId)?.takeIf { it in currentChunks.indices }

    private fun fail(utteranceId: String?) {
        main.post {
            if (chunkIndex(utteranceId) == null) return@post
            val id = speakingId ?: return@post
            shutdown()
            onFinished?.invoke(id, false)
        }
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {
            main.post {
                val index = chunkIndex(utteranceId) ?: return@post
                if (speakingId == null || index < currentChunk || (index == currentChunk && currentOffset > 0)) return@post
                if (index != currentChunk) currentOffset = 0
                currentChunk = index
                currentChunks.getOrNull(index)?.let { caption = VoiceConversation.captionAt(it, 0) }
            }
        }

        override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
            main.post {
                if (speakingId == null) return@post
                val index = chunkIndex(utteranceId) ?: return@post
                val chunk = currentChunks[index]
                if (index < currentChunk || start !in chunk.indices) return@post
                if (index == currentChunk && start < currentOffset) return@post
                currentChunk = index
                currentOffset = start
                val next = VoiceConversation.captionAt(chunk, start)
                if (next != caption) caption = next
            }
        }

        override fun onDone(utteranceId: String?) {
            main.post {
                if (chunkIndex(utteranceId) != currentChunks.lastIndex) return@post
                val id = speakingId ?: return@post
                playback.advance()
                speakingId = null
                paused = false
                currentChunks = emptyList()
                currentChunk = 0
                caption = null
                focus.release()
                onFinished?.invoke(id, true)
            }
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {
            main.post { if (chunkIndex(utteranceId) != null) stop() }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) = fail(utteranceId)

        override fun onError(utteranceId: String?, errorCode: Int) = fail(utteranceId)
    }

    internal companion object {
        const val ENGINE_INIT_MS = 10_000L
        fun isCurrentEngine(active: Any?, callbackEngine: Any?): Boolean =
            active != null && active === callbackEngine
    }
}

@Composable
fun rememberMessageSpeaker(): MessageSpeaker {
    val context = LocalContext.current
    val speaker = remember(context) { MessageSpeaker(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { speaker.stop() }
    DisposableEffect(speaker) { onDispose { speaker.shutdown() } }
    return speaker
}
