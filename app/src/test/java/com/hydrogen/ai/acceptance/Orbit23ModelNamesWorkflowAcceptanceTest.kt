package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit23ModelNamesWorkflowAcceptanceTest {

    private fun promptWithProjectModel(label: String): String =
        OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = null,
            chatInstructions = "  ",
            projectBlock = "Project model: $label"
        )

    @Test
    fun friendlyLabelInProjectBlockIsTheLastPartOfTheSystemPrompt() {
        val label = ModelDisplayName.friendly("claude-3-5-sonnet-20241022")
        assertEquals("Claude 3.5 Sonnet", label)

        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = null,
            chatInstructions = "  ",
            projectBlock = "  Project model: $label \n"
        )

        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\nProject model: Claude 3.5 Sonnet", text)
        assertFalse(text.contains("20241022"))
    }

    @Test
    fun personalMemoryAndProjectModelLabelsKeepTheirOrder() {
        val lastUsed = ModelDisplayName.friendly("gpt-4o-mini-2024-07-18")
        val projectChip = ModelDisplayName.short("claude-sonnet-4-5")
        assertEquals("GPT-4o Mini", lastUsed)
        assertEquals("Sonnet 4.5", projectChip)

        val text = OrbitInstructions.compose(
            PersonalProfile(name = "Sam"),
            memoryBlock = "Last used model: $lastUsed",
            chatInstructions = "  ",
            projectBlock = "Project model: $projectChip"
        )

        val personal = text.indexOf("Their name is Sam.")
        val memory = text.indexOf("Last used model: GPT-4o Mini")
        val project = text.indexOf("Project model: Sonnet 4.5")
        assertTrue(text.startsWith(OrbitInstructions.DEFAULT_STYLE))
        assertTrue(personal in 0 until memory)
        assertTrue(memory < project)
        assertTrue(text.endsWith("Project model: Sonnet 4.5"))
    }

    @Test
    fun switchingModelsReplacesTheSystemMessageWithoutTouchingHistory() {
        val firstLabel = ModelDisplayName.friendly("models/gemini-2.5-flash")
        val secondLabel = ModelDisplayName.friendly("llama-3.1-405b")
        assertEquals("Gemini 2.5 Flash", firstLabel)
        assertEquals("Llama 3.1 405B", secondLabel)

        val u1 = ChatMessage(id = "u1", correlationId = "c1", role = MessageRole.USER, content = "Is Gemini 2.5 Flash fast?", createdAtEpochMs = 1L)
        val afterFirst = OrbitInstructions.applyTo(listOf(u1), promptWithProjectModel(firstLabel), 10L)
        val u2 = ChatMessage(id = "u2", correlationId = "c2", role = MessageRole.USER, content = "Switch models", createdAtEpochMs = 11L)

        val afterSwitch = OrbitInstructions.applyTo(afterFirst + u2, promptWithProjectModel(secondLabel), 20L)

        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1", "u2"), afterSwitch.map { it.id })
        assertEquals(1, afterSwitch.count { it.role == MessageRole.SYSTEM })
        val system = afterSwitch.first()
        assertTrue(system.content.endsWith("Project model: Llama 3.1 405B"))
        assertFalse(system.content.contains(firstLabel))
        assertEquals(20L, system.createdAtEpochMs)
        assertEquals("Is Gemini 2.5 Flash fast?", afterSwitch[1].content)
    }

    @Test
    fun latestTagVariantsProduceTheSameSystemMessage() {
        val ids = listOf("llama3.2", "llama3.2:latest", "llama3.2:LATEST", "ollama/llama3.2:Latest")
        val prompts = ids.map { id ->
            assertEquals("llama3.2", ModelDisplayName.of(id))
            assertEquals("Llama3.2", ModelDisplayName.short(id))
            OrbitInstructions.applyTo(emptyList(), promptWithProjectModel(ModelDisplayName.friendly(id)), 7L)
                .single()
        }

        prompts.forEach { message ->
            assertEquals(SystemPromptPolicy.MESSAGE_ID, message.id)
            assertEquals(prompts.first().content, message.content)
        }
        assertTrue(prompts.first().content.endsWith("Project model: Llama3.2"))
    }

    @Test
    fun quantAndRuntimeBuildsOfOneModelShareThePromptLabelButNotThePickerId() {
        val q4 = "qwen2.5:7b-instruct-q4_K_M"
        val q8 = "qwen2.5:7b-instruct-q8_0"
        assertNotEquals(ModelDisplayName.of(q4), ModelDisplayName.of(q8))
        assertEquals(promptWithProjectModel(ModelDisplayName.friendly(q4)), promptWithProjectModel(ModelDisplayName.friendly(q8)))
        assertTrue(promptWithProjectModel(ModelDisplayName.friendly(q8)).endsWith("Project model: Qwen2.5 7B"))

        val mlx = "mlx-community/Mistral-7B-Instruct-v0.3-4bit"
        val gguf = "TheBloke/Mistral-7B-Instruct-v0.3-GGUF"
        assertEquals("Mistral-7B-Instruct-v0.3-4bit", ModelDisplayName.of(mlx))
        assertEquals("Mistral-7B-Instruct-v0.3-GGUF", ModelDisplayName.of(gguf))
        assertEquals("Mistral 7B V0.3", ModelDisplayName.friendly(mlx))
        assertEquals(ModelDisplayName.friendly(mlx), ModelDisplayName.friendly(gguf))
        assertEquals("Mistral 7B V0.3", ModelDisplayName.short(mlx))
        assertEquals(promptWithProjectModel(ModelDisplayName.short(mlx)), promptWithProjectModel(ModelDisplayName.short(gguf)))
    }

    @Test
    fun pickerIdKeepsGoogleRevisionWhilePromptLabelDropsIt() {
        val id = "models/gemini-1.0-pro-001"
        val pickerId = ModelDisplayName.of(id)
        val label = ModelDisplayName.friendly(id)
        assertEquals("gemini-1.0-pro-001", pickerId)
        assertEquals("Gemini 1.0 Pro", label)
        assertEquals("1.0 Pro", ModelDisplayName.short(id))

        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = "Picked id: $pickerId",
            chatInstructions = "  ",
            projectBlock = "Project model: $label"
        )

        assertTrue(text.contains("Picked id: gemini-1.0-pro-001"))
        assertTrue(text.endsWith("Project model: Gemini 1.0 Pro"))
        assertTrue(text.indexOf("Picked id:") < text.indexOf("Project model:"))
    }

    @Test
    fun monthDaySuffixIsDroppedFromLabelsUsedInThePrompt() {
        val id = "gemini-2.0-flash-exp-12-06"
        assertEquals(id, ModelDisplayName.of(id))
        assertEquals("Gemini 2.0 Flash Exp", ModelDisplayName.friendly(id))
        assertEquals("2.0 Flash Exp", ModelDisplayName.short(id))

        val message = OrbitInstructions.applyTo(emptyList(), promptWithProjectModel(ModelDisplayName.friendly(id)), 3L).single()

        assertEquals(MessageRole.SYSTEM, message.role)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, message.correlationId)
        assertTrue(message.content.endsWith("Project model: Gemini 2.0 Flash Exp"))
        assertFalse(message.content.contains("12-06"))
    }

    @Test
    fun cappedLabelSurvivesBlockTrimmingIntact() {
        val label = ModelDisplayName.friendly("x".repeat(500))
        assertEquals(ModelDisplayName.MAX_CHARS, label.length)
        assertTrue(label.endsWith("…"))

        val text = OrbitInstructions.compose(
            PersonalProfile(),
            memoryBlock = null,
            chatInstructions = "  ",
            projectBlock = "   $label   "
        )

        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\n" + label, text)
    }
}
