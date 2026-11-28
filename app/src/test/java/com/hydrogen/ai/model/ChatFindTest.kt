package com.hydrogen.ai.model

import org.junit.Assert.*
import org.junit.Test

class ChatFindTest {
    private fun message(role: MessageRole, text: String) = ChatMessage("id", "corr", role, text, 1L)
    @Test fun multiTermCaseInsensitiveSearchUsesDisplayedMessagesOnly() {
        val messages = listOf(message(MessageRole.SYSTEM, "Orbit engine"),
            message(MessageRole.USER, "Orbit chat"), message(MessageRole.ASSISTANT, "Engine for ORBIT"))
        assertEquals(listOf(2), ChatFind.matches(messages, "orbit   engine"))
        assertEquals(listOf(1, 2), ChatFind.matches(messages, "orbit"))
        assertTrue(ChatFind.matches(messages, "  ").isEmpty())
    }
    @Test fun navigationWrapsBothWays() {
        assertEquals(2, ChatFind.step(0, -1, 3))
        assertEquals(0, ChatFind.step(2, 1, 3))
        assertEquals(0, ChatFind.step(1, 1, 0))
    }
    @Test fun navigationClampsStalePositionWhenMatchCountShrinks() {
        assertEquals(0, ChatFind.step(4, -1, 2))
        assertEquals(0, ChatFind.step(4, 1, 2))
        assertEquals(1, ChatFind.step(-2, 1, 3))
    }

    @Test fun previewsLocateMatchesDeepInLongReplies() {
        val content = "Intro ".repeat(100) + "Section 15 has a unique answer. " + "Outro ".repeat(100)
        val result = ChatFind.preview(message(MessageRole.ASSISTANT, content), "Section 15")
        assertTrue(result.contains("Section 15"))
        assertTrue(result.length <= 156)
        assertTrue(result.startsWith("..."))
        assertTrue(ChatFind.preview(message(MessageRole.USER, "abc"), "missing").isEmpty())
    }

    @Test fun trimmedMaxLengthQueryMatchesAndPreviewsConsistently() {
        val term = "a".repeat(ChatFind.MAX_QUERY_LENGTH)
        val paddedQuery = "  $term  "
        val msg = message(MessageRole.ASSISTANT, "prefix $term suffix")
        assertEquals(listOf(0), ChatFind.matches(listOf(msg), paddedQuery))
        assertTrue(ChatFind.preview(msg, paddedQuery).isNotEmpty())
        val overLimit = "a".repeat(ChatFind.MAX_QUERY_LENGTH + 1)
        assertTrue(ChatFind.matches(listOf(msg), overLimit).isEmpty())
        assertTrue(ChatFind.preview(msg, overLimit).isEmpty())
    }

    @Test fun diacriticAndLigatureQueriesMatchAndPreview() {
        val msg = message(MessageRole.ASSISTANT, "Updated Résumé for Friedrichstraße office")
        assertEquals(listOf(0), ChatFind.matches(listOf(msg), "resume strasse"))
        assertTrue(ChatFind.preview(msg, "resume").contains("Résumé"))
        assertTrue(ChatFind.preview(msg, "strasse").contains("Friedrichstraße"))
    }

    @Test fun previewNeverSplitsSurrogatePairs() {
        val content = "x" + "\uD83D\uDE00".repeat(30) + " target " + "\uD83D\uDE00".repeat(30)
        val result = ChatFind.preview(message(MessageRole.ASSISTANT, content), "target", maxChars = 40)
        assertTrue(result.contains("target"))
        for (i in result.indices) {
            if (Character.isHighSurrogate(result[i])) {
                assertTrue(i + 1 < result.length && Character.isLowSurrogate(result[i + 1]))
            } else if (Character.isLowSurrogate(result[i])) {
                assertTrue(i > 0 && Character.isHighSurrogate(result[i - 1]))
            }
        }
    }
}
