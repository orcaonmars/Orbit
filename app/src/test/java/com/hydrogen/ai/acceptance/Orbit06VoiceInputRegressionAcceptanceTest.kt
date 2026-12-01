package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.model.VoiceInputPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit06VoiceInputRegressionAcceptanceTest {

    private fun msg(id: String, role: MessageRole, content: String, status: MessageStatus = MessageStatus.COMPLETED) =
        ChatMessage(id = id, correlationId = id, role = role, content = content, createdAtEpochMs = 0L, status = status)

    @Test
    fun supplementaryHanAtTheJoinNeedsNoSpaceOnEitherSide() {
        val rareHan = "\uD842\uDFB7" // U+20BB7, CJK Extension B, as in the surname written with it plus 野
        assertEquals("$rareHan\u91CE\u3055\u3093", VoiceInputPolicy.mergeIntoDraft(rareHan, "\u91CE\u3055\u3093"))
        assertEquals("\u5C71\u7530$rareHan\u91CE", VoiceInputPolicy.mergeIntoDraft("\u5C71\u7530", "$rareHan\u91CE"))
        assertEquals("Mr $rareHan\u91CE", VoiceInputPolicy.mergeIntoDraft("Mr", "$rareHan\u91CE"))
        assertEquals("$rareHan san", VoiceInputPolicy.mergeIntoDraft(rareHan, "san"))
    }

    @Test
    fun partialCappedJustAfterTheJoiningSpaceLandsInDraftWithoutTrailingSpace() {
        val max = VoiceInputPolicy.MAX_TRANSCRIPT_CHARS
        val committed = "a".repeat(max - 1)
        val kept = Dictation.transcript(committed, "more words")!!
        assertTrue(kept.length <= max)

        val draft = VoiceInputPolicy.mergeIntoDraft("", kept)
        assertEquals(committed, draft)
        assertFalse(draft.last().isWhitespace())
        assertEquals("Note: $committed", VoiceInputPolicy.mergeIntoDraft("Note:", kept))
        assertEquals(committed, VoiceInputPolicy.bestTranscript(listOf(kept)))
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))
    }

    @Test
    fun cjkCornerBracketsAndFullwidthClosersStayFlushWithDictatedHan() {
        var draft = "\u4ED6\u8BF4\u300C" // typed: 他说「
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "\u4F60\u597D")
        assertEquals("\u4ED6\u8BF4\u300C\u4F60\u597D", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "\u300D")
        assertEquals("\u4ED6\u8BF4\u300C\u4F60\u597D\u300D", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "\u3002")
        assertEquals("\u4ED6\u8BF4\u300C\u4F60\u597D\u300D\u3002", draft)
        assertEquals("\u4F60\u597D\uFF0C", VoiceInputPolicy.mergeIntoDraft("\u4F60\u597D", "\uFF0C"))
        assertFalse(VoiceInputPolicy.showMicInsteadOfSend(true, false, draft, false))
    }

    @Test
    fun dictatedCurlyQuotesOpenWithASpaceAndCloseFlushAgainstTheWord() {
        var draft = VoiceInputPolicy.mergeIntoDraft("He said", "\u201Chi\u201D")
        assertEquals("He said \u201Chi\u201D", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, "and left")
        assertEquals("He said \u201Chi\u201D and left", draft)
        draft = VoiceInputPolicy.mergeIntoDraft(draft, ".")
        assertEquals("He said \u201Chi\u201D and left.", draft)

        var typed = VoiceInputPolicy.mergeIntoDraft("Title: \u201C", "draft")
        assertEquals("Title: \u201Cdraft", typed)
        typed = VoiceInputPolicy.mergeIntoDraft(typed, "\u201D")
        assertEquals("Title: \u201Cdraft\u201D", typed)
    }

    @Test
    fun firstWordJustBeforeTheFirstWordWaitSwitchesToTheSilenceRule() {
        val started = 0L
        val firstWord = Dictation.FIRST_WORD_WAIT_MS - 100
        assertTrue(Dictation.shouldAutoStop(Dictation.FIRST_WORD_WAIT_MS, started, null))
        assertFalse(Dictation.shouldAutoStop(Dictation.FIRST_WORD_WAIT_MS, started, firstWord))
        assertFalse(Dictation.shouldAutoStop(firstWord + Dictation.SILENCE_STOP_MS - 1, started, firstWord))
        assertTrue(Dictation.shouldAutoStop(firstWord + Dictation.SILENCE_STOP_MS, started, firstWord))
    }

    @Test
    fun infiniteRmsSpikesClampIntoBarsAndOrbWithoutNaN() {
        val rms = listOf(Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN, 4f)
        val levels = rms.map { Dictation.normalize(it) }
        assertEquals(1f, levels[0], 0.0001f)
        assertEquals(Dictation.MIN_LEVEL, levels[1], 0.0001f)
        assertEquals(Dictation.MIN_LEVEL, levels[2], 0.0001f)
        assertTrue(levels[3] > Dictation.MIN_LEVEL && levels[3] < 1f)

        var history = emptyList<Float>()
        var orb = Dictation.MIN_LEVEL
        levels.forEach { level ->
            history = Dictation.pushLevel(history, level)
            orb = Dictation.smooth(orb, level)
            assertFalse(orb.isNaN())
            assertTrue(orb in 0f..1f)
        }
        val bars = Dictation.bars(history)
        assertEquals(Dictation.BAR_COUNT, bars.size)
        assertEquals(levels, bars.takeLast(levels.size))
        bars.forEach { assertTrue(it in Dictation.MIN_LEVEL..1f) }
    }

    @Test
    fun languageUnavailableIsAFaultWithTheMissingLanguageMessage() {
        val code = Dictation.Error.LANGUAGE_UNAVAILABLE
        assertFalse(Dictation.isNoSpeech(code))
        assertEquals(
            "Your phone's speech service doesn't have your language yet. Add it in the phone's settings, then try again.",
            Dictation.errorMessage(code)
        )
    }

    @Test
    fun laterStreamingReplyAfterSendHoldsTheTurnEvenWhenAnEarlierReplyFinished() {
        val earlier = listOf(msg("u0", MessageRole.USER, "hi"), msg("a0", MessageRole.ASSISTANT, "Hello there"))
        val sent = earlier + msg("u1", MessageRole.USER, "why is the sky blue") +
            msg("a1", MessageRole.ASSISTANT, "First answer.")
        val streaming = sent + msg("a2", MessageRole.ASSISTANT, "Second", MessageStatus.STREAMING)
        assertEquals(VoiceConversation.Next.Wait, VoiceConversation.afterSend(streaming, isSending = false, sentAfterCount = 2))

        val done = msg("a2", MessageRole.ASSISTANT, "Second answer.")
        assertEquals(
            VoiceConversation.Next.Speak(done),
            VoiceConversation.afterSend(sent + done, isSending = false, sentAfterCount = 2)
        )
    }
}
