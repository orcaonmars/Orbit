package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatFind
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit20ChatPreviewContractAcceptanceTest {

    private val smile = "\uD83D\uDE00"

    private fun msg(role: MessageRole, text: String) = ChatMessage("id", "corr", role, text, 1L)

    @Test
    fun previewNearEndOfMessageClampsWindowToTail() {
        val content = "Intro ".repeat(100) + "final marker"
        assertEquals(612, content.length)
        val result = ChatFind.preview(msg(MessageRole.ASSISTANT, content), "final marker")
        assertEquals("..." + content.takeLast(150), result)
        assertTrue(result.endsWith("final marker"))
        assertEquals(153, result.length)
    }

    @Test
    fun previewAtStartOfMessageHasOnlyTrailingEllipsis() {
        val content = "alpha " + "filler ".repeat(50)
        val normalized = content.trim()
        assertEquals(355, normalized.length)
        val result = ChatFind.preview(msg(MessageRole.USER, content), "alpha")
        assertEquals(normalized.substring(0, 150) + "...", result)
        assertFalse(result.startsWith("..."))
    }

    @Test
    fun previewLengthIsCappedAtMaximumRegardlessOfRequestedSize() {
        val content = "word ".repeat(200) + "needle " + "word ".repeat(200)
        val normalized = content.trim()
        assertEquals(2006, normalized.length)
        val message = msg(MessageRole.ASSISTANT, content)
        val expected = "..." + normalized.substring(920, 1160) + "..."
        assertEquals(expected, ChatFind.preview(message, "needle", maxChars = 240))
        assertEquals(expected, ChatFind.preview(message, "needle", maxChars = 241))
        assertEquals(expected, ChatFind.preview(message, "needle", maxChars = 5000))
        assertEquals(246, expected.length)
    }

    @Test
    fun previewTrimsBothSurrogateBoundariesToWholeCodePoints() {
        val content = "x" + smile.repeat(20) + "target" + smile.repeat(20)
        assertEquals(87, content.length)
        val result = ChatFind.preview(msg(MessageRole.ASSISTANT, content), "target", maxChars = 34)
        assertEquals("..." + smile.repeat(5) + "target" + smile.repeat(8) + "...", result)
        assertEquals(38, result.length)
    }

    @Test
    fun previewWithoutPhraseFallsBackToEarliestTermPosition() {
        val content = "pad ".repeat(60) + "alpha " + "pad ".repeat(60) + "omega " + "pad ".repeat(60)
        val normalized = content.trim()
        assertEquals(731, normalized.length)
        val result = ChatFind.preview(msg(MessageRole.ASSISTANT, content), "omega alpha")
        assertEquals("..." + normalized.substring(190, 340) + "...", result)
        assertTrue(result.contains("alpha"))
        assertFalse(result.contains("omega"))
    }

    @Test
    fun previewOfShortMessageReturnsWhitespaceNormalizedTextAndRejectsNonPositiveSize() {
        val message = msg(MessageRole.USER, "  hello\n\tworld  ")
        assertEquals("hello world", ChatFind.preview(message, "world"))
        assertEquals("", ChatFind.preview(message, "world", maxChars = 0))
        assertEquals("", ChatFind.preview(message, "world", maxChars = -5))
        assertEquals("", ChatFind.preview(message, " \t "))
    }

    @Test
    fun previewEllipsisAppearsExactlyWhenTextExceedsLimit() {
        val fits = "target " + "z".repeat(143)
        assertEquals(150, fits.length)
        assertEquals(fits, ChatFind.preview(msg(MessageRole.ASSISTANT, fits), "target"))

        val overflows = "target " + "z".repeat(144)
        assertEquals(
            "target " + "z".repeat(143) + "...",
            ChatFind.preview(msg(MessageRole.ASSISTANT, overflows), "target")
        )
    }

    @Test
    fun queryRefinementWorkflowRetainsClampedSelection() {
        val messages = listOf(
            msg(MessageRole.USER, "deploy orbit build"),
            msg(MessageRole.ASSISTANT, "orbit build passed"),
            msg(MessageRole.SYSTEM, "orbit build system"),
            msg(MessageRole.ASSISTANT, "Orbit release notes"),
            msg(MessageRole.USER, "release orbit build now")
        )
        val broad = ChatFind.matches(messages, "orbit")
        assertEquals(listOf(0, 1, 3, 4), broad)
        var selection = 0
        repeat(3) { selection = ChatFind.step(selection, 1, broad.size) }
        assertEquals(3, selection)
        assertEquals(4, broad[selection])
        assertEquals(0, ChatFind.step(selection, 1, broad.size))

        val refined = ChatFind.matches(messages, "orbit build")
        assertEquals(listOf(0, 1, 4), refined)
        selection = ChatFind.step(selection, 0, refined.size)
        assertEquals(2, selection)
        assertEquals(4, refined[selection])
        selection = ChatFind.step(selection, 1, refined.size)
        assertEquals(0, refined[selection])
        assertEquals(2, ChatFind.step(selection, -1, refined.size))

        val narrow = ChatFind.matches(messages, "build release orbit")
        assertEquals(listOf(4), narrow)
        assertEquals(0, ChatFind.step(2, 1, narrow.size))

        val none = ChatFind.matches(messages, "missing")
        assertTrue(none.isEmpty())
        assertEquals(0, ChatFind.step(0, 1, none.size))
    }

    @Test
    fun queryLengthLimitAppliesAfterTrimIncludingInnerWhitespace() {
        val messages = listOf(
            msg(MessageRole.USER, "orbit build"),
            msg(MessageRole.ASSISTANT, "unrelated")
        )
        val atLimit = "orbit" + " ".repeat(150) + "build"
        assertEquals(ChatFind.MAX_QUERY_LENGTH, atLimit.length)
        assertEquals(listOf(0), ChatFind.matches(messages, "   $atLimit\n\t"))
        assertEquals("orbit build", ChatFind.preview(messages[0], "   $atLimit\n\t"))

        val overLimit = "orbit" + " ".repeat(151) + "build"
        assertEquals(ChatFind.MAX_QUERY_LENGTH + 1, overLimit.length)
        assertTrue(ChatFind.matches(messages, overLimit).isEmpty())
        assertEquals("", ChatFind.preview(messages[0], overLimit))
    }

    @Test
    fun stepHandlesExtremeDeltasAndStaleIndicesWithoutOverflow() {
        assertEquals(2, ChatFind.step(1, Int.MAX_VALUE, 3))
        assertEquals(1, ChatFind.step(0, Int.MIN_VALUE, 3))
        assertEquals(4, ChatFind.step(Int.MAX_VALUE, 0, 5))
        assertEquals(0, ChatFind.step(Int.MIN_VALUE, 0, 5))
        assertEquals(0, ChatFind.step(5, -7, 4))
        assertEquals(0, ChatFind.step(3, Int.MAX_VALUE, -1))
    }
}
