package com.hydrogen.ai.ui.voice

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.LiveModel
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.VoiceConversation.Phase
import com.hydrogen.ai.network.LiveLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSessionTest {
    private val line = FakeLine()
    private val audio = FakeAudio()
    private val saved = mutableListOf<LiveTurn>()
    private var time = 0L
    private var chatThere = true
    private var ended: LiveEnd? = null
    private var error: ProviderError? = null

    private fun session(cap: Long? = null, spent: Long = 0, history: List<ChatMessage> = emptyList()) =
        LiveSession(LiveModel.MINI, LiveTalk("chat", "the-key", "Be kind.", history, spent, cap), line, audio, { time }, { it() }, "(no words)",
            { turn -> chatThere.also { if (it) saved += turn } }) { reason, problem -> check(ended == null); ended = reason; error = problem }

    private fun texts() = saved.map { it.text }

    @Test fun theMicrophoneOpensOnlyWhenTheServiceIsReady() {
        val old = ChatMessage(id = "1", correlationId = "1", role = MessageRole.USER, content = "Earlier", createdAtEpochMs = 1)
        val live = session(history = listOf(old))
        line.event(LiveLine.Event.Open)
        assertEquals(listOf("session.update"), line.types())
        assertFalse(audio.opened)
        assertEquals(Phase.THINKING, live.phase)
        line.says("""{"type":"session.updated"}""")
        assertEquals(listOf("session.update", "conversation.item.create"), line.types())
        assertTrue(audio.opened)
        assertEquals(Phase.LISTENING, live.phase)
        audio.onSound(ByteArray(4))
        assertEquals("input_audio_buffer.append", line.types().last())
    }

    @Test fun aTurnIsSavedOnceItWasHeardWithItsCost() {
        val live = session()
        line.connect()
        line.hears("u1", "How far is the moon?")
        assertEquals(listOf("How far is the moon?"), texts())
        assertEquals(Phase.THINKING, live.phase)
        line.answers("a1", "About 384,000 kilometres.")
        assertEquals(Phase.SPEAKING, live.phase)
        line.done()
        assertEquals(1, saved.size)
        audio.head = 24_000
        live.tick()
        assertEquals(Phase.LISTENING, live.phase)
        assertEquals(LiveTurn(MessageRole.ASSISTANT, "About 384,000 kilometres."), saved[1].copy(receipt = null))
        // The answer, and two seconds of writing down the question.
        assertEquals(2_000_000L + 150_000, saved[1].receipt!!.estimatedNanoUsd)
        assertEquals(2_150_000L, live.costNanoUsd)
        assertNull(ended)
    }

    @Test fun aLateTranscriptStillComesFirst() {
        val live = session()
        line.connect()
        line.says("""{"type":"input_audio_buffer.committed","item_id":"u1"}""")
        line.answers("a1", "Yes.")
        line.done()
        audio.head = 24_000
        live.tick()
        assertTrue(saved.isEmpty())
        line.written("u1", "Are you there?")
        assertEquals(listOf("Are you there?", "Yes."), texts())
        line.says("""{"type":"input_audio_buffer.committed","item_id":"u2"}""")
        time += LiveSession.TRANSCRIPT_WAIT_MS + 1
        live.tick()
        assertEquals("(no words)", texts().last())
    }

    @Test fun talkingOverAnAnswerKeepsOnlyWhatWasHeard() {
        audio.headphones = true
        session()
        line.connect()
        line.hears("u1", "Count")
        line.answers("a1", "one two three four five six seven eight", seconds = 4)
        audio.head = 48_000
        line.says("""{"type":"input_audio_buffer.speech_started","item_id":"u2"}""")
        assertTrue(line.sent.last().contains("\"audio_end_ms\":2000") && line.sent.last().contains("\"item_id\":\"a1\""))
        assertFalse("response.cancel" in line.types())
        // What still arrives of it is dropped.
        line.says("""{"type":"response.output_audio_transcript.delta","item_id":"a1","delta":" nine"}""")
        line.says("""{"type":"response.output_audio.delta","item_id":"a1","delta":"AAAA"}""")
        assertNull(audio.playing)
        line.done("cancelled")
        assertEquals("one two three four…", texts().last())
        assertEquals(2_150_000L, saved.last().receipt!!.estimatedNanoUsd)
    }

    @Test fun aTapStopsAnAnswerEvenAfterItFullyArrived() {
        val live = session()
        line.connect()
        line.answers("a1", "one two three four", seconds = 2)
        live.interrupt()
        assertEquals(listOf("response.cancel", "conversation.item.truncate"), line.types().takeLast(2))
        assertEquals(Phase.LISTENING, live.phase)
        line.done("cancelled")
        line.answers("a2", "five six seven eight", seconds = 2)
        line.done()
        audio.head = 24_000
        live.interrupt()
        assertEquals("conversation.item.truncate", line.types().last())
        assertEquals(1, line.types().count { it == "response.cancel" })
        assertEquals("five six…", texts().last())
        val before = line.sent.size
        live.interrupt()
        assertEquals(before, line.sent.size)
    }

    @Test fun endingKeepsWhatWasSaidAndMarksAnOpenAnswer() {
        val live = session()
        line.connect()
        line.hears("u1", "Tell me a story")
        line.answers("a1", "Once upon a time there was", seconds = 2)
        audio.head = 24_000
        live.end(LiveEnd.PERSON)
        assertEquals(LiveEnd.PERSON, ended)
        assertTrue(line.closed && audio.closed)
        assertEquals("Once upon a…", texts().last())
        assertTrue(saved.last().receipt!!.unfinished)
        assertEquals(150_000L, saved.last().receipt!!.estimatedNanoUsd)
        // Nothing after the end counts.
        line.hears("u2", "Hello?")
        audio.onSound(ByteArray(2))
        live.end(LiveEnd.QUIET)
        assertEquals(2, saved.size)
    }

    @Test fun stopsAtTheChatsCap() {
        session(cap = 10_000_000, spent = 8_000_000)
        line.connect()
        line.hears("u1", "Hi")
        line.answers("a1", "Hello")
        assertNull(ended)
        line.done()
        assertEquals(LiveEnd.CAP, ended)
        assertEquals(2_150_000L, saved.sumOf { it.receipt?.estimatedNanoUsd ?: 0 })
    }

    @Test fun stopsWhenNobodyTalks() {
        val live = session()
        line.connect()
        time = LiveSession.QUIET_MS
        live.tick()
        assertNull(ended)
        // A long answer is not silence.
        line.answers("a1", "Long")
        time *= 2
        live.tick()
        line.done()
        audio.head = 24_000
        live.tick()
        assertNull(ended)
        time += LiveSession.QUIET_MS + 1
        live.tick()
        assertEquals(LiveEnd.QUIET, ended)
    }

    @Test fun saysWhyItCouldNotStart() {
        val live = session()
        time = LiveSession.CONNECT_MS + 1
        live.tick()
        assertEquals(LiveEnd.NO_ANSWER, ended)
        assertFalse(audio.opened)
    }

    @Test fun aRefusedSetupAndAnEmptyAccountAreExplained() {
        session()
        line.event(LiveLine.Event.Open)
        line.says("""{"type":"error","error":{"code":"model_not_found","message":"No such model"}}""")
        assertEquals(LiveEnd.REFUSED, ended)
        assertEquals(404, error?.httpStatus)
    }

    @Test fun anAnswerThatFailsEndsItButASmallProblemDoesNot() {
        session()
        line.connect()
        line.says("""{"type":"error","error":{"code":"response_cancel_not_active","message":"Nothing to cancel"}}""")
        assertNull(ended)
        line.says("""{"type":"response.created"}""")
        line.says("""{"type":"response.done","response":{"status":"failed","status_details":{"error":{"code":"insufficient_quota"}}}}""")
        assertEquals(LiveEnd.REFUSED, ended)
        assertEquals(ProviderErrorCategory.OUT_OF_CREDITS, error?.category)
    }

    @Test fun losingTheSoundOrTheChatEndsIt() {
        session()
        line.connect()
        audio.onLost()
        assertEquals(LiveEnd.SOUND, ended)
        ended = null
        val other = LiveSession(LiveModel.MINI, LiveTalk("chat", "k", "", emptyList(), 0, null), line, FakeAudio(), { time }, { it() }, "", { false }) { r, _ -> ended = r }
        line.connect()
        line.hears("u1", "Hi")
        assertEquals(LiveEnd.CHAT_GONE, ended)
        assertFalse(other.speaking)
    }

    @Test fun playedSoundKnowsWhichAnswerIsHeard() {
        val sound = PlayedSound()
        sound.add("a", 24_000); sound.add("b", 12_000); sound.add("", 24_000)
        assertEquals("a", sound.playing(0))
        assertEquals("b", sound.playing(24_000))
        assertNull(sound.playing(36_000))
        assertEquals(500L, sound.heardMs("b", 60_000))
        assertEquals(0L, sound.heardMs("b", 24_000))
        assertTrue(sound.waiting("b", 35_999))
        assertFalse(sound.waiting("b", 36_000))
    }
}
