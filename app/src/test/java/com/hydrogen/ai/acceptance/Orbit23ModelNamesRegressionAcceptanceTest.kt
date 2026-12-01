package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ModelDisplayName
import com.hydrogen.ai.model.OrbitInstructions
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class Orbit23ModelNamesRegressionAcceptanceTest {

    @Test
    fun windowsDrivePathsShowOnlyTheModelSegmentOnEverySurface() {
        for (id in listOf("C:\\models\\gemma-3-4b-it", "C:\\models\\gemma-3-4b-it\\")) {
            assertEquals("gemma-3-4b-it", ModelDisplayName.of(id))
            assertEquals("Gemma 3 4B", ModelDisplayName.friendly(id))
            assertEquals("Gemma 3 4B", ModelDisplayName.short(id))
        }
        assertEquals(ModelDisplayName.short("gemma-3-4b-it"), ModelDisplayName.short("C:\\models\\gemma-3-4b-it"))
    }

    @Test
    fun mixedSeparatorPathsResolveToTheSameLastSegmentInEitherOrder() {
        for (id in listOf("D:/llm\\qwen2.5:7b-instruct-q4_K_M", "D:\\llm/qwen2.5:7b-instruct-q4_K_M")) {
            assertEquals("qwen2.5:7b-instruct-q4_K_M", ModelDisplayName.of(id))
            assertEquals("Qwen2.5 7B", ModelDisplayName.friendly(id))
            assertEquals("Qwen2.5 7B", ModelDisplayName.short(id))
        }
    }

    @Test
    fun latestTagIsDroppedAfterAWindowsPath() {
        for (id in listOf("C:\\ollama\\llama3.2:latest", "C:\\ollama\\llama3.2:LATEST")) {
            assertEquals("llama3.2", ModelDisplayName.of(id))
            assertEquals("Llama3.2", ModelDisplayName.friendly(id))
            assertEquals("Llama3.2", ModelDisplayName.short(id))
        }
    }

    @Test
    fun backslashOnlyIdsShowThePlaceholderOnEverySurface() {
        for (id in listOf("\\", " \\ \\ ")) {
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.of(id))
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.friendly(id))
            assertEquals(ModelDisplayName.PLACEHOLDER, ModelDisplayName.short(id))
        }
    }

    @Test
    fun datedIdBehindAWindowsPathGivesTheSameChipAsTheBareId() {
        val windowsId = "C:\\cache\\claude-3-5-sonnet-20241022"
        assertEquals("claude-3-5-sonnet-20241022", ModelDisplayName.of(windowsId))
        assertEquals("Claude 3.5 Sonnet", ModelDisplayName.friendly(windowsId))
        assertEquals("3.5 Sonnet", ModelDisplayName.short(windowsId))
    }

    @Test
    fun windowsAndPosixPathsOfOneModelProduceTheSameSystemMessage() {
        val history = listOf(
            ChatMessage(id = "u1", correlationId = "c1", role = MessageRole.USER, content = "Hi", createdAtEpochMs = 2L)
        )
        fun systemFor(id: String): List<ChatMessage> {
            val text = OrbitInstructions.compose(
                PersonalProfile(),
                memoryBlock = null,
                chatInstructions = "  ",
                projectBlock = "Model: ${ModelDisplayName.friendly(id)}"
            )
            return OrbitInstructions.applyTo(history, text, 5L)
        }

        val posix = systemFor("local-private/gemini-2.5-flash")
        val windows = systemFor("C:\\cache\\gemini-2.5-flash")

        assertEquals(OrbitInstructions.DEFAULT_STYLE + "\n\nModel: Gemini 2.5 Flash", windows.first().content)
        assertEquals(posix.first().content, windows.first().content)
        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1"), windows.map { it.id })
        assertEquals(ModelDisplayName.of("local-private/gemini-2.5-flash"), ModelDisplayName.of("C:\\cache\\gemini-2.5-flash"))
    }

    @Test
    fun twoWordNamesKeepTheirFamilyInTheChipEvenAfterADateSuffix() {
        assertEquals("Gemini Flash", ModelDisplayName.friendly("gemini-flash"))
        assertEquals("Gemini Flash", ModelDisplayName.short("gemini-flash"))
        assertEquals("Claude Haiku", ModelDisplayName.friendly("claude-haiku-20240307"))
        assertEquals("Claude Haiku", ModelDisplayName.short("claude-haiku-20240307"))
    }

    @Test
    fun threeWordNamesWithoutNumbersDropTheFamilyInTheChip() {
        assertEquals("Gemini Pro Vision", ModelDisplayName.friendly("gemini-pro-vision"))
        assertEquals("Pro Vision", ModelDisplayName.short("gemini-pro-vision"))
    }

    @Test
    fun integerLedRemainderKeepsTheFamilyWhileADottedVersionDropsIt() {
        assertEquals("Llama 3 8B Vision", ModelDisplayName.friendly("llama-3-8b-vision"))
        assertEquals("Llama 3 8B Vision", ModelDisplayName.short("llama-3-8b-vision"))
        assertEquals("Llama 3.2 Vision", ModelDisplayName.friendly("llama-3.2-vision"))
        assertEquals("3.2 Vision", ModelDisplayName.short("llama-3.2-vision"))
        assertEquals("3.2 Vision", ModelDisplayName.short("llama-3-2-vision"))
    }

    @Test
    fun noiseInsideTheIdKeepsTheMeaningfulTailOnLabelsButNotThePicker() {
        val id = "models/gemini-2.5-flash-preview-tts"
        assertEquals("gemini-2.5-flash-preview-tts", ModelDisplayName.of(id))
        assertEquals("Gemini 2.5 Flash TTS", ModelDisplayName.friendly(id))
        assertEquals("2.5 Flash TTS", ModelDisplayName.short(id))
    }

    @Test
    fun ofShowsALocalModelFileNameVerbatimIncludingItsExtension() {
        assertEquals(
            "Llama-3.1-8B-Instruct-Q8_0.gguf",
            ModelDisplayName.of("C:\\models\\Llama-3.1-8B-Instruct-Q8_0.gguf")
        )
    }
}
