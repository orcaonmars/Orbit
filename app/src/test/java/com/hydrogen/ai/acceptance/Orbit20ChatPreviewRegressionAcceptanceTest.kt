package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatFind
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit20ChatPreviewRegressionAcceptanceTest {

    private fun msg(id: String, role: MessageRole, text: String) =
        ChatMessage(id, "corr-$id", role, text, 1L)

    private fun assertWellFormedSurrogates(label: String, s: String) {
        for (i in s.indices) {
            if (Character.isHighSurrogate(s[i])) {
                assertTrue("$label: dangling high surrogate at $i in '$s'",
                    i + 1 < s.length && Character.isLowSurrogate(s[i + 1]))
            } else if (Character.isLowSurrogate(s[i])) {
                assertTrue("$label: orphaned low surrogate at $i in '$s'",
                    i > 0 && Character.isHighSurrogate(s[i - 1]))
            }
        }
    }

    @Test
    fun previewWindowArithmeticUsesCollapsedWhitespaceOffsets() {
        // Raw offset of "needle" is 700; after collapsing whitespace it is 400.
        val content = "pad\n\t  ".repeat(100) + "needle " + "tail\r\n".repeat(100)
        val normalized = ("pad ".repeat(100) + "needle " + "tail ".repeat(100)).trim()
        assertEquals(906, normalized.length)
        val message = msg("m1", MessageRole.ASSISTANT, content)

        val result = ChatFind.preview(message, "needle")

        // position 400, start = 400 - 150 / 3 = 350, end = 500
        assertEquals("..." + normalized.substring(350, 500) + "...", result)
        assertFalse(result.contains('\n'))
        assertFalse(result.contains('\r'))
        assertFalse(result.contains('\t'))
        assertEquals(listOf(0), ChatFind.matches(listOf(message), "needle"))
    }

    @Test
    fun queryWithTabsAndNewlinesFormsSingleSpacedPhraseAnchor() {
        val content = "thread " + "fill\n".repeat(80) + "needle   thread " + "fill ".repeat(80)
        val normalized = ("thread " + "fill ".repeat(80) + "needle thread " + "fill ".repeat(80)).trim()
        assertEquals(820, normalized.length)
        val message = msg("m1", MessageRole.ASSISTANT, content)
        // Phrase position 407, start = 357, end = 507
        val expected = "..." + normalized.substring(357, 507) + "..."

        assertEquals(expected, ChatFind.preview(message, "needle thread"))
        assertEquals(expected, ChatFind.preview(message, "  NEEDLE\t\n thread "))
        assertEquals(listOf(0), ChatFind.matches(listOf(message), "  NEEDLE\t\n thread "))
    }

    @Test
    fun repeatedTermQueryFallsBackToSingleOccurrenceAnchor() {
        val content = "fill ".repeat(60) + "echo " + "fill ".repeat(60)
        val normalized = content.trim()
        assertEquals(604, normalized.length)
        val message = msg("m1", MessageRole.ASSISTANT, content)
        // Phrase "echo echo" is absent, so the single term at 300 anchors: start 250, end 400.
        val expected = "..." + normalized.substring(250, 400) + "..."

        assertEquals(expected, ChatFind.preview(message, "echo echo"))
        assertEquals(expected, ChatFind.preview(message, "echo ECHO echo"))
        assertEquals(ChatFind.preview(message, "echo"), ChatFind.preview(message, "echo echo"))
        assertEquals(listOf(0), ChatFind.matches(listOf(message), "echo echo"))
    }

    @Test
    fun deletingEarlierNonMatchingMessageKeepsSelectionOnSameMatchedMessage() {
        val before = listOf(
            msg("a", MessageRole.USER, "kickoff notes"),
            msg("b", MessageRole.ASSISTANT, "deploy plan alpha"),
            msg("c", MessageRole.USER, "lunch"),
            msg("d", MessageRole.ASSISTANT, "deploy plan beta"),
            msg("e", MessageRole.USER, "deploy plan gamma")
        )
        val query = "deploy plan"
        val firstMatches = ChatFind.matches(before, query)
        assertEquals(listOf(1, 3, 4), firstMatches)
        val selection = ChatFind.step(0, 1, firstMatches.size)
        assertEquals("deploy plan beta", before[firstMatches[selection]].content)

        val after = before.drop(1)
        val nextMatches = ChatFind.matches(after, query)
        assertEquals(listOf(0, 2, 3), nextMatches)
        val retained = ChatFind.step(selection, 0, nextMatches.size)
        val selected = after[nextMatches[retained]]

        assertEquals(1, retained)
        assertEquals("d", selected.id)
        assertEquals("deploy plan beta", ChatFind.preview(selected, query))
    }

    @Test
    fun deletingSelectedLastMatchClampsSelectionToNewLastMatchThenResets() {
        val messages = listOf(
            msg("a", MessageRole.ASSISTANT, "deploy plan alpha"),
            msg("b", MessageRole.USER, "lunch"),
            msg("c", MessageRole.ASSISTANT, "deploy plan beta"),
            msg("d", MessageRole.USER, "deploy plan gamma")
        )
        val query = "deploy plan"
        val firstMatches = ChatFind.matches(messages, query)
        val selection = ChatFind.step(0, -1, firstMatches.size)
        assertEquals("d", messages[firstMatches[selection]].id)

        val withoutLast = messages.filter { it.id != "d" }
        val shrunk = ChatFind.matches(withoutLast, query)
        assertEquals(listOf(0, 2), shrunk)
        val clamped = ChatFind.step(selection, 0, shrunk.size)
        assertEquals(1, clamped)
        assertEquals("deploy plan beta", ChatFind.preview(withoutLast[shrunk[clamped]], query))
        assertEquals("a", withoutLast[shrunk[ChatFind.step(clamped, 1, shrunk.size)]].id)

        val noMatches = ChatFind.matches(listOf(withoutLast[1]), query)
        assertTrue(noMatches.isEmpty())
        assertEquals(0, ChatFind.step(clamped, 0, noMatches.size))
        assertEquals(0, ChatFind.step(clamped, 1, -3))
    }

    @Test
    fun prependedSystemPromptMentioningQueryShiftsIndicesWithoutChangingSelection() {
        val conversation = listOf(
            msg("u1", MessageRole.USER, "deploy plan alpha"),
            msg("a1", MessageRole.ASSISTANT, "notes"),
            msg("a2", MessageRole.ASSISTANT, "deploy plan beta")
        )
        val query = "deploy plan"
        val firstMatches = ChatFind.matches(conversation, query)
        assertEquals(listOf(0, 2), firstMatches)
        val selection = ChatFind.step(0, 1, firstMatches.size)

        val withSystem = listOf(msg("s", MessageRole.SYSTEM, "Always answer deploy plan questions")) + conversation
        val shifted = ChatFind.matches(withSystem, query)
        assertEquals(listOf(1, 3), shifted)
        assertFalse(shifted.contains(0))

        val retained = ChatFind.step(selection, 0, shifted.size)
        assertEquals("a2", withSystem[shifted[retained]].id)
        assertEquals("u1", withSystem[shifted[ChatFind.step(retained, 1, shifted.size)]].id)
    }

    @Test
    fun surrogateDensePreviewStaysWellFormedAndBoundedAcrossLimitsAndOffsets() {
        val emoji = "\uD83D\uDE00"
        for (prefix in 0..3) {
            val content = "x".repeat(prefix) + emoji.repeat(20) + " target " + emoji.repeat(20)
            val message = msg("m$prefix", MessageRole.ASSISTANT, content)
            for (maxChars in 1..100) {
                val label = "prefix=$prefix maxChars=$maxChars"
                val result = ChatFind.preview(message, "target", maxChars)
                assertWellFormedSurrogates(label, result)
                assertTrue("$label length ${result.length}", result.length <= maxChars + 6)
                if (maxChars >= 10) assertTrue("$label missing match: '$result'", result.contains("target"))
                if (content.length <= maxChars) assertEquals(label, content, result)
            }
        }
    }
}
