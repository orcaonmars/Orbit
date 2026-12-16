package com.hydrogen.ai.ui.voice

import android.content.Intent
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import com.hydrogen.ai.model.Dictation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSpeechRecognizer
import java.util.concurrent.TimeUnit

/** Drive the actual recognition listener and its main-thread timeouts, without recording audio. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InAppSpeechTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val speech by lazy { InAppSpeech(app) }
    private val clock get() = shadowOf(Looper.getMainLooper())
    private val results = mutableListOf<String?>()
    private val failures = mutableListOf<String>()

    @After fun close() = speech.release()

    private fun listen(mode: InAppSpeech.Mode = InAppSpeech.Mode.TURN): ShadowSpeechRecognizer {
        speech.start(mode, { results.add(it) }, { failures.add(it) })
        clock.idle()
        assertTrue(failures.toString(), speech.active)
        return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    }

    private fun words(text: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text))
    }

    @Test fun noMatchDoesNotSendTheLastPartialAsAChatTurn() {
        val engine = listen()
        engine.triggerOnPartialResults(words("unfinished"))
        assertEquals("unfinished", speech.partial)
        engine.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertFalse(speech.active)
        assertEquals("", speech.partial)
        assertTrue(results.isEmpty())
        assertEquals(listOf(Dictation.NO_SPEECH_MESSAGE), failures)
    }

    @Test fun graceTimeoutCanKeepAnEditableDraftButCannotSendAnUnconfirmedTurn() {
        val engine = listen()
        engine.triggerOnPartialResults(words("not ready"))
        speech.finish()
        clock.idleFor(Dictation.FINISH_GRACE_MS, TimeUnit.MILLISECONDS)
        assertTrue(results.isEmpty())
        assertEquals(listOf(Dictation.NO_SPEECH_MESSAGE), failures)
        val dictation = listen(InAppSpeech.Mode.DICTATION)
        dictation.triggerOnPartialResults(words("review me"))
        speech.finish()
        clock.idleFor(Dictation.FINISH_GRACE_MS, TimeUnit.MILLISECONDS)
        assertEquals(listOf("review me"), results)
    }

    @Test fun finishingNeverReopensARecognizerAfterAServiceError() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val engine = listen()
        speech.finish()
        engine.triggerOnError(SpeechRecognizer.ERROR_CLIENT)
        clock.idleFor(2, TimeUnit.SECONDS)
        assertEquals(listOf(null), results)
        assertTrue(failures.isEmpty())
        assertFalse(speech.active)
        assertTrue(speech.usesOnDevice)
    }

    @Test fun onDeviceFailureRequiresANewTapBeforeChangingServices() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        @Suppress("DEPRECATION")
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE),
            ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = app.packageName; name = "Speech" } })
        val engine = listen()
        assertTrue(speech.usesOnDevice)
        engine.triggerOnError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        clock.idle()
        assertFalse(speech.active)
        assertFalse(speech.usesOnDevice)
        assertEquals(listOf(Dictation.SERVICE_RETRY_MESSAGE), failures)
        assertTrue(results.isEmpty())
        listen().triggerOnResults(words("another try"))
        assertEquals(listOf("another try"), results)
    }

    @Test fun retriesStayBoundedEvenWhenTheServiceReportsReadyBeforeBusy() {
        val engine = listen()
        repeat(4) {
            engine.triggerOnReadyForSpeech(Bundle())
            engine.triggerOnError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
            clock.idleFor(350, TimeUnit.MILLISECONDS)
        }
        assertFalse(speech.active)
        assertEquals(listOf(Dictation.errorMessage(Dictation.Error.RECOGNIZER_BUSY)), failures)
        assertTrue(results.isEmpty())
    }

    @Test fun finishDuringABusyRetryDoesNotTurnPartialWordsIntoASentMessage() {
        val engine = listen()
        engine.triggerOnPartialResults(words("unconfirmed"))
        engine.triggerOnError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        speech.finish()
        clock.idleFor(2, TimeUnit.SECONDS)
        assertFalse(speech.active)
        assertTrue(results.toString(), results.isEmpty())
        assertEquals(listOf(Dictation.NO_SPEECH_MESSAGE), failures)
    }

    @Test fun finishDuringABusyRetryKeepsAnEditableDraftOnlyOnce() {
        val engine = listen(InAppSpeech.Mode.DICTATION)
        engine.triggerOnPartialResults(words("keep for review"))
        engine.triggerOnError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)
        speech.finish()
        clock.idleFor(2, TimeUnit.SECONDS)
        assertFalse(speech.active)
        assertEquals(listOf("keep for review"), results)
        assertTrue(failures.isEmpty())
    }

    @Test fun cancelClearsPendingCompletionAndRejectsLatePermissionOrResults() {
        val engine = listen()
        engine.triggerOnPartialResults(words("discard"))
        speech.finish()
        speech.cancel()
        engine.triggerOnResults(words("late"))
        speech.inForeground = false
        speech.start(InAppSpeech.Mode.TURN, { results.add(it) }, { failures.add(it) })
        clock.idleFor(2, TimeUnit.SECONDS)
        assertFalse(speech.active)
        assertTrue(results.isEmpty())
        assertTrue(failures.isEmpty())
    }

    @Test fun permissionLossDropsWordsAndANewSessionCanFinishJustOnce() {
        val engine = listen()
        engine.triggerOnPartialResults(words("discard"))
        engine.triggerOnError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        assertTrue(results.isEmpty())
        assertEquals(listOf(Dictation.MIC_PERMISSION_MESSAGE), failures)
        val second = listen()
        speech.finish()
        second.triggerOnResults(words("final words"))
        clock.idleFor(2, TimeUnit.SECONDS)
        assertEquals(listOf("final words"), results)
        assertFalse(speech.active)
    }
}
