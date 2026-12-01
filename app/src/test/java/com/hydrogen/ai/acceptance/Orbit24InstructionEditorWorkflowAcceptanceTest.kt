package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.PresetGroup
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderPresets
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit24InstructionEditorWorkflowAcceptanceTest {

    // Blank chat instructions in the form already proven to drop out of compose (see blankPartsAreSkipped).
    private val noChat = "  "

    private fun user(id: String, at: Long) =
        ChatMessage(id = id, correlationId = "c-$id", role = MessageRole.USER, content = "msg $id", createdAtEpochMs = at)

    private fun staleSystem(at: Long) = ChatMessage(
        id = SystemPromptPolicy.MESSAGE_ID,
        correlationId = SystemPromptPolicy.MESSAGE_ID,
        role = MessageRole.SYSTEM,
        content = "stale",
        createdAtEpochMs = at
    )

    @Test
    fun hostedPresetNoteInProjectComposesDirectlyAfterDefaultStyle() {
        val preset = ProviderPresets.hostedPresetFor("https://api.groq.com/openai/v1")
        assertEquals(ProviderPreset.GROQ, preset)
        val note = "Project: release notes\nProvider: ${preset!!.title} (${preset.hostLabel})"
        assertEquals("Provider: Groq (api.groq.com)", note.lines().last())

        val text = OrbitInstructions.compose(PersonalProfile(), null, noChat, "\n  $note  \n")

        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\n" + note, text)
    }

    @Test
    fun normalizedEndpointInMemoryStaysVerbatimAndProjectFollowsIt() {
        val endpoint = ProviderPresets.normalizeBaseUrl(" https://api.example.com/v1/chat/completions ")
        assertEquals("https://api.example.com", endpoint)
        val memory = "Saved notes:\n- Default endpoint is $endpoint"
        val project = "Project: docs site"

        val text = OrbitInstructions.compose(PersonalProfile(), "  $memory\n", noChat, project)

        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\n" + memory + "\n\n" + project, text)
    }

    @Test
    fun pcGroupTitlesListedInMemoryAddOnlyOneParagraphBreak() {
        val titles = ProviderPresets.inGroup(PresetGroup.PC).map { it.title }
        assertEquals(listOf("LM Studio", "Ollama", "Self-hosted relay"), titles)
        val memory = "Local servers:\n" + titles.joinToString("\n") { "- $it" } + "\n\n"

        val text = OrbitInstructions.compose(PersonalProfile(), memory, noChat)

        assertEquals(
            OrbitInstructions.DEFAULT_STYLE + "\n\nLocal servers:\n- LM Studio\n- Ollama\n- Self-hosted relay",
            text
        )
        assertEquals(2, text.split("\n\n").size)
    }

    @Test
    fun openRouterFreeModelListInMemoryComposesAsOneBlock() {
        val models = ProviderPresets.openRouterModels(
            listOf("vendor/a:free", "vendor/b", "openrouter/free"),
            freeOnly = true
        )
        assertEquals(listOf("openrouter/free", "vendor/a:free"), models)
        val memory = "Free models:\n" + models.joinToString("\n") { "- $it" }

        val text = OrbitInstructions.compose(PersonalProfile(), memory, noChat, "   ")

        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\n" + memory, text)
        assertFalse(text.contains("vendor/b"))
    }

    @Test
    fun personalMemoryProjectAndChatKeepGeneralToSpecificOrderWithProviderNotes() {
        val text = OrbitInstructions.compose(
            PersonalProfile(name = "Sam"),
            memoryBlock = "Saved notes:\n- Prefers ${ProviderPreset.MISTRAL.title}",
            chatInstructions = "Answer in French.",
            projectBlock = "Project: ${ProviderPreset.ANTHROPIC.title} migration"
        )

        val style = text.indexOf(OrbitInstructions.DEFAULT_STYLE)
        val personal = text.indexOf("Their name is Sam.")
        val memory = text.indexOf("Prefers Mistral")
        val project = text.indexOf("Anthropic migration")
        val chat = text.indexOf("Answer in French.")
        assertEquals(0, style)
        assertTrue(personal > style)
        assertTrue(memory > personal)
        assertTrue(project > memory)
        assertTrue(chat > project)
    }

    @Test
    fun switchingProjectProviderNoteReplacesTheSingleSystemMessage() {
        val history = listOf(user("u1", 2L), user("u2", 3L))
        val groqText = OrbitInstructions.compose(PersonalProfile(), null, noChat, "Project: uses ${ProviderPreset.GROQ.title}")
        val mistralText = OrbitInstructions.compose(PersonalProfile(), null, noChat, "Project: uses ${ProviderPreset.MISTRAL.title}")

        val first = OrbitInstructions.applyTo(history, groqText, 10L)
        val second = OrbitInstructions.applyTo(first, mistralText, 20L)

        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1", "u2"), second.map { it.id })
        assertEquals(1, second.count { it.role == MessageRole.SYSTEM })
        assertEquals(mistralText, second.first().content)
        assertEquals(20L, second.first().createdAtEpochMs)
        assertFalse(second.first().content.contains("Groq"))
        assertEquals(history, second.drop(1))
    }

    @Test
    fun droppingAllNotesReappliesExactDefaultStyleAsSystemContent() {
        val withNote = OrbitInstructions.applyTo(
            listOf(user("u1", 2L)),
            OrbitInstructions.compose(PersonalProfile(), "Saved notes:\n- Uses Ollama", noChat, "Project: local"),
            10L
        )

        val cleared = OrbitInstructions.compose(PersonalProfile(), null, noChat, "   ")
        assertEquals(OrbitInstructions.DEFAULT_STYLE, cleared)
        val applied = OrbitInstructions.applyTo(withNote, cleared, 30L)

        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1"), applied.map { it.id })
        val system = applied.first()
        assertEquals(OrbitInstructions.DEFAULT_STYLE, system.content)
        assertEquals(MessageRole.SYSTEM, system.role)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, system.correlationId)
        assertEquals(30L, system.createdAtEpochMs)
    }

    @Test
    fun featuredHostedSummaryInProjectSurvivesApplyVerbatimOverStaleTrailingSystem() {
        val summary = ProviderPresets.FEATURED_HOSTED.joinToString(", ") { it.title }
        assertEquals("Google Gemini, Anthropic, OpenAI, OpenRouter, Clean APIs, Groq, Mistral", summary)
        val project = "Project: compare services\nServices: $summary"
        val text = OrbitInstructions.compose(PersonalProfile(), null, noChat, project)

        val applied = OrbitInstructions.applyTo(listOf(user("u1", 2L), staleSystem(1L)), text, 40L)

        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1"), applied.map { it.id })
        val system = applied.first()
        assertNotNull(system)
        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\n" + project, system.content)
        assertTrue(system.content.endsWith("Services: $summary"))
    }
}
