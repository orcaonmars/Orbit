package com.hydrogen.ai.ui

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.foundation.layout.size
import com.hydrogen.ai.model.SavedPrompt
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.VoiceConversation
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.voice.VoiceChatScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ChatLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    @Test fun attachmentChoicesStackAndGiveEverySourceATarget() {
        val selected = mutableListOf<String>()
        compose.atLargeType {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.xl)) {
                AttachChoices({ selected.add("Camera") }, { selected.add("Photos") }, { selected.add("Files") })
            }
        }
        val labels = listOf("Camera", "Photos", "Files")
        labels.forEach {
            compose.onNodeWithText(it, useUnmergedTree = true).assertTextFits()
            compose.onNodeWithText(it).performScrollTo().assertHeightIsAtLeast(48.dp)
                .assertHasClickAction().performClick()
        }
        compose.runOnIdle { assertEquals(labels, selected) }
    }

    @Test fun sendAndStopRemainReachableOnAShortWindow() {
        val sending = mutableStateOf(false)
        val events = mutableListOf<String>()
        val requester = FocusRequester()
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    ComposerBar(
                        maxImagesPerRequest = 4, draftText = "A long message that runs across several lines. ".repeat(10),
                        stagedAttachments = emptyList(), isSending = sending.value, importingPhotos = false, onDraftChange = {},
                        onPickImages = {}, onTakePhoto = null, onPickFile = {}, voiceAvailable = true,
                        onVoiceInput = {}, composerFocus = requester, onRemoveAttachment = {}, onClearAttachments = {},
                        onSend = { events.add("send"); sending.value = true }, onCancelSend = { events.add("stop") }
                    )
                }
            }
        }
        for ((action, order) in listOf("Send message" to null, "Stop reply" to -1f)) {
            val button = compose.onNodeWithContentDescription(action).assertIsDisplayed().assertHasClickAction()
            val node = button.fetchSemanticsNode()
            // Stop comes first in the composer; the group keeps it from jumping ahead of the rest of the screen.
            assertEquals(action, order, node.config.getOrNull(SemanticsProperties.TraversalIndex))
            assertEquals(true, generateSequence(node.parent) { it.parent }
                .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.IsTraversalGroup) })
            button.performClick()
        }
        compose.runOnIdle { assertEquals(listOf("send", "stop"), events) }
    }

    @Test fun longVoiceCaptionsScrollWhileMuteAndEndStayVisible() {
        val caption = "Read the long note in this conversation. ".repeat(14)
        val events = mutableListOf<String>()
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                VoiceChatScreen(
                    phase = VoiceConversation.Phase.SPEAKING, listening = false, level = 0f, muted = false,
                    caption = caption, note = "Your microphone stays on until you end the conversation.",
                    onOrbTap = {}, onToggleMute = { events.add("mute") }, onEnd = { events.add("end") }
                )
            }
        }
        compose.onNodeWithText(caption, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
        listOf("Mute mic", "End voice chat").forEach {
            compose.onNodeWithContentDescription(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
                .assertIsEnabled().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("mute", "end"), events) }
    }

    @Test fun savedPromptsDistinguishLoadingFailureAndEmptyBeforeShowingRows() {
        val prompt = SavedPrompt("prompt", "Prepare for a conversation with a project partner",
            "Help me identify two useful questions before my next meeting.")
        val ready = mutableStateOf(false)
        val busy = mutableStateOf(true)
        val error = mutableStateOf<String?>(null)
        val prompts = mutableStateOf(emptyList<SavedPrompt>())
        var retries = 0
        var inserted: SavedPrompt? = null
        compose.atLargeType {
            PromptLibraryDialog(
                prompts = prompts.value, canSaveDraft = false, ready = ready.value,
                busy = busy.value, error = error.value,
                onInsert = { inserted = it }, onSaveDraft = {}, onDelete = {}, onDismiss = {},
                onReload = { retries++ }
            )
        }
        val empty = "No saved prompts yet. Save a message or add a template below."
        compose.onNodeWithText("Loading prompts…").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(empty).assertDoesNotExist()
        compose.runOnIdle { busy.value = false; error.value = "Couldn’t open your saved prompts." }
        compose.onNodeWithText(empty).assertDoesNotExist()
        compose.onNodeWithText("Retry loading").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, retries); ready.value = true; error.value = null }
        compose.onNodeWithText(empty).performScrollTo().assertIsDisplayed().assertTextFits()
        compose.runOnIdle { prompts.value = listOf(prompt) }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(prompt.title))
        compose.onNodeWithText(prompt.title, useUnmergedTree = true).performScrollTo()
            .assertIsDisplayed().assertTextFits()
        compose.onNodeWithText(prompt.title).assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(prompt, inserted) }
    }

    @Test fun firstConnectionChoicesFitAndRouteToTheirOwnDestinations() {
        val events = mutableListOf<String>()
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                EmptyChatPlaceholder(
                    configured = false, onOpenSettings = { events.add("settings") },
                    onSetupProvider = { events.add(it.name) }, onOpenDesktop = { events.add("desktop") },
                    onUsePrompt = {}
                )
            }
        }
        compose.onNodeWithText("Welcome to Pagoda").assertTextFits()
        for (title in listOf("Get a free Gemini key", "More providers", "OpenRouter free models", "A model on your PC")) {
            compose.onNodeWithText(title, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
            compose.onNodeWithText(title).performScrollTo().assertHeightIsAtLeast(48.dp)
                .assertHasClickAction().performClick()
            when (title) {
                "OpenRouter free models" -> compose.onNodeWithText("Paste a key instead").performScrollTo().performClick()
                "A model on your PC" -> compose.onNodeWithText("Pagoda Desktop").performScrollTo().performClick()
            }
        }
        compose.runOnIdle { assertEquals(listOf("GOOGLE_GEMINI", "settings", "OPENROUTER", "desktop"), events) }
    }

    @Test fun unavailableAttachmentsHaveADistinctSpokenLabel() {
        val name = "reference photo.jpg"
        val unavailable = "Preview unavailable for $name"
        compose.atLargeType {
            AttachmentThumbnail("", name, 64, Modifier.size(OrbitTheme.space.row))
        }
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodesWithContentDescription(unavailable).fetchSemanticsNodes().size == 1
        }
        compose.onNodeWithContentDescription(unavailable).assertIsDisplayed()
        compose.onNodeWithContentDescription("Loading preview for $name").assertDoesNotExist()
    }

    @Test fun unfinishedSelectionBlocksSendingOnAShortScreenUntilAllPhotosAreReady() {
        val importing = mutableStateOf(true)
        val requester = FocusRequester()
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    ComposerBar(
                        maxImagesPerRequest = 4, draftText = "Sort these", stagedAttachments = emptyList(),
                        isSending = false, importingPhotos = importing.value, onDraftChange = {},
                        onPickImages = {}, onTakePhoto = null, onPickFile = {}, voiceAvailable = false,
                        onVoiceInput = {}, composerFocus = requester, onRemoveAttachment = {}, onClearAttachments = {},
                        onSend = {}, onCancelSend = {}
                    )
                }
            }
        }
        compose.onNodeWithText("Adding photos…").assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Clear all").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription("Send message").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { importing.value = false }
        compose.onNodeWithText("Adding photos…").assertDoesNotExist()
        compose.onNodeWithContentDescription("Send message").assertIsEnabled()
    }
}
