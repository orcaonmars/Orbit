package com.hydrogen.ai.ui.voice

import android.Manifest
import android.media.AudioManager
import android.os.Bundle
import android.os.Looper
import android.speech.SpeechRecognizer
import com.hydrogen.ai.model.Dictation
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ManualVoiceTurnTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val speech by lazy { InAppSpeech(app) }
    private val turn by lazy { ManualVoiceTurn(app, speech) }
    private val clock get() = shadowOf(Looper.getMainLooper())
    private val engine get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private val audio get() = shadowOf(app.getSystemService(AudioManager::class.java))
    private val sends = mutableListOf<String>()
    private val errors = mutableListOf<String>()
    private fun start(hold: Boolean = true) = turn.begin(hold, { sends.add(it) }, { errors.add(it) }).also { clock.idle() }
    private fun words(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }

    @Before fun allow() = shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
    @After fun close() = turn.cancel()

    @Test fun earlyFinalCannotSendBeforeReleaseAndAShortPressCanStillCancelIt() {
        val lift = requireNotNull(start())
        engine.triggerOnResults(words("early"))
        assertFalse(speech.active)
        assertEquals("early", turn.preview)
        turn.finishTap()
        assertNull(start())
        assertTrue(sends.isEmpty())
        lift(false)
        lift(true)
        assertNull(turn.preview)
        val next = requireNotNull(start())
        engine.triggerOnResults(words("new"))
        lift(true)
        assertTrue(sends.isEmpty())
        next(true)
        next(true)
        assertEquals(listOf("new"), sends)
        assertFalse(turn.active)
    }

    @Test fun releaseStopsCaptureAndWaitsForOnlyTheFinalWordsFromThisTurn() {
        val lift = requireNotNull(start())
        val first = engine
        first.triggerOnPartialResults(words("not ready"))
        lift(true)
        assertTrue(speech.finishing)
        assertNull(start())
        first.triggerOnResults(words("final"))
        start(false)
        assertNotSame(first, engine)
        first.triggerOnResults(words("late"))
        turn.finishTap()
        turn.finishTap()
        engine.triggerOnResults(words("next"))
        clock.idleFor(2, TimeUnit.SECONDS)
        assertEquals(listOf("final", "next"), sends)
        assertTrue(errors.isEmpty())
        assertFalse(speech.active)
    }

    @Test fun ignoredPartialBusyAndSilentTurnsNeverRestartTheMicrophone() {
        val lift = requireNotNull(start())
        engine.triggerOnPartialResults(words("unfinished"))
        lift(true)
        clock.idleFor(Dictation.FINISH_GRACE_MS, TimeUnit.MILLISECONDS)
        assertEquals(Dictation.NO_SPEECH_MESSAGE, errors.single())
        start()
        engine.triggerOnError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        clock.idleFor(1, TimeUnit.SECONDS)
        assertFalse(speech.active)
        start()
        engine.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertFalse(turn.active)
        assertFalse(speech.active)
        assertTrue(sends.isEmpty())
    }

    @Test fun interruptedMicDeniedFocusAndPermissionLossAlwaysDiscardWords() {
        val lift = requireNotNull(start())
        val previous = audio.lastAudioFocusRequest
        previous.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        previous.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        engine.triggerOnResults(words("late"))
        lift(true)
        assertFalse(turn.active)
        assertFalse(speech.active)
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        assertNull(start())
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        start(false)
        engine.triggerOnResults(words("before loss"))
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        turn.finishTap()
        assertEquals(Dictation.MIC_PERMISSION_MESSAGE, errors.last())
        assertNull(start())
        assertFalse(turn.active)
        assertTrue(sends.isEmpty())
    }

    @Test fun leavingWhileFinishingDropsTheResultAndDoesNotRearm() {
        start(false)
        turn.finishTap()
        speech.inForeground = false
        engine.triggerOnResults(words("late"))
        assertTrue(sends.isEmpty())
        assertFalse(turn.active)
        assertNull(start())
        speech.inForeground = true
        clock.idleFor(1, TimeUnit.MINUTES)
        assertFalse(speech.active)
    }
}
