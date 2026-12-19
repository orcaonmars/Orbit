package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Dictation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.model.VoiceInputPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceInputBoundaryTest {

    /** A whole dictation's cap. One recognizer stretch has its own, lower cap with the same boundary rules. */
    private val max = Dictation.MAX_TRANSCRIPT_CHARS
    private val grinning = "\uD83D\uDE00"

    private fun msg(
        id: String,
        role: MessageRole,
        content: String,
        status: MessageStatus = MessageStatus.COMPLETED
    ) = ChatMessage(id = id, correlationId = id, role = role, content = content, createdAtEpochMs = 0L, status = status)

    @Test
    fun joinAndTranscriptTreatUnicodeWhitespaceOnlyPiecesAsSilence() {
        assertNull(Dictation.transcript("\u3000\t", "\n\u2003"))
        assertEquals("", Dictation.join())
        assertEquals("", Dictation.join(null, null, "\u3000"))
        assertEquals("你好 世界", Dictation.join("\u3000你好\u3000", "\t世界\n"))
        assertEquals("caf\u00E9", Dictation.transcript("\u2003caf\u00E9", "\u3000"))
        assertEquals("e\u0301", Dictation.transcript("e\u0301", ""))
    }

    @Test
    fun transcriptIsStableWhenFedBackAsCommittedText() {
        val states = listOf(
            "hello" to "world",
            " 你好 " to "世界 ",
            "" to "$grinning partial",
            "Grüße" to "",
            "a  b" to "c"
        )
        states.forEach { (committed, partial) ->
            val kept = Dictation.transcript(committed, partial)!!
            assertEquals(kept, kept.trim())
            assertEquals(kept, Dictation.transcript(kept, ""))
            assertEquals(kept, Dictation.transcript("", kept))
            assertEquals(kept, Dictation.transcript(kept, "  "))
        }
    }

    @Test
    fun transcriptKeepsEmojiWhoseLowSurrogateEndsExactlyAtCap() {
        val exact = "a".repeat(max)
        assertEquals(exact, Dictation.transcript(exact, ""))

        val emojiEndsAtCap = "a".repeat(max - 2) + grinning
        assertEquals(emojiEndsAtCap, Dictation.transcript(emojiEndsAtCap + "b", ""))

        val committedFull = "c".repeat(max)
        assertEquals(committedFull, Dictation.transcript(committedFull, "late words"))

        assertEquals(max, Dictation.transcript("", "p".repeat(max + 1))!!.length)
    }

    @Test
    fun transcriptAgreesWithBestTranscriptForSinglePieces() {
        val inputs = listOf(
            "", "   ", "hi", " 你好 ", "\u3000x\u3000",
            "a".repeat(max), "a".repeat(max + 3),
            "a".repeat(max - 1) + grinning,
            "a".repeat(max - 2) + grinning + "b"
        )
        // Both caps cut the same way: whole code points only, after trimming.
        inputs.forEach { input ->
            assertEquals("length ${input.length}", codePointCap(input, max), Dictation.transcript(input, ""))
        }
        val piece = VoiceInputPolicy.MAX_TRANSCRIPT_CHARS
        listOf("a".repeat(piece + 3), "a".repeat(piece - 1) + grinning, " x ").forEach { input ->
            assertEquals("length ${input.length}", codePointCap(input, piece), VoiceInputPolicy.bestTranscript(listOf(input)))
        }
    }

    @Test
    fun mergeIntoDraftOnlyEverInsertsAtMostOneSpaceBetweenDraftAndSpeech() {
        val drafts = listOf(
            "Hello", "Hello ", "line one\n", "(", "你好", "안녕", "Hello $grinning", "\uD842\uDFB7", "end."
        )
        val transcripts = listOf("world", "  world  ", ",", "世界", grinning, "\u3000x\u3000", "）")
        drafts.forEach { draft ->
            transcripts.forEach { transcript ->
                val spoken = transcript.trim()
                val result = VoiceInputPolicy.mergeIntoDraft(draft, transcript)
                val label = "[$draft] + [$transcript] -> [$result]"
                assertTrue(label, result.startsWith(draft))
                assertTrue(label, result.endsWith(spoken))
                val gap = result.substring(draft.length, result.length - spoken.length)
                assertTrue(label, gap == "" || gap == " ")
                if (draft.last().isWhitespace()) assertEquals(label, "", gap)
            }
        }
    }

    @Test
    fun whitespaceOnlyDictationNeverChangesTheDraft() {
        val drafts = listOf("", "   ", "keep\n", "你好", grinning)
        val blanks = listOf("", " ", "\u3000", "\t\n", "\u2003\u3000")
        drafts.forEach { draft ->
            blanks.forEach { blank ->
                assertEquals(draft, VoiceInputPolicy.mergeIntoDraft(draft, blank))
            }
        }
    }

    @Test
    fun micVisibilityTruthTableTreatsUnicodeWhitespaceDraftAsEmpty() {
        val blankDrafts = setOf("", "   ", "\u3000\n\t")
        val drafts = blankDrafts + listOf("hi", "\u3000你好")
        val bools = listOf(true, false)
        bools.forEach { voice ->
            bools.forEach { sending ->
                bools.forEach { attachments ->
                    drafts.forEach { draft ->
                        val expected = voice && !sending && !attachments && draft in blankDrafts
                        assertEquals(
                            "voice=$voice sending=$sending attachments=$attachments draft=[$draft]",
                            expected,
                            VoiceInputPolicy.showMicInsteadOfSend(voice, sending, draft, attachments)
                        )
                    }
                }
            }
        }
    }

    @Test
    fun autoStopNeverResumesOnceTriggeredAcrossAFullSession() {
        val start = Long.MAX_VALUE - 400_000L
        val speechOffsets = listOf<Long?>(null, 0L, 2_000L, 170_000L)
        speechOffsets.forEach { offset ->
            val lastSpeech = offset?.let { start + it }
            var stopped = false
            var elapsed = 0L
            while (elapsed <= Dictation.MAX_DICTATION_MS + 1_000L) {
                val stop = Dictation.shouldAutoStop(start + elapsed, start, lastSpeech)
                if (stopped) assertTrue("offset=$offset elapsed=$elapsed", stop)
                stopped = stopped || stop
                elapsed += Dictation.TICK_MS
            }
            assertTrue("offset=$offset", Dictation.shouldAutoStop(start + Dictation.MAX_DICTATION_MS, start, lastSpeech))
        }
    }

    @Test
    fun ongoingSpeechNeverAutoStopsBeforeTheHardCap() {
        val start = 1_000_000L
        for (elapsed in 0L until Dictation.MAX_DICTATION_MS) {
            if (Dictation.shouldAutoStop(start + elapsed, start, start + elapsed)) {
                throw AssertionError("stopped while speaking at elapsed=$elapsed")
            }
        }
        val capNow = start + Dictation.MAX_DICTATION_MS
        assertTrue(Dictation.shouldAutoStop(capNow, start, capNow))

        fun firstStop(lastSpeech: Long?): Long =
            (0L..200_000L).first { Dictation.shouldAutoStop(start + it, start, lastSpeech) }
        assertEquals(Dictation.FIRST_WORD_WAIT_MS, firstStop(null))
        assertEquals(Dictation.SILENCE_STOP_MS, firstStop(start))
        assertEquals(Dictation.SILENCE_STOP_MS + 500L, firstStop(start + 500L))
    }

    @Test
    fun captionAtReturnsWholeSentencesWithoutNewlinesOrSplitSurrogates() {
        val text = "Hi there. 你好 $grinning ok?\nNext line!"
        val offsets = (-2..text.length + 2).toList() + listOf(Int.MIN_VALUE, Int.MAX_VALUE)
        offsets.forEach { offset ->
            val caption = VoiceConversation.captionAt(text, offset)
            val label = "offset=$offset caption=[$caption]"
            assertTrue(label, text.contains(caption))
            assertFalse(label, caption.contains('\n'))
            assertEquals(label, caption.trim(), caption)
            caption.forEachIndexed { i, c ->
                if (c.isHighSurrogate()) assertTrue(label, i + 1 < caption.length && caption[i + 1].isLowSurrogate())
                if (c.isLowSurrogate()) assertTrue(label, i > 0 && caption[i - 1].isHighSurrogate())
            }
        }
        assertEquals("Hi there.", VoiceConversation.captionAt(text, Int.MIN_VALUE))
        assertEquals("Next line!", VoiceConversation.captionAt(text, Int.MAX_VALUE))
        val emojiAt = text.indexOf(grinning)
        assertEquals("你好 $grinning ok?", VoiceConversation.captionAt(text, emojiAt))
        assertEquals("你好 $grinning ok?", VoiceConversation.captionAt(text, emojiAt + 1))
        listOf(Int.MIN_VALUE, 0, Int.MAX_VALUE).forEach { offset ->
            assertEquals("", VoiceConversation.captionAt("", offset))
        }
    }

    @Test
    fun afterSendWithAnUnsettledOrMissingReplyNeverSpeaks() {
        val wait = VoiceConversation.Next.Wait
        assertEquals(wait, VoiceConversation.afterSend(emptyList(), isSending = false, sentAfterCount = 0))

        val history = listOf(
            msg("u0", MessageRole.USER, "hi"),
            msg("a0", MessageRole.ASSISTANT, "", MessageStatus.FAILED)
        )
        assertEquals(wait, VoiceConversation.afterSend(history, isSending = false, sentAfterCount = 2))
        assertEquals(wait, VoiceConversation.afterSend(history, isSending = false, sentAfterCount = 5))

        val withUser = history + msg("u1", MessageRole.USER, "next question")
        assertEquals(
            VoiceConversation.Next.End("No reply came back."),
            VoiceConversation.afterSend(withUser, isSending = false, sentAfterCount = 2)
        )
        val comparisonOnly = withUser + msg("c1", MessageRole.ASSISTANT, "Other model").copy(comparison = true)
        assertEquals(
            VoiceConversation.Next.End("No reply came back."),
            VoiceConversation.afterSend(comparisonOnly, isSending = false, sentAfterCount = 2)
        )

        listOf(MessageStatus.STAGED, MessageStatus.DISPATCHED, MessageStatus.STREAMING).forEach { status ->
            val pending = withUser + msg("a1", MessageRole.ASSISTANT, "part", status)
            assertEquals("$status", wait, VoiceConversation.afterSend(pending, isSending = false, sentAfterCount = 2))
        }

        val failed = withUser + msg("a1", MessageRole.ASSISTANT, "", MessageStatus.FAILED)
        assertEquals(
            VoiceConversation.Next.End("The reply failed, so voice chat stopped."),
            VoiceConversation.afterSend(failed, isSending = false, sentAfterCount = 2)
        )
        assertEquals(wait, VoiceConversation.afterSend(failed, isSending = true, sentAfterCount = 2))

        val cancelled = withUser + msg("a1", MessageRole.ASSISTANT, "partial", MessageStatus.CANCELLED)
        assertEquals(
            VoiceConversation.Next.End("Voice chat stopped."),
            VoiceConversation.afterSend(cancelled, isSending = false, sentAfterCount = 2)
        )
    }

    private fun codePointCap(input: String, cap: Int): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        if (text.length <= cap) return text
        val end = if (text[cap - 1].isHighSurrogate()) cap - 1 else cap
        return text.substring(0, end).takeIf { it.isNotEmpty() }
    }
}
