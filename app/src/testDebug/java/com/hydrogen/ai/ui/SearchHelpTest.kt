package com.hydrogen.ai.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.hydrogen.ai.model.MemoryItem
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnection
import com.hydrogen.ai.model.SavedPrompt
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h568dp-mdpi")
class SearchHelpTest {
    @get:Rule val compose = createNamedComposeRule()

    @Test fun models() {
        compose.atLargeType {
            val models = (1..6).map {
                SavedConnection(ProviderPreset.OPENAI.route, ProviderPreset.OPENAI.defaultBaseUrl, "museum-$it", needsKey = true)
            }
            ConnectionSwitcherSheet(
                RelayConfig(baseUrl = models[0].baseUrl, modelId = models[0].modelId), models, false, null,
                {}, {}, {}, { _, _ -> }, { _, _ -> }, {}, {}, {}, {}, {}
            )
        }
        compose.onNodeWithContentDescription("Search models").performScrollTo().performTextInput("sunrise")
        val hint = compose.onNodeWithText("No models found. Try a model or provider name.")
        hint.performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear model search").performScrollTo().performClick()
        hint.assertDoesNotExist()
    }

    @Test fun memory() {
        compose.atLargeType {
            val notes = listOf(MemoryItem("1", "I cook for two.", 1), MemoryItem("2", "Use metric units.", 2))
            MemorySheet(notes, true, {}, { true }, { _, _ -> true }, {}, { _, _ -> }, {}, {})
        }
        compose.onNodeWithContentDescription("Search memory").performScrollTo().performTextInput("sunrise")
        val hint = compose.onNodeWithText("No notes found. Try a word from the note.")
        hint.performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear memory search").performScrollTo().performClick()
        hint.assertDoesNotExist()
    }

    @Test fun prompts() {
        compose.atLargeType {
            PromptLibraryDialog(
                listOf(SavedPrompt("1", "Summarize", "Summarize these notes.")), false,
                onInsert = {}, onSaveDraft = {}, onDelete = {}, onDismiss = {}
            )
        }
        compose.onNodeWithContentDescription("Search prompts").performScrollTo().performTextInput("sunrise")
        val hint = compose.onNodeWithText("No prompts found. Try a title or a word from the prompt.")
        hint.performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear prompt search").performScrollTo().performClick()
        hint.assertDoesNotExist()
    }
}
