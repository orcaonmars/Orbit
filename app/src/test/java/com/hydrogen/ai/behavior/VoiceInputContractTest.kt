package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.model.VoiceInputPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceInputContractTest {

    private val eps = 0.0001f

    @Test
    fun waveformSessionFeedsNormalizedLevelsIntoPaddedBars() {
        var history = emptyList<Float>()
        listOf(-2f, 12f, 5f).forEach { db -> history = Dictation.pushLevel(history, Dictation.normalize(db)) }

        assertEquals(3, history.size)
        val bars = Dictation.bars(history)
        assertEquals(Dictation.BAR_COUNT, bars.size)
        bars.take(Dictation.BAR_COUNT - 3).forEach { assertEquals(Dictation.MIN_LEVEL, it, eps) }
        assertEquals(Dictation.MIN_LEVEL, bars[Dictation.BAR_COUNT - 3], eps)
        assertEquals(1f, bars[Dictation.BAR_COUNT - 2], eps)
        assertEquals(0.54f, bars[Dictation.BAR_COUNT - 1], eps)

        val trimmed = Dictation.pushLevel(listOf(0.1f, 0.2f), 0.3f, size = 2)
        assertEquals(listOf(0.2f, 0.3f), trimmed)
        assertEquals(listOf(0.2f, 0.3f), Dictation.bars(listOf(0.1f, 0.2f, 0.3f), size = 2))
        assertEquals(List(3) { Dictation.MIN_LEVEL }, Dictation.bars(emptyList(), size = 3))
    }

    @Test
    fun orbEasesMonotonicallyUpThenDownAcrossManyTicks() {
        assertEquals(0.586f, Dictation.smooth(Dictation.MIN_LEVEL, 1f), eps)
        assertEquals(0.816f, Dictation.smooth(1f, Dictation.MIN_LEVEL), eps)

        var level = Dictation.MIN_LEVEL
        repeat(10) {
            val next = Dictation.smooth(level, 1f)
            assertTrue(next > level)
            assertTrue(next <= 1f)
            level = next
        }
        assertTrue(level > 0.99f)

        level = 1f
        repeat(10) {
            val next = Dictation.smooth(level, Dictation.MIN_LEVEL)
            assertTrue(next < level)
            assertTrue(next > Dictation.MIN_LEVEL)
            level = next
        }

        assertEquals(0.9f, Dictation.smooth(2f, 0.5f), eps)
        assertEquals(0.275f, Dictation.smooth(-1f, 0.5f), eps)
    }

    @Test
    fun timerTextAndScreenReaderLabelAgreeAcrossMinuteBoundaries() {
        assertEquals("0:00", Dictation.formatElapsed(0))
        assertEquals("Recording, 0 seconds", Dictation.recordingLabel(0))
        assertEquals("Recording, 0 seconds", Dictation.recordingLabel(-1))

        assertEquals("0:59", Dictation.formatElapsed(59_999))
        assertEquals("Recording, 59 seconds", Dictation.recordingLabel(59_999))

        assertEquals("1:00", Dictation.formatElapsed(60_000))
        assertEquals("1:01", Dictation.formatElapsed(61_000))
        assertEquals("Recording, 1 minute 1 second", Dictation.recordingLabel(61_000))

        assertEquals("45:00", Dictation.formatElapsed(Dictation.MAX_DICTATION_MS))
        assertEquals("Recording, 45 minutes", Dictation.recordingLabel(Dictation.MAX_DICTATION_MS))

        assertEquals("60:00", Dictation.formatElapsed(3_600_000))
        assertEquals("Recording, 60 minutes", Dictation.recordingLabel(3_600_000))
    }

    @Test
    fun autoStopFollowsARealisticSpeechTimeline() {
        val start = 10_000L
        assertFalse(Dictation.shouldAutoStop(nowMs = start + 19_999, startedMs = start, lastSpeechMs = null))
        assertTrue(Dictation.shouldAutoStop(nowMs = start + 20_000, startedMs = start, lastSpeechMs = null))

        val firstWord = start + 6_500
        assertFalse(Dictation.shouldAutoStop(nowMs = start + 7_000, startedMs = start, lastSpeechMs = firstWord))
        // A long thinking pause keeps the dictation going.
        assertFalse(Dictation.shouldAutoStop(nowMs = firstWord + 45_000, startedMs = start, lastSpeechMs = firstWord))
        assertFalse(Dictation.shouldAutoStop(nowMs = firstWord + 119_999, startedMs = start, lastSpeechMs = firstWord))
        assertTrue(Dictation.shouldAutoStop(nowMs = firstWord + 120_000, startedMs = start, lastSpeechMs = firstWord))

        val almostCap = start + Dictation.MAX_DICTATION_MS - 1
        assertFalse(Dictation.shouldAutoStop(nowMs = almostCap, startedMs = start, lastSpeechMs = almostCap))
        val cap = start + Dictation.MAX_DICTATION_MS
        assertTrue(Dictation.shouldAutoStop(nowMs = cap, startedMs = start, lastSpeechMs = cap))
    }

    @Test
    fun partialDictationStateProgressesIntoCommittedTranscript() {
        assertEquals("remind", Dictation.transcript("", "remind"))
        assertEquals("remind me", Dictation.transcript("", "remind me"))
        assertEquals("remind me to", Dictation.transcript("remind me to", ""))
        assertEquals("remind me to buy milk", Dictation.transcript("remind me to", " buy milk "))
        assertEquals("remind me to", Dictation.transcript("remind me to", "   "))
        assertNull(Dictation.transcript("", ""))
        assertEquals("line next", Dictation.join("line\n", "\tnext"))
    }

    @Test
    fun capCutsOverflowingPartialAndDropsWholeTrailingEmoji() {
        val max = Dictation.MAX_TRANSCRIPT_CHARS
        val committedMid = "a".repeat(max - 3)
        val cutWord = Dictation.transcript(committedMid, "bcdef")!!
        assertEquals(max, cutWord.length)
        assertEquals("$committedMid bc", cutWord)

        val emojiOverflow = Dictation.transcript(committedMid, "x\uD83D\uDE00")!!
        assertEquals("$committedMid x", emojiOverflow)
        assertEquals(max - 1, emojiOverflow.length)
        assertFalse(emojiOverflow.last().isSurrogate())
    }

    @Test
    fun dictatedPiecesMergeIntoDraftWithPunctuationAwareSpacing() {
        var draft = "Email Sam"
        draft = VoiceInputPolicy.mergeIntoDraft(draft, Dictation.transcript("about the", " meeting").orEmpty())
        assertEquals("Email Sam about the meeting", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, ",")
        assertEquals("Email Sam about the meeting,", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "tomorrow")
        assertEquals("Email Sam about the meeting, tomorrow", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "?")
        assertEquals("Email Sam about the meeting, tomorrow?", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, Dictation.transcript("", " ").orEmpty())
        assertEquals("Email Sam about the meeting, tomorrow?", draft)

        assertEquals("Note: call", VoiceInputPolicy.mergeIntoDraft("Note: ", "call"))
        assertEquals("Hello (aside)", VoiceInputPolicy.mergeIntoDraft("Hello", "(aside)"))
    }

    @Test
    fun micButtonHidesOnceRecognizerResultLandsInDraft() {
        var draft = ""
        assertTrue(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))

        val empty = VoiceInputPolicy.bestTranscript(emptyList())
        assertNull(empty)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, empty.orEmpty())
        assertEquals("", draft)
        assertTrue(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))

        val heard = VoiceInputPolicy.bestTranscript(listOf(null, "  ", " set a timer "))
        assertEquals("set a timer", heard)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, heard!!)
        assertEquals("set a timer", draft)
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))

        assertTrue(VoiceInputPolicy.showMicInsteadOfSend(true, false, "  ", false))
        assertEquals("x", VoiceInputPolicy.mergeIntoDraft("  ", "x"))
    }

    @Test
    fun recognizerErrorsRouteToRetryFallbackOrMessage() {
        val timeout = Dictation.Error.SPEECH_TIMEOUT
        assertTrue(Dictation.isNoSpeech(timeout))
        assertFalse(Dictation.shouldFallBackToService(timeout, onDevice = true))
        assertEquals(Dictation.NO_SPEECH_MESSAGE, Dictation.errorMessage(timeout))

        val language = Dictation.Error.LANGUAGE_UNAVAILABLE
        assertFalse(Dictation.isNoSpeech(language))
        assertTrue(Dictation.shouldFallBackToService(language, onDevice = true))
        assertFalse(Dictation.shouldFallBackToService(language, onDevice = false))
        assertEquals(
            "Your phone's speech service doesn't have your language yet. Add it in the phone's settings, then try again.",
            Dictation.errorMessage(language)
        )

        assertFalse(Dictation.shouldFallBackToService(Dictation.Error.NETWORK, onDevice = true))
        assertEquals(
            "Your phone's speech service needs a connection. Check it, then try again.",
            Dictation.errorMessage(Dictation.Error.NETWORK)
        )

        assertTrue(Dictation.shouldFallBackToService(Dictation.Error.SERVER, onDevice = true))
        assertEquals("Speech input stopped. Try again.", Dictation.errorMessage(Dictation.Error.SERVER))

        assertFalse(Dictation.shouldFallBackToService(Dictation.Error.RECOGNIZER_BUSY, onDevice = true))
        assertEquals(
            "Your phone's speech service is busy. Wait a moment, then try again.",
            Dictation.errorMessage(Dictation.Error.RECOGNIZER_BUSY)
        )

        assertFalse(Dictation.shouldFallBackToService(99, onDevice = true))
        assertEquals("Speech input stopped. Try again.", Dictation.errorMessage(99))
    }

    @Test
    fun voiceChatListeningStatusAndStopPhraseNormalization() {
        assertEquals("Mic off", VoiceConversation.status(VoiceConversation.Phase.LISTENING, muted = true, listening = true))
        assertEquals("Listening", VoiceConversation.status(VoiceConversation.Phase.LISTENING, muted = false, listening = true))
        assertEquals("Tap to talk", VoiceConversation.status(VoiceConversation.Phase.LISTENING, muted = false, listening = false))
        assertEquals("Thinking", VoiceConversation.status(VoiceConversation.Phase.THINKING, muted = true, listening = true))
        assertEquals(
            "Speaking. Tap to interrupt.",
            VoiceConversation.status(VoiceConversation.Phase.SPEAKING, muted = false, listening = false)
        )

        assertTrue(VoiceConversation.isStopPhrase("Good-bye."))
        assertTrue(VoiceConversation.isStopPhrase("END   CHAT"))
        assertTrue(VoiceConversation.isStopPhrase("Thats all"))
        assertFalse(VoiceConversation.isStopPhrase("stop stop"))
        assertFalse(VoiceConversation.isStopPhrase(""))
    }
}
