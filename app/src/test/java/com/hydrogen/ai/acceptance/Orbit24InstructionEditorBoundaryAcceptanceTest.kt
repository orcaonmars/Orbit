package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit24InstructionEditorBoundaryAcceptanceTest {

    private val style = OrbitInstructions.DEFAULT_STYLE

    private fun user(id: String, at: Long = 2L) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = MessageRole.USER,
        content = "hello $id",
        createdAtEpochMs = at
    )

    private fun staleSystem(content: String, at: Long) = ChatMessage(
        id = SystemPromptPolicy.MESSAGE_ID,
        correlationId = SystemPromptPolicy.MESSAGE_ID,
        role = MessageRole.SYSTEM,
        content = content,
        createdAtEpochMs = at
    )

    @Test
    fun defaultStyleLinesHaveNoBlankLinesCarriageReturnsOrEdgeWhitespace() {
        assertFalse(style.contains("\r"))
        assertFalse(style.contains("\n\n"))
        style.split("\n").forEach { line ->
            assertTrue(line.isNotEmpty())
            assertEquals(line.trim(), line)
        }
    }

    @Test
    fun defaultStyleHasOneBalancedPdfTagPairAndUnicodeMathSample() {
        val open = "<pdf title=\"Short title\">"
        val close = "</pdf>"
        assertEquals(1, style.split(open).size - 1)
        assertEquals(1, style.split(close).size - 1)
        assertTrue(style.indexOf(open) < style.indexOf(close))
        assertTrue(style.contains("x², √2, ×, ÷, π, ≤, ½"))
    }

    @Test
    fun unicodeWhitespaceAroundMemoryIsTrimmedAndSurrogatePairsSurvive() {
        val memory = "\u3000\u00A0 😀 café 東京 😀 \u00A0\u3000"
        val text = OrbitInstructions.compose(PersonalProfile(), memory, "  ")
        assertEquals(style + "\n\n" + "😀 café 東京 😀", text)
    }

    @Test
    fun zeroWidthSpaceMemoryIsNotTreatedAsBlank() {
        val text = OrbitInstructions.compose(PersonalProfile(), "\u200B", "  ")
        assertEquals(style + "\n\n\u200B", text)
    }

    @Test
    fun interiorBlankLinesInsideMemoryArePreservedVerbatim() {
        val text = OrbitInstructions.compose(PersonalProfile(), "  first\n\n\nsecond  ", "  ")
        assertEquals(style + "\n\nfirst\n\n\nsecond", text)
    }

    @Test
    fun trailingAndLeadingNewlinesOnPartsNeverWidenTheSeparator() {
        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = "m\n\n\n",
            chatInstructions = "  ",
            projectBlock = "\n\np\n"
        )
        assertEquals(style + "\n\nm\n\np", text)
        assertFalse(text.contains("\n\n\n"))
    }

    @Test
    fun largeBoundedMemoryIsKeptWhole() {
        val memory = "x".repeat(100_000)
        val text = OrbitInstructions.compose(PersonalProfile(), memory, "  ")
        assertEquals(style.length + 2 + memory.length, text.length)
        assertTrue(text.endsWith("\n\n" + memory))
    }

    @Test
    fun applyToKeepsTextVerbatimWithoutTrimming() {
        val text = "  padded ✓\n"
        val applied = OrbitInstructions.applyTo(listOf(user("u1")), text, 5L)
        assertEquals(text, applied.first().content)
        assertEquals(MessageRole.SYSTEM, applied.first().role)
    }

    @Test
    fun applyToTreatsUnicodeOnlyWhitespaceTextAsBlank() {
        val history = listOf(staleSystem("old", 1L), user("u1"))
        val applied = OrbitInstructions.applyTo(history, "\u3000\u00A0\n\t", 5L)
        assertEquals(listOf("u1"), applied.map { it.id })
    }

    @Test
    fun applyToRemovesScatteredStaleSystemCopies() {
        val history = listOf(user("u1"), staleSystem("stale-a", 1L), user("u2"), staleSystem("stale-b", 3L))
        val applied = OrbitInstructions.applyTo(history, "new", 5L)
        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1", "u2"), applied.map { it.id })
        assertEquals("new", applied.first().content)
        assertEquals(1, applied.count { it.id == SystemPromptPolicy.MESSAGE_ID })
    }

    @Test
    fun applyToKeepsSystemRoleMessagesWithOtherIds() {
        val otherSystem = ChatMessage(
            id = "other-system",
            correlationId = "c-other",
            role = MessageRole.SYSTEM,
            content = "kept",
            createdAtEpochMs = 1L
        )
        val applied = OrbitInstructions.applyTo(listOf(otherSystem, user("u1")), "new", 5L)
        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "other-system", "u1"), applied.map { it.id })
    }

    @Test
    fun applyToUsesExtremeTimestampAndPolicyIdsOnLargeHistory() {
        val history = (1..1_000).map { user("u$it", it.toLong()) }
        val applied = OrbitInstructions.applyTo(history, "new", Long.MAX_VALUE)
        assertEquals(1_001, applied.size)
        assertEquals(Long.MAX_VALUE, applied.first().createdAtEpochMs)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, applied.first().correlationId)
        assertEquals(history.map { it.id }, applied.drop(1).map { it.id })
    }
}
