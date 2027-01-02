package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstructionEditorContractTest {

    private fun user(id: String, content: String, at: Long) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = MessageRole.USER,
        content = content,
        createdAtEpochMs = at
    )

    @Test
    fun defaultStyleIsNineLinesStartingWithOrbitIdentity() {
        val lines = OrbitInstructions.DEFAULT_STYLE.split("\n")
        assertEquals(9, lines.size)
        for (tag in listOf("pdf", "slides", "sheets")) assertTrue(lines.any { "<$tag title=" in it && "</$tag>" in it })
        assertTrue(lines.any { "```mermaid" in it && "```chart" in it })
        assertTrue(lines.first().startsWith("You are Pagoda, a helpful assistant."))
        assertTrue(lines.none { it.isBlank() })
        assertFalse(OrbitInstructions.DEFAULT_STYLE.contains("\n\n"))
    }

    @Test
    fun memoryOnlyIsTrimmedAndJoinedWithOneBlankLine() {
        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = "  Saved notes:\n- Prefers tea  \n",
            chatInstructions = "   "
        )
        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\nSaved notes:\n- Prefers tea", text)
    }

    @Test
    fun projectOnlyIsTrimmedAndJoinedWithOneBlankLine() {
        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = null,
            chatInstructions = "",
            projectBlock = "\n  Project: Garden planner\n"
        )
        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\nProject: Garden planner", text)
    }

    @Test
    fun nullMemoryAndWhitespaceProjectCollapseToDefaultStyle() {
        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = null,
            chatInstructions = " \t ",
            projectBlock = " \n\t "
        )
        assertEquals(OrbitInstructions.DEFAULT_STYLE, text)
    }

    @Test
    fun projectSitsAfterMemoryAndBeforeChatInstructions() {
        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = "Saved notes:\n- Lives in Oslo",
            chatInstructions = "Answer in French.",
            projectBlock = "Project: Trip budget"
        )
        val prefix = OrbitInstructions.DEFAULT_STYLE +
            "\n\nSaved notes:\n- Lives in Oslo" +
            "\n\nProject: Trip budget\n\n"
        assertTrue(text.startsWith(prefix))
        assertTrue(text.indexOf("Answer in French.") >= prefix.length)
    }

    @Test
    fun editingChatInstructionsOnlyChangesTheTail() {
        val prefix = OrbitInstructions.DEFAULT_STYLE + "\n\nSaved notes:\n- Likes hiking\n\nProject: Maps\n\n"
        val first = OrbitInstructions.compose(
            PersonalProfile(), "Saved notes:\n- Likes hiking", "Answer in French.", "Project: Maps"
        )
        val edited = OrbitInstructions.compose(
            PersonalProfile(), "Saved notes:\n- Likes hiking", "Answer in Spanish.", "Project: Maps"
        )
        assertTrue(first.startsWith(prefix))
        assertTrue(edited.startsWith(prefix))
        assertNotEquals(first, edited)
        assertTrue(first.contains("Answer in French.") && !first.contains("Answer in Spanish."))
        assertTrue(edited.contains("Answer in Spanish.") && !edited.contains("Answer in French."))
    }

    @Test
    fun clearingChatInstructionsRestoresTheBaseComposition() {
        val withChat = OrbitInstructions.compose(PersonalProfile(), "Saved notes:\n- Vegan", "Answer in French.")
        val cleared = OrbitInstructions.compose(PersonalProfile(), "Saved notes:\n- Vegan", "    ")
        assertNotEquals(withChat, cleared)
        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\nSaved notes:\n- Vegan", cleared)
        assertEquals(OrbitInstructions.compose(PersonalProfile(), "Saved notes:\n- Vegan", ""), cleared)
    }

    @Test
    fun composeIsDeterministicForIdenticalInputs() {
        val a = OrbitInstructions.compose(PersonalProfile(name = "Sam"), "Saved notes:\n- A", "Be brief.", "Project: X")
        val b = OrbitInstructions.compose(PersonalProfile(name = "Sam"), "Saved notes:\n- A", "Be brief.", "Project: X")
        assertEquals(a, b)
        assertFalse(a.contains("\n\n\n"))
    }

    @Test
    fun applyToEmptyHistoryCreatesOneSystemMessage() {
        val applied = OrbitInstructions.applyTo(emptyList(), "Be brief.", 42L)
        assertEquals(1, applied.size)
        val system = applied.single()
        assertEquals(SystemPromptPolicy.MESSAGE_ID, system.id)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, system.correlationId)
        assertEquals(MessageRole.SYSTEM, system.role)
        assertEquals("Be brief.", system.content)
        assertEquals(42L, system.createdAtEpochMs)
    }

    @Test
    fun applyToHistoryWithoutSystemPrependsAndKeepsOrderAndInputUntouched() {
        val history = listOf(user("u1", "Hi", 1L), user("u2", "Plan a trip", 2L))
        val snapshot = history.toList()
        val applied = OrbitInstructions.applyTo(history, "Be brief.", 9L)
        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1", "u2"), applied.map { it.id })
        assertEquals(listOf("Hi", "Plan a trip"), applied.drop(1).map { it.content })
        assertEquals(snapshot, history)
    }

    @Test
    fun repeatedEditsKeepExactlyOneSystemMessageWithLatestText() {
        val history = listOf(user("u1", "Hi", 1L))
        val first = OrbitInstructions.applyTo(history, "Answer in French.", 10L)
        val second = OrbitInstructions.applyTo(first, "Answer in Spanish.", 20L)
        val third = OrbitInstructions.applyTo(second, "Answer in German.", 30L)
        assertEquals(1, third.count { it.role == MessageRole.SYSTEM })
        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1"), third.map { it.id })
        assertEquals("Answer in German.", third.first().content)
        assertEquals(30L, third.first().createdAtEpochMs)
    }

    @Test
    fun composedTextAppliedToHistoryBecomesTheSystemContent() {
        val composed = OrbitInstructions.compose(
            PersonalProfile(), "Saved notes:\n- Uses metric", "", "Project: Recipes"
        )
        val applied = OrbitInstructions.applyTo(listOf(user("u1", "Scale this", 3L)), composed, 7L)
        assertEquals(composed, applied.first().content)
        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\nSaved notes:\n- Uses metric\n\nProject: Recipes", applied.first().content)
        assertEquals("u1", applied[1].id)
    }
}
