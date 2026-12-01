package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatFind
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit20ChatPreviewBoundaryAcceptanceTest {
    private val emoji = "\uD83D\uDE00"

    private fun message(role: MessageRole, text: String) = ChatMessage("id", "corr", role, text, 1L)

    @Test
    fun previewPlacesMidTextMatchExactlyOneThirdIntoWindow() {
        val text = "w ".repeat(150) + "needle " + "w ".repeat(150).trimEnd()
        assertEquals(606, text.length)
        val result = ChatFind.preview(message(MessageRole.ASSISTANT, text), "needle")
        assertEquals("..." + text.substring(250, 400) + "...", result)
        assertEquals(156, result.length)
        assertEquals(50, result.removePrefix("...").indexOf("needle"))
    }

    @Test
    fun leadingEllipsisAppearsOnlyOnceMatchPassesOneThirdOfLimit() {
        val tail = "needle " + "w ".repeat(100).trimEnd()
        val atThreshold = "w ".repeat(25) + tail
        val pastThreshold = "x" + "w ".repeat(25) + tail
        val first = ChatFind.preview(message(MessageRole.ASSISTANT, atThreshold), "needle")
        assertEquals(atThreshold.substring(0, 150) + "...", first)
        assertFalse(first.startsWith("..."))
        val second = ChatFind.preview(message(MessageRole.ASSISTANT, pastThreshold), "needle")
        assertEquals("..." + pastThreshold.substring(1, 151) + "...", second)
    }

    @Test
    fun previewKeepsFullWindowWhenBoundariesFallBetweenSurrogatePairs() {
        val text = emoji.repeat(100) + " needle " + emoji.repeat(100)
        assertEquals(408, text.length)
        val result = ChatFind.preview(message(MessageRole.ASSISTANT, text), "needle", maxChars = 154)
        assertEquals("..." + text.substring(150, 304) + "...", result)
        assertEquals(154, result.length - 6)
        assertTrue(Character.isHighSurrogate(result[3]))
        assertTrue(Character.isLowSurrogate(result[result.length - 4]))
    }

    @Test
    fun tinyPreviewLimitsStartAtMatchAndStayBounded() {
        val text = "w ".repeat(100) + "needle " + "w ".repeat(100).trimEnd()
        val msg = message(MessageRole.ASSISTANT, text)
        assertEquals("...n...", ChatFind.preview(msg, "needle", maxChars = 1))
        assertEquals("...ne...", ChatFind.preview(msg, "needle", maxChars = 2))
        assertEquals("... ne...", ChatFind.preview(msg, "needle", maxChars = 3))
        assertEquals("n...", ChatFind.preview(message(MessageRole.USER, "needle"), "needle", maxChars = 1))
    }

    @Test
    fun previewPrefersLaterExactPhraseOverEarlierSingleTerm() {
        val text = "alpha " + "w ".repeat(200) + "alpha beta" + " w".repeat(200)
        assertEquals(816, text.length)
        val result = ChatFind.preview(message(MessageRole.ASSISTANT, text), "alpha beta")
        assertEquals("..." + text.substring(356, 506) + "...", result)
        assertEquals(50, result.removePrefix("...").indexOf("alpha beta"))
    }

    @Test
    fun previewWindowIsIndependentOfQueryCase() {
        val text = "w ".repeat(150) + "Needle " + "w ".repeat(150).trimEnd()
        val msg = message(MessageRole.ASSISTANT, text)
        val lower = ChatFind.preview(msg, "needle")
        assertEquals(lower, ChatFind.preview(msg, "NEEDLE"))
        assertEquals("..." + text.substring(250, 400) + "...", lower)
        assertTrue(lower.contains("Needle"))
    }

    @Test
    fun emptyConversationsAndEmptyContentYieldNoMatchesOrPreview() {
        assertTrue(ChatFind.matches(emptyList(), "orbit").isEmpty())
        val empty = message(MessageRole.USER, "")
        assertTrue(ChatFind.matches(listOf(empty), "orbit").isEmpty())
        assertEquals("", ChatFind.preview(empty, "orbit"))
        assertEquals("", ChatFind.preview(empty, ""))
        assertTrue(ChatFind.matches(listOf(message(MessageRole.USER, "orbit")), "\t\n ").isEmpty())
        assertEquals("", ChatFind.preview(message(MessageRole.USER, "orbit"), "\t\n "))
    }

    @Test
    fun matchResultsIgnoreTermOrderAndRepetition() {
        val messages = listOf(
            message(MessageRole.SYSTEM, "orbit engine"),
            message(MessageRole.USER, "engine orbit chat"),
            message(MessageRole.ASSISTANT, "orbit"),
            message(MessageRole.USER, "ENGINE and Orbit")
        )
        val expected = listOf(1, 3)
        assertEquals(expected, ChatFind.matches(messages, "orbit engine"))
        assertEquals(expected, ChatFind.matches(messages, "engine orbit"))
        assertEquals(expected, ChatFind.matches(messages, "engine orbit engine"))
    }

    @Test
    fun zeroDeltaRetainsInRangeSelectionAndClampsStaleOnes() {
        assertEquals(1, ChatFind.step(1, 0, 3))
        assertEquals(2, ChatFind.step(5, 0, 3))
        assertEquals(0, ChatFind.step(-7, 0, 3))
        assertEquals(0, ChatFind.step(0, 0, 1))
        assertEquals(0, ChatFind.step(9, 0, 1))
        assertEquals(0, ChatFind.step(3, 5, -4))
        assertEquals(Int.MAX_VALUE - 1, ChatFind.step(Int.MAX_VALUE, 0, Int.MAX_VALUE))
    }

    @Test
    fun steppingRoundTripsAndFullCyclesReturnToSameSelection() {
        for (count in 1..6) {
            for (i in 0 until count) {
                assertEquals(i, ChatFind.step(ChatFind.step(i, 1, count), -1, count))
                assertEquals(i, ChatFind.step(i, count, count))
                assertEquals(i, ChatFind.step(i, -count, count))
                for (delta in -10..10) {
                    assertTrue(ChatFind.step(i, delta, count) in 0 until count)
                }
            }
        }
    }
}
