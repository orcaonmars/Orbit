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
    private val interruptions = mutableListOf<String>()
    private val notices = mutableListOf<String>()

    @After fun close() = speech.release()

    private fun listen(mode: InAppSpeech.Mode = InAppSpeech.Mode.TURN): ShadowSpeechRecognizer {
        speech.start(mode, { results.add(it) }, { failures.add(it) })
        clock.idle()
        assertTrue(failures.toString(), speech.active)
        return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    }

    private fun dictate(): ShadowSpeechRecognizer {
        speech.start(InAppSpeech.Mode.DICTATION, { results.add(it) }, { failures.add(it) },
            onInterrupted = { interruptions.add(it) }, onNotice = { notices.add(it) })
        clock.idle()
        assertTrue(failures.toString(), speech.active)
        return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    }

    private fun latest() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

    private fun addSpeechService() {
        @Suppress("DEPRECATION")
        shadowOf(app.packageManager).addResolveInfoForIntent(Intent(RecognitionService.SERVICE_INTERFACE),
            ResolveInfo().apply { serviceInfo = ServiceInfo().apply { packageName = app.packageName; name = "Speech" } })
    }

    private fun string(id: Int, vararg args: Any) = app.getString(id, *args)

    @Test fun dictationKeepsListeningThroughLongPausesAndPastThreeMinutes() {
        dictate()
        // Speak every 40 seconds for five minutes; each stretch ends and the next starts by itself.
        repeat(8) { i ->
            latest().triggerOnResults(words("part $i"))
            clock.idleFor(40, TimeUnit.SECONDS)
            assertTrue("stopped after part $i", speech.active)
        }
        assertTrue(speech.elapsedMs >= 5 * 60_000L)
        speech.finish()
        latest().triggerOnResults(words("end"))
        clock.idleFor(2, TimeUnit.SECONDS)
        assertEquals(listOf((0 until 8).joinToString(" ") { "part $it" } + " end"), results)
        assertTrue(failures.isEmpty() && interruptions.isEmpty())
    }

    @Test fun aForgottenMicStillStopsAndKeepsWhatWasSaid() {
        dictate().triggerOnResults(words("note to self"))
        // Two quiet minutes, then the usual short wait for any final words.
        clock.idleFor(Dictation.SILENCE_STOP_MS + Dictation.FINISH_GRACE_MS + 500, TimeUnit.MILLISECONDS)
        assertFalse(speech.active)
        assertEquals(listOf("note to self"), results)
    }

    @Test fun aDroppedConnectionKeepsEveryWordAndSaysWhatHappened() {
        val engine = dictate()
        engine.triggerOnResults(words("first stretch"))
        clock.idleFor(1, TimeUnit.SECONDS)
        latest().triggerOnPartialResults(words("still being heard"))
        latest().triggerOnError(SpeechRecognizer.ERROR_NETWORK)
        assertFalse(speech.active)
        assertEquals(listOf("first stretch still being heard"), results)
        assertTrue(failures.isEmpty())
        assertEquals(listOf(string(com.hydrogen.ai.R.string.dictation_words_kept,
            string(com.hydrogen.ai.R.string.dictation_connection_lost))), interruptions)
    }

    @Test fun aDroppedConnectionBeforeAnyWordsOffersToTryAgain() {
        dictate().triggerOnError(SpeechRecognizer.ERROR_NETWORK_TIMEOUT)
        assertTrue(results.isEmpty())
        assertEquals(listOf(string(com.hydrogen.ai.R.string.dictation_connection_lost)), failures)
    }

    @Test fun losingTheConnectionMovesToOnDeviceSpeechAndKeepsListening() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        addSpeechService()
        // An earlier on-device failure moved this phone to its speech service.
        listen().triggerOnError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        clock.idle()
        failures.clear()
        assertFalse(speech.usesOnDevice)
        val service = dictate()
        service.triggerOnPartialResults(words("before the tunnel"))
        service.triggerOnError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        clock.idleFor(1, TimeUnit.SECONDS)
        assertTrue(speech.active)
        assertTrue(speech.usesOnDevice)
        assertEquals(listOf(string(com.hydrogen.ai.R.string.dictation_offline_switched)), notices)
        val onDevice = latest()
        assertTrue(onDevice !== service)
        speech.finish()
        onDevice.triggerOnResults(words("after the tunnel"))
        clock.idleFor(2, TimeUnit.SECONDS)
        assertEquals(listOf("before the tunnel after the tunnel"), results)
        assertTrue(failures.isEmpty() && interruptions.isEmpty())
    }

    @Test fun leavingTheAppKeepsDictatedWordsButNotAVoiceTurn() {
        dictate().triggerOnResults(words("half a"))
        clock.idleFor(1, TimeUnit.SECONDS)
        latest().triggerOnPartialResults(words("thought"))
        speech.stopForBackground()
        assertFalse(speech.active)
        assertEquals(listOf("half a thought"), results)
        assertEquals(listOf(string(com.hydrogen.ai.R.string.dictation_words_kept,
            string(com.hydrogen.ai.R.string.dictation_left_app))), interruptions)
        results.clear()
        listen().triggerOnPartialResults(words("unsent turn"))
        speech.stopForBackground()
        assertTrue(results.isEmpty())
        assertEquals(1, interruptions.size)
    }

    @Test fun anOnDeviceFailureMidDictationKeepsTheWordsAndExplains() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        addSpeechService()
        dictate().triggerOnPartialResults(words("keep these"))
        latest().triggerOnError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        assertEquals(listOf("keep these"), results)
        assertEquals(listOf(string(com.hydrogen.ai.R.string.dictation_words_kept, Dictation.SERVICE_RETRY_MESSAGE)), interruptions)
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
