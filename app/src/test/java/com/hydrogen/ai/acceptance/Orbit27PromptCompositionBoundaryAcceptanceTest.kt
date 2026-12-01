package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ReasoningMode
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit27PromptCompositionBoundaryAcceptanceTest {

    private fun message(id: String, role: MessageRole, content: String, at: Long) = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = content,
        createdAtEpochMs = at
    )

    private fun user(id: String = "u-1", content: String = "hello") =
        message(id, MessageRole.USER, content, 1_000L)

    @Test
    fun normalizeKeepsInteriorLineBreaksAndIndentation() {
        val raw = "\n  Line one\n\n    - indented item\t\n"
        assertEquals("Line one\n\n    - indented item", SystemPromptPolicy.normalize(raw))
    }

    @Test
    fun normalizeStripsUnicodeSpaceSeparatorsAtEdges() {
        // Ideographic space, no-break space, em space and line separator around the text.
        val raw = "\u3000\u00A0Answer briefly\u2003\u2028"
        assertEquals("Answer briefly", SystemPromptPolicy.normalize(raw))
    }

    @Test
    fun unicodeWhitespaceOnlyPromptLeavesDispatchUntouched() {
        val messages = listOf(user())
        val blankUnicode = "\u3000\u00A0\u2003\t\n" + " ".repeat(10_000)
        assertSame(messages, SystemPromptPolicy.applyTo(messages, blankUnicode, 5_000L))

        val empty = emptyList<ChatMessage>()
        assertSame(empty, SystemPromptPolicy.applyTo(empty, blankUnicode, 5_000L))
    }

    @Test
    fun normalizeTrimsLeadingWhitespaceBeforeApplyingCap() {
        val padding = " ".repeat(SystemPromptPolicy.MAX_LENGTH + 1_000)
        assertEquals("x", SystemPromptPolicy.normalize(padding + "x" + padding))
    }

    @Test
    fun nonLatinPromptIsDispatchedVerbatimAfterEdgeTrim() {
        val body = "\u8BF7\u7B80\u6D01\u56DE\u7B54 caf\u00E9 \uD83D\uDE00 \u05E9\u05DC\u05D5\u05DD"
        val result = SystemPromptPolicy.applyTo(listOf(user()), "  $body\n", 7_000L)

        assertEquals(2, result.size)
        val system = result[0]
        assertEquals(MessageRole.SYSTEM, system.role)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, system.id)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, system.correlationId)
        assertEquals(body, system.content)
    }

    @Test
    fun promptIntoEmptyHistoryYieldsSingleSystemMessage() {
        val result = SystemPromptPolicy.applyTo(emptyList(), "Be brief", 42L)

        assertEquals(1, result.size)
        assertEquals(MessageRole.SYSTEM, result[0].role)
        assertEquals("Be brief", result[0].content)
        assertEquals(42L, result[0].createdAtEpochMs)
    }

    @Test
    fun reapplyingPromptKeepsExactlyOneChatSystemMessage() {
        val original = user()
        val first = SystemPromptPolicy.applyTo(listOf(original), "Be brief", 1L)
        val second = SystemPromptPolicy.applyTo(first, "Be brief", 2L)

        assertEquals(2, second.size)
        assertEquals(1, second.count { it.id == SystemPromptPolicy.MESSAGE_ID })
        assertEquals(SystemPromptPolicy.MESSAGE_ID, second[0].id)
        assertEquals(2L, second[0].createdAtEpochMs)
        assertSame(original, second[1])
    }

    @Test
    fun largeHistoryKeepsOrderAfterPrepend() {
        val history = (0 until 1_000).map { i ->
            val role = if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
            message("m-$i", role, "turn $i", i.toLong())
        }
        val result = SystemPromptPolicy.applyTo(history, "Stay on topic", 9_999L)

        assertEquals(history.size + 1, result.size)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, result[0].id)
        assertEquals(history, result.drop(1))
        assertEquals(1, result.count { it.role == MessageRole.SYSTEM })
    }

    @Test
    fun reasoningModeLabelsAreInDisplayOrderAndDistinct() {
        assertEquals(
            listOf("Auto", "Low", "Medium", "High", "Extra High", "Ultra"),
            ReasoningMode.entries.map { it.label }
        )
        val descriptions = ReasoningMode.entries.map { it.description }
        assertTrue(descriptions.all { it.isNotBlank() && it == it.trim() })
        assertEquals(descriptions.size, descriptions.toSet().size)
    }

    @Test
    fun onlyAutoLacksEffortAndOnlyTopTwoModesAreExtended() {
        assertEquals(
            listOf(null, "low", "medium", "high", "xhigh", "max"),
            ReasoningMode.entries.map { it.effort }
        )
        assertNull(ReasoningMode.AUTO.effort)
        assertEquals(
            listOf(ReasoningMode.EXTRA_HIGH, ReasoningMode.ULTRA),
            ReasoningMode.entries.filter { it.isExtended }
        )
        assertFalse(ReasoningMode.AUTO.isExtended)
    }

    @Test
    fun fromStoredRoundTripsNamesButRejectsLabelsAndCaseVariants() {
        for (mode in ReasoningMode.entries) {
            assertEquals(mode, ReasoningMode.fromStored(mode.name))
        }
        assertEquals(ReasoningMode.AUTO, ReasoningMode.fromStored(""))
        assertEquals(ReasoningMode.AUTO, ReasoningMode.fromStored("high"))
        assertEquals(ReasoningMode.AUTO, ReasoningMode.fromStored("Extra High"))
        assertEquals(ReasoningMode.AUTO, ReasoningMode.fromStored(" HIGH "))
        assertEquals(ReasoningMode.AUTO, ReasoningMode.fromStored("\u0048\u0399GH"))
    }
}
