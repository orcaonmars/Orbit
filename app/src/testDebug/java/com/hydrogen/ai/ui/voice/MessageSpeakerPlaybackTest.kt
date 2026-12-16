package com.hydrogen.ai.ui.voice

import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import com.hydrogen.ai.model.ReplyPlaybackPolicy
import com.hydrogen.ai.ui.MessageSpeaker
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MessageSpeakerPlaybackTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val audio get() = shadowOf(app.getSystemService(AudioManager::class.java))
    private val clock get() = shadowOf(Looper.getMainLooper())
    private val ended = mutableListOf<Pair<String, Boolean>>()
    private val speaker by lazy {
        MessageSpeaker(app).apply { onFinished = { id, finished -> ended.add(id to finished) } }
    }
    private val engine get() = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())

    @After fun close() = speaker.shutdown()

    private fun begin(network: Boolean = false) {
        ShadowTextToSpeech.addVoice(Voice("first", Locale.getDefault(), Voice.QUALITY_NORMAL,
            Voice.LATENCY_NORMAL, network, emptySet()))
        assertTrue(speaker.speak("reply", "One sentence. Two more words."))
        engine.onInitListener.onInit(TextToSpeech.SUCCESS)
    }

    @Test fun aFocusLossStopsSpeechAndLateCompletionCannotOpenTheMic() {
        begin()
        clock.runOneTask()
        val active = audio.lastAudioFocusRequest
        assertEquals(AudioAttributes.CONTENT_TYPE_SPEECH, active.audioFocusRequest.audioAttributes.contentType)
        active.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        active.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        clock.idle()
        assertSame(active.audioFocusRequest, audio.lastAbandonedAudioFocusRequest)
        assertNull(speaker.speakingId)
        assertTrue(engine.isStopped)
        assertTrue(ended.isEmpty())
    }

    @Test fun aDeniedFocusRequestCannotReadOrStartAnotherTurn() {
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        begin()
        clock.idle()
        assertNull(engine.lastSpokenText)
        assertNull(speaker.speakingId)
        assertEquals(listOf("reply" to false), ended)
    }

    @Test fun aNetworkOnlyDefaultDoesNotReceivePrivateReplies() {
        begin(network = true)
        clock.idle()
        assertNull(engine.lastSpokenText)
        assertNull(speaker.speakingId)
        assertEquals(listOf("reply" to false), ended)
    }

    @Test fun aStalledEngineCanBeReplacedWithoutSpeakingItsOldReply() {
        speaker.speak("old", "Not this one")
        val old = engine
        clock.idleFor(MessageSpeaker.ENGINE_INIT_MS, TimeUnit.MILLISECONDS)
        assertTrue(old.isShutdown)
        assertNull(speaker.speakingId)
        begin()
        old.onInitListener.onInit(TextToSpeech.SUCCESS)
        clock.idle()
        assertNull(old.lastSpokenText)
        assertEquals("One sentence. Two more words.", engine.lastSpokenText)
        assertEquals(listOf("old" to false, "reply" to true), ended)
        assertSame(audio.lastAudioFocusRequest.audioFocusRequest, audio.lastAbandonedAudioFocusRequest)
    }

    @Test fun pauseAndResumeIgnoreTheFlushedQueueAndItsDelayedFocusLoss() {
        begin()
        clock.runOneTask()
        val first = audio.lastAudioFocusRequest
        engine.utteranceProgressListener.onRangeStart("1:0", 14, 17, 0)
        clock.runOneTask()
        clock.runOneTask()
        speaker.pause()
        assertTrue(speaker.paused)
        assertSame(first.audioFocusRequest, audio.lastAbandonedAudioFocusRequest)
        speaker.resume()
        assertEquals("Two more words.", engine.lastSpokenText)
        first.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals("reply", speaker.speakingId)
        clock.idle()
        assertEquals(listOf("reply" to true), ended)
        assertFalse(speaker.paused)
    }

    @Test fun systemStopDoesNotCountAsFinishingTheReply() {
        begin()
        clock.runOneTask()
        engine.utteranceProgressListener.onStop("1:0", true)
        clock.idle()
        assertTrue(ended.isEmpty())
        assertTrue(engine.isStopped)
        assertNull(speaker.speakingId)
    }

    @Test fun resumeUsesAWordBoundaryAndNeverSplitsASupplementaryCharacter() {
        val chunks = listOf("Done", "One more word", "Last")
        assertEquals(listOf("more word", "Last"), ReplyPlaybackPolicy.remaining(chunks, 1, 4))
        assertEquals(chunks.drop(1), ReplyPlaybackPolicy.remaining(chunks, 1, Int.MAX_VALUE))
        val character = Character.toChars(0x20000).concatToString()
        assertEquals(listOf(character + " end"), ReplyPlaybackPolicy.remaining(listOf("a " + character + " end"), 0, 3))
    }
}
