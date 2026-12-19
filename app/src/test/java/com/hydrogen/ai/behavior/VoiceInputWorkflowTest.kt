package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.model.VoiceInputPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceInputWorkflowTest {

    private fun msg(id: String, role: MessageRole, content: String, status: MessageStatus = MessageStatus.COMPLETED) =
        ChatMessage(id = id, correlationId = id, role = role, content = content, createdAtEpochMs = 0L, status = status)

    /** Ticks the dictation clock like the UI does and returns the first tick at which listening stops by itself. */
    private fun firstAutoStopTick(startedMs: Long, speechAtMs: List<Long>): Long {
        var now = startedMs
        while (now - startedMs <= Dictation.MAX_DICTATION_MS) {
            val lastSpeech = speechAtMs.filter { it <= now }.maxOrNull()
            if (Dictation.shouldAutoStop(now, startedMs, lastSpeech)) return now
            now += Dictation.TICK_MS
        }
        throw AssertionError("dictation never stopped by itself")
    }

    @Test
    fun partialUpdatesExtendListeningAndStopTickKeepsTheFinalWords() {
        val started = 10_000L
        // Partial "turn" at 10_800, partial "turn on" at 11_600, final "turn on the lights" at 12_400.
        val speech = listOf(10_800L, 11_600L, 12_400L)
        val stopAt = firstAutoStopTick(started, speech)

        // Dictation keeps listening through the pause; only two quiet minutes after the last word stop it.
        assertEquals(12_400L + Dictation.SILENCE_STOP_MS, stopAt)
        assertEquals("2:02", Dictation.formatElapsed(stopAt - started))
        assertEquals("Recording, 2 minutes 2 seconds", Dictation.recordingLabel(stopAt - started))

        val kept = Dictation.transcript("turn on the lights", "")
        assertEquals("turn on the lights", kept)
        val draft = VoiceInputPolicy.mergeIntoDraft("Please", kept!!)
        assertEquals("Please turn on the lights", draft)
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))
    }

    @Test
    fun silentSessionStopsAtFirstWordWaitAndLeavesDraftAndMicAlone() {
        val stopAt = firstAutoStopTick(0L, emptyList())

        assertEquals(Dictation.FIRST_WORD_WAIT_MS, stopAt)
        assertEquals("0:20", Dictation.formatElapsed(stopAt))
        assertEquals("Recording, 20 seconds", Dictation.recordingLabel(stopAt))

        val kept = Dictation.transcript("", "")
        assertNull(kept)
        val draft = VoiceInputPolicy.mergeIntoDraft("", kept ?: "")
        assertEquals("", draft)
        assertTrue(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))
    }

    @Test
    fun typedBracketsAndDictatedPiecesAlternateInOneDraft() {
        var draft = "Buy milk ("
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "and eggs")
        assertEquals("Buy milk (and eggs", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, ")")
        assertEquals("Buy milk (and eggs)", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, " please ")
        assertEquals("Buy milk (and eggs) please", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "?")
        assertEquals("Buy milk (and eggs) please?", draft)
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))

        assertEquals("List:\nmilk", VoiceInputPolicy.mergeIntoDraft("List:\n", "milk"))
        assertEquals("Note call Sam", VoiceInputPolicy.mergeIntoDraft("Note ", " call Sam "))
    }

    @Test
    fun successiveCjkResultsJoinWithoutSpacesWhileLatinAndHangulKeepThem() {
        var draft = ""
        listOf("我想", "订一张", "机票").forEach { piece ->
            draft = VoiceInputPolicy.mergeIntoDraft(draft, VoiceInputPolicy.bestTranscript(listOf(piece))!!)
        }
        assertEquals("我想订一张机票", draft)
        assertEquals("我想订一张机票 Orbit", VoiceInputPolicy.mergeIntoDraft(draft, "Orbit"))
        assertEquals("きょうはカレー", VoiceInputPolicy.mergeIntoDraft("きょうは", "カレー"))
        assertEquals("예약 해줘", VoiceInputPolicy.mergeIntoDraft("예약", "해줘"))
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))
    }

    @Test
    fun noSpeechErrorAfterCommittedWordsKeepsWhatWasHeard() {
        val code = Dictation.Error.SPEECH_TIMEOUT
        assertTrue(Dictation.isNoSpeech(code))
        assertFalse(Dictation.shouldFallBackToService(code, onDevice = true))

        val kept = Dictation.transcript("open the", "garage door")
        assertEquals("open the garage door", kept)
        val draft = VoiceInputPolicy.mergeIntoDraft("", kept!!)
        assertEquals("open the garage door", draft)
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))

        assertNull(Dictation.transcript("", ""))
        assertEquals(Dictation.NO_SPEECH_MESSAGE, Dictation.errorMessage(Dictation.Error.NO_MATCH))
        assertTrue(VoiceInputPolicy.showMicInsteadOfSend(true, false, "", false))
    }

    @Test
    fun onDeviceLanguageFailureRetriesOnServiceAndServiceResultReachesDraft() {
        val code = Dictation.Error.LANGUAGE_UNAVAILABLE
        assertFalse(Dictation.isNoSpeech(code))
        assertTrue(Dictation.shouldFallBackToService(code, onDevice = true))

        val best = VoiceInputPolicy.bestTranscript(listOf(null, "  ", " bonjour tout le monde ", "bonjour"))
        assertEquals("bonjour tout le monde", best)
        assertEquals(best, Dictation.transcript(best!!, ""))
        assertEquals("Translate: bonjour tout le monde", VoiceInputPolicy.mergeIntoDraft("Translate:", best))

        assertFalse(Dictation.shouldFallBackToService(code, onDevice = false))
        assertEquals(
            "Your phone's speech service doesn't have your language yet. Add it in the phone's settings, then try again.",
            Dictation.errorMessage(code)
        )
        assertFalse(Dictation.shouldFallBackToService(Dictation.Error.NETWORK, onDevice = true))
        assertEquals(
            "Your phone's speech service needs a connection. Check it, then try again.",
            Dictation.errorMessage(Dictation.Error.NETWORK)
        )
    }

    @Test
    fun committedWordsDecideWhetherADictatedPartialIsAStopPhrase() {
        val stop = Dictation.transcript("  That's ", "all. ")
        assertEquals("That's all.", stop)
        assertTrue(VoiceConversation.isStopPhrase(stop!!))

        assertTrue(VoiceConversation.isStopPhrase(Dictation.transcript("", "Goodbye!")!!))

        val question = Dictation.transcript("stop the", "timer at five")
        assertEquals("stop the timer at five", question)
        assertFalse(VoiceConversation.isStopPhrase(question!!))

        val request = Dictation.transcript("please don't", "stop")
        assertEquals("please don't stop", request)
        assertFalse(VoiceConversation.isStopPhrase(request!!))
    }

    @Test
    fun dictatedQuestionDrivesAFullVoiceTurnWithSentenceCaptions() {
        val earlier = listOf(
            msg("u0", MessageRole.USER, "hi"),
            msg("a0", MessageRole.ASSISTANT, "Hello there")
        )
        val sentAfter = earlier.size
        val spoken = Dictation.transcript("why is the", "sky blue")!!
        assertFalse(VoiceConversation.isStopPhrase(spoken))
        assertEquals("Listening", VoiceConversation.status(VoiceConversation.Phase.LISTENING, muted = false, listening = true))

        val sent = earlier + msg("u1", MessageRole.USER, spoken)
        assertEquals(VoiceConversation.Next.Wait, VoiceConversation.afterSend(sent, isSending = true, sentAfterCount = sentAfter))
        assertEquals("Thinking", VoiceConversation.status(VoiceConversation.Phase.THINKING, muted = false, listening = false))

        val streaming = sent + msg("a1", MessageRole.ASSISTANT, "Rayleigh", MessageStatus.STREAMING)
        assertEquals(VoiceConversation.Next.Wait, VoiceConversation.afterSend(streaming, false, sentAfter))

        val text = "Rayleigh scattering. Blue light bends more."
        val reply = msg("a1", MessageRole.ASSISTANT, text)
        assertEquals(VoiceConversation.Next.Speak(reply), VoiceConversation.afterSend(sent + reply, false, sentAfter))
        assertEquals(
            "Speaking. Tap to interrupt.",
            VoiceConversation.status(VoiceConversation.Phase.SPEAKING, muted = false, listening = false)
        )

        assertEquals("Rayleigh scattering.", VoiceConversation.captionAt(text, 0))
        assertEquals("Blue light bends more.", VoiceConversation.captionAt(text, 25))
        assertEquals("Blue light bends more.", VoiceConversation.captionAt(text, text.length))
    }

    @Test
    fun dictatedDraftIsAnnouncedAsTheUsersMessageAfterSending() {
        val now = 1_800_000_000_000L
        val heard = Dictation.transcript("to call Sam", "at noon")!!
        val draft = VoiceInputPolicy.mergeIntoDraft("Remind me", heard)
        assertEquals("Remind me to call Sam at noon", draft)

        assertEquals(
            "You, just now: Remind me to call Sam at noon",
            MessageA11y.label(MessageRole.USER, draft, now - 5_000, now)
        )
        assertTrue(VoiceInputPolicy.showMicInsteadOfSend(true, false, "", false))
    }
}
