package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ThinkingSplitter
import com.hydrogen.ai.model.ThoughtLineText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit29ThinkingDisplayContractAcceptanceTest {

    @Test
    fun secondsLabelRoundsHalfUpBelowTheMinutesBoundary() {
        assertEquals("Thought for 2 seconds", ThoughtLineText.label(live = false, thinkingMs = 2_499))
        assertEquals("Thought for 3 seconds", ThoughtLineText.label(live = false, thinkingMs = 2_500))
        assertEquals("Thought for 59 seconds", ThoughtLineText.label(live = false, thinkingMs = 59_499))
        assertEquals("Thought for 60 seconds", ThoughtLineText.label(live = false, thinkingMs = 59_500))
        assertEquals("Thought for 99 seconds", ThoughtLineText.label(live = false, thinkingMs = 99_499))
    }

    @Test
    fun minutesLabelRoundsToNearestMinuteFromTheBoundaryUp() {
        assertEquals("Thought for 2 minutes", ThoughtLineText.label(live = false, thinkingMs = 100_001))
        assertEquals("Thought for 2 minutes", ThoughtLineText.label(live = false, thinkingMs = 149_999))
        assertEquals("Thought for 3 minutes", ThoughtLineText.label(live = false, thinkingMs = 150_000))
        assertEquals("Thought for 3 minutes", ThoughtLineText.label(live = false, thinkingMs = 209_999))
        assertEquals("Thought for 4 minutes", ThoughtLineText.label(live = false, thinkingMs = 210_000))
        assertEquals("Thought for 60 minutes", ThoughtLineText.label(live = false, thinkingMs = 3_600_000))
    }

    @Test
    fun liveStateWinsOverAnyRecordedDuration() {
        assertEquals("Thinking", ThoughtLineText.label(live = true, thinkingMs = 0))
        assertEquals("Thinking", ThoughtLineText.label(live = true, thinkingMs = 99_999))
        assertEquals("Thinking", ThoughtLineText.label(live = true, thinkingMs = Long.MAX_VALUE))
    }

    @Test
    fun streamedReplyMovesFromLiveLabelToMeasuredDurationLabel() {
        val splitter = ThinkingSplitter()

        assertEquals(ThinkingSplitter.Part(), splitter.feed("<think>"))
        assertTrue(splitter.sawThinkingBlock)
        assertEquals("Thinking", ThoughtLineText.label(live = true, thinkingMs = null))

        val firstThinkingAt = 1_400L
        assertEquals(ThinkingSplitter.Part(thinking = "Check units"), splitter.feed("Check units"))
        assertEquals(ThinkingSplitter.Part(thinking = " then add."), splitter.feed(" then add.</th"))

        // The close tag completes, but no answer word has arrived yet, so the line stays live.
        assertTrue(splitter.feed("ink>\n").isEmpty())

        val answerAt = 14_250L
        assertEquals(ThinkingSplitter.Part(answer = "Total: 7 kg."), splitter.feed("Total: 7 kg."))
        assertTrue(splitter.finish().isEmpty())

        assertEquals(
            "Thought for 13 seconds",
            ThoughtLineText.label(live = false, thinkingMs = answerAt - firstThinkingAt)
        )

        // The same reply delivered whole splits identically and has no measured duration.
        assertEquals(
            ThinkingSplitter.Part(answer = "Total: 7 kg.", thinking = "Check units then add."),
            ThinkingSplitter.split("<think>Check units then add.</think>\nTotal: 7 kg.")
        )
        assertEquals("Show thinking", ThoughtLineText.label(live = false, thinkingMs = null))
    }

    @Test
    fun thinkingVariantBlockKeepsShortCloseTagAsThinkingContent() {
        val splitter = ThinkingSplitter()
        assertEquals(ThinkingSplitter.Part(), splitter.feed("<thin"))
        assertFalse(splitter.sawThinkingBlock)
        assertEquals(ThinkingSplitter.Part(), splitter.feed("king>"))
        assertTrue(splitter.sawThinkingBlock)

        // "</think" could start "</thinking>", so it is held back until it proves otherwise.
        assertEquals(ThinkingSplitter.Part(thinking = "a"), splitter.feed("a</think"))
        assertEquals(ThinkingSplitter.Part(thinking = "</think>b"), splitter.feed(">b"))
        assertEquals(ThinkingSplitter.Part(answer = "c"), splitter.feed("</thinking>c"))

        assertEquals(
            ThinkingSplitter.Part(answer = "c", thinking = "a</think>b"),
            ThinkingSplitter.split("<thinking>a</think>b</thinking>c")
        )
    }

    @Test
    fun blankChunksAfterCloseTagAreDroppedUntilTheAnswerStarts() {
        val splitter = ThinkingSplitter()
        assertEquals(ThinkingSplitter.Part(thinking = "x"), splitter.feed("<think>x</think>"))
        assertTrue(splitter.feed("\n\n").isEmpty())
        assertEquals(ThinkingSplitter.Part(answer = "Hi"), splitter.feed("  Hi"))
        // Once the answer has started, its whitespace is kept verbatim.
        assertEquals(ThinkingSplitter.Part(answer = " there"), splitter.feed(" there"))
        assertTrue(splitter.finish().isEmpty())
    }

    @Test
    fun leadingWhitespaceBeforePlainAnswerIsHeldThenReleasedVerbatim() {
        val splitter = ThinkingSplitter()
        assertTrue(splitter.feed("\n ").isEmpty())
        assertEquals(ThinkingSplitter.Part(answer = "\n Hello"), splitter.feed("Hello"))
        assertEquals(
            ThinkingSplitter.Part(answer = " <think>x</think>"),
            splitter.feed(" <think>x</think>")
        )
        assertTrue(splitter.finish().isEmpty())
        assertFalse(splitter.sawThinkingBlock)
    }

    @Test
    fun orphanCloseTagSplitsCaseInsensitivelyAtFirstOccurrenceOnly() {
        val expected = ThinkingSplitter.Part(answer = "Final.", thinking = "Mull it over.")
        assertEquals(expected, ThinkingSplitter.splitOrphanClose("Mull it over.</THINK>\n  Final."))
        assertEquals(expected, ThinkingSplitter.split("Mull it over.</THINK>\n  Final."))

        assertEquals(
            ThinkingSplitter.Part(answer = "b</think>c", thinking = "a"),
            ThinkingSplitter.split("a</think>b</think>c")
        )
    }

    @Test
    fun orphanCloseTagIsRejectedAfterTagTextFenceOrBlankLead() {
        val tagText = "Explain <thinking> vs </think> tags"
        assertNull(ThinkingSplitter.splitOrphanClose(tagText))
        assertEquals(ThinkingSplitter.Part(answer = tagText), ThinkingSplitter.split(tagText))

        val fenced = "Fence ```</think>``` here"
        assertNull(ThinkingSplitter.splitOrphanClose(fenced))
        assertEquals(ThinkingSplitter.Part(answer = fenced), ThinkingSplitter.split(fenced))

        val blankLead = "   </think>x"
        assertNull(ThinkingSplitter.splitOrphanClose(blankLead))
        assertEquals(ThinkingSplitter.Part(answer = blankLead), ThinkingSplitter.split(blankLead))
    }

    @Test
    fun emptyChunksAndRepeatedFinishAreNoOps() {
        val splitter = ThinkingSplitter()
        assertTrue(splitter.feed("").isEmpty())
        assertFalse(splitter.sawThinkingBlock)

        assertEquals(ThinkingSplitter.Part(thinking = "a"), splitter.feed("<think>a"))
        assertTrue(splitter.feed("").isEmpty())
        assertTrue(splitter.feed("</think>").isEmpty())
        assertTrue(splitter.feed("").isEmpty())
        assertEquals(ThinkingSplitter.Part(answer = "B"), splitter.feed("B"))

        assertTrue(splitter.finish().isEmpty())
        assertTrue(splitter.finish().isEmpty())
        assertTrue(splitter.sawThinkingBlock)

        assertFalse(ThinkingSplitter.Part(thinking = " ").isEmpty())
        assertFalse(ThinkingSplitter.Part(answer = " ").isEmpty())
    }
}
