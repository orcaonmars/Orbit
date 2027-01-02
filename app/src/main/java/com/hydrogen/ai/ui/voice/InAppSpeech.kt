package com.hydrogen.ai.ui.voice

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hydrogen.ai.R
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.VoiceInputPolicy

/**
 * The phone's own speech recognizer, run inside Pagoda instead of the system's speech popup.
 *
 * - On-device recognition when the phone offers it (Android 12+), otherwise the phone's speech service.
 * - [Mode.DICTATION] keeps listening across pauses until you tap the check, leave the app, stay quiet for two minutes
 *   or reach the 45-minute cap. It never drops what it heard: if it stops early, the words go to the draft first.
 * - [Mode.TURN] hears one thing you say (voice chat) and ends when you stop talking.
 *
 * Pagoda never stores the audio; the recognizer only hands back text. Everything runs on the main thread.
 */
class InAppSpeech(context: Context) {
    enum class Mode { DICTATION, TURN }

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var recognizerOnDevice = false
    /** Only a new mic tap can switch an interrupted local session to the phone's speech service. */
    private var preferService by mutableStateOf(false)
    /** Bumped for every stretch of listening, so late callbacks from an earlier one are ignored. */
    private var generation = 0
    /** Bumped when a whole session starts or ends, for timers that outlive one stretch. */
    private var session = 0
    private var busyRetries = 0
    private var retryBusy = true

    private var startedAt = 0L
    private var lastSpeechAt: Long? = null
    private var peakSinceTick = 0f
    private var meter = Dictation.LevelMeter()
    /** Dictation moves to on-device speech at most once after losing its connection. */
    private var switchedOffline = false
    private var onResult: ((String?) -> Unit)? = null
    private var onFailure: ((String) -> Unit)? = null
    private var onInterrupted: ((String) -> Unit)? = null
    private var onNotice: ((String) -> Unit)? = null

    /** True while the app is on screen; voice chat checks it before it listens again. */
    var inForeground by mutableStateOf(true)
        internal set

    var active by mutableStateOf(false)
        private set
    var mode by mutableStateOf(Mode.DICTATION)
        private set
    /** Finished stretches of speech. */
    var committed by mutableStateOf("")
        private set
    /** Words still being recognized; shown muted until they're final. */
    var partial by mutableStateOf("")
        private set
    /** Recent mic levels for the waveform, oldest first. */
    var levels by mutableStateOf<List<Float>>(emptyList())
        private set
    /** Smoothed current mic level for the voice chat orb, 0 to 1. */
    var level by mutableFloatStateOf(0f)
        private set
    var elapsedMs by mutableLongStateOf(0L)
        private set
    /** The check was tapped and Pagoda is waiting for the last words. */
    var finishing by mutableStateOf(false)
        private set

    /** False when the phone has no speech recognizer Pagoda can use; the mic buttons are hidden then. */
    val available: Boolean by lazy {
        serviceAvailable() || onDeviceAvailable()
    }

    private fun serviceAvailable() =
        runCatching { SpeechRecognizer.isRecognitionAvailable(appContext) }.getOrDefault(false)

    /** Whether speech is turned into text on this phone (for the privacy note). */
    val usesOnDevice: Boolean get() = !preferService && onDeviceAvailable()

    private fun onDeviceAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext) }.getOrDefault(false)

    /**
     * Starts listening. [onResult] gets the text heard (null when nothing was said); [onFailure] gets a short
     * message when the recognizer fails before any words. When a dictation stops early after hearing words, they go
     * to [onResult] and the reason to [onInterrupted]. [onNotice] hears about a change that doesn't stop listening.
     * None is called after [cancel]. Starting again cancels the last session.
     */
    fun start(
        mode: Mode,
        onResult: (String?) -> Unit,
        onFailure: (String) -> Unit,
        retryBusy: Boolean = true,
        onInterrupted: ((String) -> Unit)? = null,
        onNotice: ((String) -> Unit)? = null
    ) {
        cancel()
        if (!inForeground) return
        this.mode = mode
        this.retryBusy = retryBusy
        this.onResult = onResult
        this.onFailure = onFailure
        this.onInterrupted = onInterrupted
        this.onNotice = onNotice
        switchedOffline = false
        meter = Dictation.LevelMeter()
        committed = ""
        partial = ""
        levels = emptyList()
        level = 0f
        elapsedMs = 0L
        finishing = false
        startedAt = SystemClock.elapsedRealtime()
        lastSpeechAt = null
        peakSinceTick = 0f
        active = true
        if (!listen()) return
        main.postDelayed(tick, Dictation.TICK_MS)
    }

    /** The check button: stop listening and keep the words, waiting briefly for the final ones. */
    fun finish() {
        if (!active || finishing) return
        finishing = true
        val id = session
        runCatching { recognizer?.stopListening() }
        main.postDelayed({ if (id == session) finishWithoutFinal() }, Dictation.FINISH_GRACE_MS)
    }

    // A partial is safe in an editable draft, never as an automatically sent voice turn.
    private fun finishWithoutFinal() {
        if (mode == Mode.DICTATION) complete(Dictation.transcript(committed, partial))
        else if (partial.isNotBlank()) fail(Dictation.NO_SPEECH_MESSAGE)
        else complete(null)
    }

    /** Stops now without waiting for final words. A dictation hands over what it heard; a voice turn is dropped. */
    fun stopKeepingWords() {
        val heard = if (active && mode == Mode.DICTATION) Dictation.transcript(committed, partial) else null
        if (heard != null) complete(heard) else cancel()
    }

    /** Stops and throws away whatever was heard. No callback. */
    fun cancel() {
        generation++
        session++
        busyRetries = 0
        main.removeCallbacks(tick)
        if (active) runCatching { recognizer?.cancel() }
        active = false
        finishing = false
        committed = ""
        partial = ""
        level = 0f
        onResult = null
        onFailure = null
        onInterrupted = null
        onNotice = null
    }

    /**
     * The app left the screen. Android takes the mic away from background apps, so listening stops, but a dictation
     * keeps every word it heard: they go to the draft as if the check had been tapped.
     */
    fun stopForBackground() {
        if (active && mode == Mode.DICTATION) fail(appContext.getString(R.string.dictation_left_app))
        release()
    }

    fun release() {
        cancel()
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        recognizer?.let { return it }
        val wantOnDevice = usesOnDevice
        val created = runCatching {
            // usesOnDevice is only true on API 31+ (see onDeviceAvailable).
            if (wantOnDevice) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
            } else {
                SpeechRecognizer.createSpeechRecognizer(appContext)
            }
        }.getOrNull()
        recognizerOnDevice = wantOnDevice && created != null
        recognizer = created
        return created
    }

    /** Starts one stretch of listening. False if no recognizer could be started (the failure was reported). */
    private fun listen(): Boolean {
        if (!inForeground || !active || finishing) return false
        val engine = ensureRecognizer()
        if (engine == null) {
            fail(Dictation.UNAVAILABLE_MESSAGE)
            return false
        }
        val gen = ++generation
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
        if (mode == Mode.DICTATION) {
            // Hints only: many recognizers ignore them, which is why dictation also restarts after each stretch.
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, Dictation.SEGMENT_SILENCE_MS)
            intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, Dictation.SEGMENT_SILENCE_MS)
        }
        return try {
            engine.setRecognitionListener(Listener(gen))
            engine.startListening(intent)
            true
        } catch (_: SecurityException) {
            fail(Dictation.MIC_PERMISSION_MESSAGE)
            false
        } catch (e: RuntimeException) {
            fail(Dictation.errorMessage(Dictation.Error.CLIENT))
            false
        }
    }

    private val tick: Runnable = object : Runnable {
        override fun run() {
            if (!active) return
            val now = SystemClock.elapsedRealtime()
            elapsedMs = now - startedAt
            levels = Dictation.pushLevel(levels, meter.next(peakSinceTick))
            level = Dictation.smooth(level, peakSinceTick)
            peakSinceTick = Dictation.MIN_LEVEL
            val cap = if (mode == Mode.DICTATION) Dictation.MAX_DICTATION_MS else Dictation.MAX_TURN_MS
            if (!finishing) {
                if (mode == Mode.DICTATION && Dictation.shouldAutoStop(now, startedAt, lastSpeechAt)) finish()
                else if (now - startedAt >= cap) finish()
            }
            if (active) main.postDelayed(this, Dictation.TICK_MS)
        }
    }

    private fun heardSpeech() {
        lastSpeechAt = SystemClock.elapsedRealtime()
    }

    private fun complete(text: String?) {
        if (!active) return
        val callback = onResult
        if (preferService && recognizerOnDevice) release() else cancel()
        callback?.invoke(text)
    }

    /**
     * Ends a session that went wrong. A dictation never loses what it heard: the words go to the result first and
     * the reason to [onInterrupted]. Without words, or in a voice turn, only the reason is reported.
     */
    private fun fail(message: String) {
        if (!active) return
        val kept = if (mode == Mode.DICTATION) Dictation.transcript(committed, partial) else null
        val result = onResult
        val failure = onFailure
        val interrupted = onInterrupted
        release()
        if (kept != null) {
            result?.invoke(kept)
            interrupted?.invoke(appContext.getString(R.string.dictation_words_kept, message))
        } else failure?.invoke(message)
    }

    /** The phone's speech service lost its connection mid-dictation: carry on with on-device speech. */
    private fun switchToOnDevice() {
        switchedOffline = true
        preferService = false
        runCatching { recognizer?.destroy() }
        recognizer = null
        onNotice?.invoke(appContext.getString(R.string.dictation_offline_switched))
        listenAgain(RESTART_DELAY_MS)
    }

    /** After one stretch of speech ends: dictation keeps going unless you're done; a voice turn ends. */
    private fun segmentEnded() {
        val now = SystemClock.elapsedRealtime()
        if (mode == Mode.TURN || finishing || Dictation.shouldAutoStop(now, startedAt, lastSpeechAt)) {
            complete(Dictation.transcript(committed, partial))
        } else {
            listenAgain(RESTART_DELAY_MS)
        }
    }

    /** Starts the next stretch a moment later; recognizers often report "busy" if restarted at once. */
    private fun listenAgain(delayMs: Long) {
        val id = session
        generation++
        main.postDelayed({
            if (id == session && active) {
                if (finishing) finishWithoutFinal() else listen()
            }
        }, delayMs)
    }

    private inner class Listener(private val gen: Int) : RecognitionListener {
        private fun current() = gen == generation && active

        // Some services report "ready" immediately before "busy". Bound retries even then.
        override fun onReadyForSpeech(params: Bundle?) = Unit

        override fun onBeginningOfSpeech() {
            if (current()) heardSpeech()
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (!current()) return
            peakSinceTick = maxOf(peakSinceTick, Dictation.normalize(rmsdB))
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current()) return
            val text = best(partialResults) ?: return
            if (text != partial) {
                partial = text
                heardSpeech()
            }
        }

        override fun onResults(results: Bundle?) {
            if (!current()) return
            val text = best(results)
            if (text == null) {
                if (mode == Mode.TURN || finishing) finishWithoutFinal() else segmentEnded()
                return
            }
            busyRetries = 0
            heardSpeech()
            committed = Dictation.transcript(committed, text).orEmpty()
            partial = ""
            if (committed.length >= Dictation.MAX_TRANSCRIPT_CHARS) complete(committed) else segmentEnded()
        }

        override fun onError(error: Int) {
            if (!current()) return
            when {
                error == Dictation.Error.INSUFFICIENT_PERMISSIONS -> fail(Dictation.MIC_PERMISSION_MESSAGE)
                finishing -> finishWithoutFinal()
                Dictation.isNoSpeech(error) && mode == Mode.TURN -> finishWithoutFinal()
                Dictation.isNoSpeech(error) -> segmentEnded()
                error == Dictation.Error.RECOGNIZER_BUSY && retryBusy && busyRetries < MAX_BUSY_RETRIES -> {
                    busyRetries++
                    listenAgain(BUSY_RETRY_DELAY_MS)
                    runCatching { recognizer?.cancel() }
                }
                mode == Mode.DICTATION && Dictation.shouldSwitchToOnDevice(
                    error, recognizerOnDevice, onDeviceAvailable(), switchedOffline
                ) -> {
                    // What this stretch had not finalized is kept before the new recognizer starts.
                    committed = Dictation.transcript(committed, partial).orEmpty()
                    partial = ""
                    switchToOnDevice()
                }
                // Never reopen a different microphone service under an on-device privacy notice.
                Dictation.shouldFallBackToService(error, recognizerOnDevice) && serviceAvailable() -> {
                    preferService = true
                    fail(Dictation.SERVICE_RETRY_MESSAGE)
                }
                mode == Mode.DICTATION && Dictation.isNetworkLoss(error) ->
                    fail(appContext.getString(R.string.dictation_connection_lost))
                else -> fail(Dictation.errorMessage(error))
            }
        }

        private fun best(bundle: Bundle?): String? = VoiceInputPolicy.bestTranscript(
            bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
        )
    }

    private companion object {
        const val RESTART_DELAY_MS = 120L
        const val BUSY_RETRY_DELAY_MS = 300L
        const val MAX_BUSY_RETRIES = 3
    }
}

/** One recognizer for the whole chat screen; it stops when the app leaves the screen and is freed with it. */
@Composable
fun rememberInAppSpeech(): InAppSpeech {
    val context = LocalContext.current
    val speech = remember(context) { InAppSpeech(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(speech, lifecycleOwner) {
        speech.inForeground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> speech.inForeground = true
                Lifecycle.Event.ON_STOP -> {
                    speech.inForeground = false
                    // Android cuts background apps off the mic anyway; stop cleanly, keeping dictated words.
                    speech.stopForBackground()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            speech.inForeground = false
            speech.release()
        }
    }
    return speech
}
