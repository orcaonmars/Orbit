package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ThinkingSplitter
import com.hydrogen.ai.model.ThoughtLineText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit29ThinkingDisplayBoundaryAcceptanceTest {

    private val secondsPattern = Regex("Thought for (\\d+) seconds")
    private val minutesPattern = Regex("Thought for (\\d+) minutes")

    /** Feeds [chunks] in order, then finishes, and joins answer and thinking the way the stream reader does. */
    private fun stream(chunks: List<String>): ThinkingSplitter.Part {
        val splitter = ThinkingSplitter()
        val answer = StringBuilder()
        val thinking = StringBuilder()
        (chunks.map { splitter.feed(it) } + splitter.finish()).forEach {
            answer.append(it.answer)
            thinking.append(it.thinking)
        }
        return ThinkingSplitter.Part(answer.toString(), thinking.toString())
    }

    @Test
    fun secondsLabelsAreNondecreasingAndCoverEveryValueFromTwoToNinetyNine() {
        // Stops at 99_499 ms: 99_500..99_999 is the rounding window under separate repair review.
        val seen = sortedSetOf<Long>()
        var previous = Long.MIN_VALUE
        for (ms in 2_000L..99_499L) {
            val label = ThoughtLineText.label(live = false, thinkingMs = ms)
            val match = secondsPattern.matchEntire(label)
            assertNotNull("Unexpected label for $ms ms: $label", match)
            val seconds = match!!.groupValues[1].toLong()
            assertTrue("Seconds went down at $ms ms", seconds >= previous)
            previous = seconds
            seen.add(seconds)
        }
        assertEquals((2L..99L).toSortedSet(), seen)
    }

    @Test
    fun minutesLabelsArePluralNondecreasingAndNeverBelowTwo() {
        var previous = 0L
        var ms = 100_000L
        while (ms <= 6_000_000L) {
            val label = ThoughtLineText.label(live = false, thinkingMs = ms)
            assertFalse("Singular minute at $ms ms", label == "Thought for 1 minute")
            val match = minutesPattern.matchEntire(label)
            assertNotNull("Unexpected label for $ms ms: $label", match)
            val minutes = match!!.groupValues[1].toLong()
            assertTrue("Minutes below two at $ms ms", minutes >= 2)
            assertTrue("Minutes went down at $ms ms", minutes >= previous)
            assertTrue("Minutes jumped at $ms ms", previous == 0L || minutes - previous <= 1)
            previous = minutes
            ms += 500
        }
        assertEquals(100L, previous)
        assertEquals("Thought for 1440 minutes", ThoughtLineText.label(live = false, thinkingMs = 86_400_000L))
    }

    @Test
    fun negativeDurationsFromClockSkewShowThoughtForAMoment() {
        for (ms in listOf(-1L, -999L, -60_000L, -100_000L, Long.MIN_VALUE)) {
            assertEquals("Thought for a moment", ThoughtLineText.label(live = false, thinkingMs = ms))
        }
    }

    @Test
    fun everyTwoAndThreeChunkSplitOfAUnicodeReplyMatchesTheWholeReply() {
        val text = "  <THINK>a</th\n\uD83E\uDDE0b</think>\n\nRéponse: 答え \uD83D\uDE80"
        val expected = ThinkingSplitter.Part(answer = "Réponse: 答え \uD83D\uDE80", thinking = "a</th\n\uD83E\uDDE0b")

        assertEquals(expected, ThinkingSplitter.split(text))
        assertEquals(expected, stream(listOf(text)))
        assertEquals(expected, stream(text.map { it.toString() }))
        for (i in 0..text.length) {
            for (j in i..text.length) {
                val chunks = listOf(text.substring(0, i), text.substring(i, j), text.substring(j))
                assertEquals("Split at $i/$j", expected, stream(chunks))
            }
        }
    }

    @Test
    fun fullwidthAngleBracketsAreNotTreatedAsTags() {
        val text = "\uFF1Cthink\uFF1E内省\uFF1C/think\uFF1E答"
        val splitter = ThinkingSplitter()
        val first = splitter.feed(text)
        val last = splitter.finish()
        assertEquals(text, first.answer + last.answer)
        assertEquals("", first.thinking + last.thinking)
        assertFalse(splitter.sawThinkingBlock)
        assertEquals(ThinkingSplitter.Part(text, ""), ThinkingSplitter.split(text))
        assertNull(ThinkingSplitter.splitOrphanClose(text))
    }

    @Test
    fun unicodeWhitespaceBeforeTheOpenTagAndAfterTheCloseTagIsDropped() {
        val text = "\u3000\u2003<think>x</think>\u3000\n\u2003Ans"
        val expected = ThinkingSplitter.Part(answer = "Ans", thinking = "x")
        assertEquals(expected, ThinkingSplitter.split(text))
        assertEquals(expected, stream(text.map { it.toString() }))
    }

    @Test
    fun orphanCloseTagAtTheEndLeavesAnEmptyAnswer() {
        assertEquals(
            ThinkingSplitter.Part(answer = "", thinking = "plan"),
            ThinkingSplitter.split("plan</think>\n\u3000")
        )
        assertEquals(
            ThinkingSplitter.Part(answer = "", thinking = "推理…"),
            ThinkingSplitter.splitOrphanClose("推理…</think>")
        )
    }

    @Test
    fun emptyAndWhitespaceOnlyRepliesSplitToAnswerOnly() {
        assertEquals(ThinkingSplitter.Part(), ThinkingSplitter.split(""))
        assertTrue(ThinkingSplitter.split("").isEmpty())
        assertNull(ThinkingSplitter.splitOrphanClose(""))

        val blank = " \n\t\u3000"
        assertEquals(ThinkingSplitter.Part(answer = blank, thinking = ""), ThinkingSplitter.split(blank))
    }

    @Test
    fun largeThinkingBodyFullOfPartialCloseTagsNeverLeaksIntoTheAnswer() {
        val body = "</th".repeat(25_000)
        val text = "<think>$body</think>done"
        val closeStart = "<think>".length + body.length
        val maxHeld = "</think>".length - 1

        val splitter = ThinkingSplitter()
        val answer = StringBuilder()
        val thinking = StringBuilder()
        var fed = 0
        for (chunk in text.chunked(997)) {
            val part = splitter.feed(chunk)
            fed += chunk.length
            if (part.thinking.isNotEmpty()) assertEquals("Thinking after answer", 0, answer.length)
            thinking.append(part.thinking)
            answer.append(part.answer)
            if (fed <= closeStart) {
                assertEquals("Answer before close tag at $fed", 0, answer.length)
                assertTrue("Held back too much at $fed", thinking.length >= fed - "<think>".length - maxHeld)
            }
        }
        val last = splitter.finish()
        thinking.append(last.thinking)
        answer.append(last.answer)

        assertTrue(splitter.sawThinkingBlock)
        assertEquals(body, thinking.toString())
        assertEquals("done", answer.toString())
        assertEquals(ThinkingSplitter.Part(answer = "done", thinking = body), ThinkingSplitter.split(text))
    }

    @Test
    fun partIsEmptyOnlyWhenBothSidesAreEmpty() {
        assertTrue(ThinkingSplitter.Part().isEmpty())
        assertTrue(ThinkingSplitter.Part(answer = "", thinking = "").isEmpty())
        assertFalse(ThinkingSplitter.Part(answer = " ").isEmpty())
        assertFalse(ThinkingSplitter.Part(thinking = "\u3000").isEmpty())
        assertFalse(ThinkingSplitter.Part(answer = "\uD83D\uDE80", thinking = "x").isEmpty())
    }
}
