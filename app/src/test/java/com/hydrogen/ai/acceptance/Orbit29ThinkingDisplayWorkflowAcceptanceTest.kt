package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ThinkingSplitter
import com.hydrogen.ai.model.ThoughtLineText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release acceptance flows that combine ThinkingSplitter (streamed and whole-reply splitting) with
 * ThoughtLineText (thought line label). A synthetic clock stamps each chunk; the measured duration runs
 * from the first chunk that releases thinking text to the first chunk that releases answer text.
 */
class Orbit29ThinkingDisplayWorkflowAcceptanceTest {

    private class Replay(
        val parts: List<ThinkingSplitter.Part>,
        val joined: ThinkingSplitter.Part,
        val sawThinkingBlock: Boolean,
        val firstThinkingAt: Long?,
        val firstAnswerAt: Long?
    ) {
        val thinkingMs: Long?
            get() {
                val start = firstThinkingAt ?: return null
                val end = firstAnswerAt ?: return null
                return end - start
            }

        fun finalLabel(): String = ThoughtLineText.label(live = false, thinkingMs = thinkingMs)
    }

    /** Feeds timestamped chunks in order, then finishes at the last timestamp. */
    private fun replay(chunks: List<Pair<Long, String>>): Replay {
        val splitter = ThinkingSplitter()
        val parts = mutableListOf<ThinkingSplitter.Part>()
        val answer = StringBuilder()
        val thinking = StringBuilder()
        var firstThinkingAt: Long? = null
        var firstAnswerAt: Long? = null
        fun record(at: Long, part: ThinkingSplitter.Part) {
            parts += part
            if (part.thinking.isNotEmpty() && firstThinkingAt == null) firstThinkingAt = at
            if (part.answer.isNotEmpty() && firstAnswerAt == null) firstAnswerAt = at
            answer.append(part.answer)
            thinking.append(part.thinking)
        }
        chunks.forEach { (at, chunk) -> record(at, splitter.feed(chunk)) }
        record(chunks.lastOrNull()?.first ?: 0L, splitter.finish())
        return Replay(
            parts,
            ThinkingSplitter.Part(answer.toString(), thinking.toString()),
            splitter.sawThinkingBlock,
            firstThinkingAt,
            firstAnswerAt
        )
    }

    @Test
    fun closeTagSplitAcrossChunksStopsTheClockAtTheFirstAnswerWord() {
        val run = replay(
            listOf(
                0L to "<think>",
                1_000L to "check units</th",
                5_000L to "ink>\n\n",
                13_400L to "The answer is 42."
            )
        )
        assertEquals(ThinkingSplitter.Part("The answer is 42.", "check units"), run.joined)
        assertTrue(run.sawThinkingBlock)
        assertEquals(12_400L, run.thinkingMs)
        assertEquals("Thought for 12 seconds", run.finalLabel())
        assertEquals(run.joined, ThinkingSplitter.split("<think>check units</think>\n\nThe answer is 42."))
    }

    @Test
    fun openTagAloneAndBlankChunkAfterCloseDoNotMoveTheMeasuredWindow() {
        val run = replay(
            listOf(
                0L to "<think>",
                3_000L to "idea",
                8_000L to "</think>",
                8_500L to "\n\n",
                9_600L to "Go"
            )
        )
        assertEquals(ThinkingSplitter.Part("Go", "idea"), run.joined)
        assertEquals(3_000L, run.firstThinkingAt)
        assertEquals(9_600L, run.firstAnswerAt)
        assertEquals("Thought for 7 seconds", run.finalLabel())
    }

    @Test
    fun thinkingVariantOpenTagSplitAcrossChunksReportsRoundedMinutes() {
        val expected = mapOf(
            100_000L to "Thought for 2 minutes",
            149_999L to "Thought for 2 minutes",
            150_000L to "Thought for 3 minutes",
            200_000L to "Thought for 3 minutes"
        )
        expected.forEach { (gap, label) ->
            val run = replay(
                listOf(
                    0L to "<think",
                    100L to "ing>",
                    500L to "step",
                    500L + gap to "</thinking>Done."
                )
            )
            assertEquals(ThinkingSplitter.Part("Done.", "step"), run.joined)
            assertEquals(gap, run.thinkingMs)
            assertEquals(label, run.finalLabel())
        }
    }

    @Test
    fun shortStreamedThinkingCrossesFromMomentToSecondsAtTwoSeconds() {
        val expected = mapOf(
            1_999L to "Thought for a moment",
            2_000L to "Thought for 2 seconds",
            2_499L to "Thought for 2 seconds",
            2_500L to "Thought for 3 seconds"
        )
        expected.forEach { (gap, label) ->
            val run = replay(listOf(0L to "<think>quick", gap to "</think>Ok"))
            assertEquals(ThinkingSplitter.Part("Ok", "quick"), run.joined)
            assertEquals(label, run.finalLabel())
        }
    }

    @Test
    fun characterByCharacterStreamMatchesWholeSplitAndMeasuresFromFirstThinkingChar() {
        val reply = "<think>ab</think>Hi"
        val run = replay(reply.mapIndexed { i, c -> i * 1_000L to c.toString() })
        assertEquals(ThinkingSplitter.split(reply), run.joined)
        assertEquals(ThinkingSplitter.Part("Hi", "ab"), run.joined)
        run.parts.forEach { assertFalse(it.thinking.contains("<")) }
        assertEquals(7_000L, run.firstThinkingAt)
        assertEquals(17_000L, run.firstAnswerAt)
        assertEquals("Thought for 10 seconds", run.finalLabel())
    }

    @Test
    fun literalCloseTagInsideTheAnswerIsReleasedImmediatelyAndKeptByWholeSplit() {
        val run = replay(
            listOf(
                0L to "<think>plan</th",
                4_000L to "ink>Close it with </th",
                4_200L to "ink> like this."
            )
        )
        assertEquals("Close it with </th", run.parts[1].answer)
        assertEquals(ThinkingSplitter.Part("Close it with </think> like this.", "plan"), run.joined)
        assertEquals(
            run.joined,
            ThinkingSplitter.split("<think>plan</think>Close it with </think> like this.")
        )
        assertEquals("Thought for 4 seconds", run.finalLabel())
    }

    @Test
    fun streamedOrphanCloseReplyIsAllAnswerUntilResplitAndHasNoMeasuredDuration() {
        val run = replay(listOf(0L to "Two plus two.\n</th", 700L to "ink>\n\nFour."))
        val raw = "Two plus two.\n</think>\n\nFour."
        assertFalse(run.sawThinkingBlock)
        assertEquals(ThinkingSplitter.Part(raw, ""), run.joined)
        val resplit = ThinkingSplitter.splitOrphanClose(run.joined.answer)
        assertEquals(ThinkingSplitter.Part("Four.", "Two plus two.\n"), resplit)
        assertEquals(resplit, ThinkingSplitter.split(raw))
        assertNull(run.thinkingMs)
        assertEquals("Show thinking", run.finalLabel())
    }

    @Test
    fun unclosedStreamedBlockReleasesHeldPartialTagOnFinishAndHasNoDuration() {
        val run = replay(listOf(0L to "<think>long plan", 2_000L to " still</thi"))
        assertEquals(ThinkingSplitter.Part(thinking = "</thi"), run.parts.last())
        assertEquals(ThinkingSplitter.Part("", "long plan still</thi"), run.joined)
        assertEquals(run.joined, ThinkingSplitter.split("<think>long plan still</thi"))
        assertNull(run.firstAnswerAt)
        assertEquals("Show thinking", run.finalLabel())
    }
}
