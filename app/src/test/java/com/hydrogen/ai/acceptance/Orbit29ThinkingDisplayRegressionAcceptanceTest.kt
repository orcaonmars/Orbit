package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ThinkingSplitter
import com.hydrogen.ai.model.ThoughtLineText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit29ThinkingDisplayRegressionAcceptanceTest {

    /** Feeds [chunks] in order, then finishes, and joins every released part as the stream reader would. */
    private fun stream(vararg chunks: String): ThinkingSplitter.Part {
        val splitter = ThinkingSplitter()
        val answer = StringBuilder()
        val thinking = StringBuilder()
        (chunks.map { splitter.feed(it) } + splitter.finish()).forEach {
            answer.append(it.answer)
            thinking.append(it.thinking)
        }
        return ThinkingSplitter.Part(answer.toString(), thinking.toString())
    }

    private class TimedResult(val part: ThinkingSplitter.Part, val thinkingMs: Long?)

    /**
     * Feeds chunks that arrive at synthetic clock times. The measured window runs from the first released
     * thinking text to the first released answer text; it is null when either side never appeared.
     */
    private fun timedStream(vararg events: Pair<Long, String>): TimedResult {
        val splitter = ThinkingSplitter()
        val answer = StringBuilder()
        val thinking = StringBuilder()
        var firstThinkingAt: Long? = null
        var firstAnswerAt: Long? = null
        for ((at, chunk) in events) {
            val part = splitter.feed(chunk)
            if (part.thinking.isNotEmpty() && firstThinkingAt == null) firstThinkingAt = at
            if (part.answer.isNotEmpty() && firstAnswerAt == null) firstAnswerAt = at
            answer.append(part.answer)
            thinking.append(part.thinking)
        }
        val last = splitter.finish()
        answer.append(last.answer)
        thinking.append(last.thinking)
        val start = firstThinkingAt
        val end = firstAnswerAt
        val ms = if (start != null && end != null) end - start else null
        return TimedResult(ThinkingSplitter.Part(answer.toString(), thinking.toString()), ms)
    }

    private fun assertEveryTwoChunkCutMatches(text: String, expected: ThinkingSplitter.Part) {
        for (cut in 0..text.length) {
            assertEquals(
                "cut at $cut of \"$text\"",
                expected,
                stream(text.substring(0, cut), text.substring(cut))
            )
        }
    }

    @Test
    fun thinkBlockKeepsLongerThinkingCloseTagAsThinkingContent() {
        val text = "<think>a</thinking>b</think>ans"
        assertEquals(ThinkingSplitter.Part(answer = "ans", thinking = "a</thinking>b"), ThinkingSplitter.split(text))

        val splitter = ThinkingSplitter()
        assertEquals(ThinkingSplitter.Part(thinking = "a"), splitter.feed("<think>a</think"))
        assertEquals(ThinkingSplitter.Part(thinking = "</thinking>b"), splitter.feed("ing>b</think>"))
        assertEquals(ThinkingSplitter.Part(answer = "ans"), splitter.feed("ans"))
        assertEquals(ThinkingSplitter.Part(), splitter.finish())
    }

    @Test
    fun everyTwoChunkCutOfALongerCloseTagReplyMatchesTheWholeSplit() {
        assertEveryTwoChunkCutMatches(
            "<think>a</thinking>b</think>ans",
            ThinkingSplitter.Part(answer = "ans", thinking = "a</thinking>b")
        )
    }

    @Test
    fun openTagLookalikesWithSpaceSlashOrExtraLettersStayAnswerAtEveryCut() {
        listOf("<think >x</think>y", "<thinkingx>x</thinkingx>y", "<think/>x</think>y").forEach { text ->
            val expected = ThinkingSplitter.Part(answer = text, thinking = "")
            assertEquals(text, expected, ThinkingSplitter.split(text))
            assertEveryTwoChunkCutMatches(text, expected)
        }
    }

    @Test
    fun nestedOpenTagInsideThinkingEndsAtTheFirstCloseTagAtEveryCut() {
        val text = "<think>a<think>b</think>c</think>d"
        val expected = ThinkingSplitter.Part(answer = "c</think>d", thinking = "a<think>b")
        assertEquals(expected, ThinkingSplitter.split(text))
        assertEveryTwoChunkCutMatches(text, expected)
    }

    @Test
    fun nestedTagStreamStopsTheClockAtTheFirstAnswerCharacter() {
        val result = timedStream(
            1_000L to "<think>a<thi",
            2_000L to "nk>b</thi",
            13_500L to "nk>c</thi",
            20_000L to "nk>d"
        )
        assertEquals(ThinkingSplitter.Part(answer = "c</think>d", thinking = "a<think>b"), result.part)
        assertEquals(12_500L, result.thinkingMs)
        assertEquals("Thought for 13 seconds", ThoughtLineText.label(live = false, thinkingMs = result.thinkingMs))
    }

    @Test
    fun mixedCaseThinkingVariantCloseSplitAcrossChunksHoldsOnlyTheTagPrefix() {
        val splitter = ThinkingSplitter()
        assertEquals(ThinkingSplitter.Part(thinking = "draft"), splitter.feed("<Thinking>draft</THINK"))
        assertEquals(ThinkingSplitter.Part(answer = "Final."), splitter.feed("ING>\n\nFinal."))
        assertEquals(ThinkingSplitter.Part(), splitter.finish())
        assertTrue(splitter.sawThinkingBlock)
    }

    @Test
    fun answerKeepsInternalAndTrailingWhitespaceAfterTheLeadIsDropped() {
        val text = "<think> a \n</think>\n\n  Line one\n\nLine two  \n"
        val expected = ThinkingSplitter.Part(answer = "Line one\n\nLine two  \n", thinking = " a \n")
        assertEquals(expected, ThinkingSplitter.split(text))
        assertEquals(
            expected,
            stream("<think> a \n</think>", "\n\n  ", "Line one\n", "\n", "Line two  ", "\n")
        )
    }

    @Test
    fun minutesLabelCrossesTheHourAtFiftyNineAndAHalfMinutesWithoutAnHoursUnit() {
        assertEquals("Thought for 59 minutes", ThoughtLineText.label(live = false, thinkingMs = 3_569_999))
        assertEquals("Thought for 60 minutes", ThoughtLineText.label(live = false, thinkingMs = 3_570_000))
        assertEquals("Thought for 120 minutes", ThoughtLineText.label(live = false, thinkingMs = 7_170_000))
    }

    @Test
    fun labelUsesLongArithmeticForDurationsBeyondIntRange() {
        assertEquals("Thought for 1440 minutes", ThoughtLineText.label(live = false, thinkingMs = 86_400_000))
        assertEquals(
            "Thought for 35791 minutes",
            ThoughtLineText.label(live = false, thinkingMs = Int.MAX_VALUE.toLong())
        )
        assertEquals("Thought for 50000 minutes", ThoughtLineText.label(live = false, thinkingMs = 3_000_000_000L))
    }
}
