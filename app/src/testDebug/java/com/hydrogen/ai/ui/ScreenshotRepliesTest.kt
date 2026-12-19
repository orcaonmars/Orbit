package com.hydrogen.ai.ui

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ScreenshotPreset
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ScreenshotRepliesTest {
    @get:Rule val compose = createComposeRule()
    private val photos = (1..3).map { AttachmentManifestItem("id-$it", "receipt.png", "image/png", 10, "") }
    private val receipt = "Photo|Merchant|Date|Total|Currency\n2|Shop|Monday|19.99|CAD\n1|=3+4|?|~7|?"
    private val answer = ChatMessage("reply", "turn", MessageRole.ASSISTANT, receipt, 2)
    private val source = AnswerPhotos("chat", "question", "reply", photos)
    private val uri = Uri.parse("content://export-test/new")
    private val output = ByteArrayOutputStream()

    private class Picker : ActivityResultRegistryOwner {
        var requests = 0
        var file: Any? = null
        var code = 0
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?
            ) {
                assertTrue(contract is ActivityResultContracts.CreateDocument)
                requests++
                file = input
                code = requestCode
            }
        }
        fun finish(uri: Uri?) { activityResultRegistry.dispatchResult(code, uri) }
    }

    private fun installPicker(): Picker {
        val resolver = shadowOf(RuntimeEnvironment.getApplication().contentResolver)
        resolver.registerOutputStream(uri, output)
        resolver.registerInputStreamSupplier(uri) { output.toByteArray().inputStream() }
        return Picker()
    }

    private fun waitFor(text: String): SemanticsNodeInteraction {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNodeWithText(text)
    }

    @OptIn(ExperimentalTestApi::class)
    private fun SemanticsNodeInteraction.enter() {
        performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        performKeyInput { pressKey(Key.Enter) }
    }

    @Test fun realComposerPreparesOnlyTheCurrentDraftAndTheReviewedTableSavesAfterAnExplicitPick() {
        val picker = installPicker()
        val sent = mutableListOf<ChatDispatchRequest>()
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(Conversation("chat", "Receipts", 1L, 1L))
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local")
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    sent += request
                    return ChatDispatchResult.Success(receipt, "local", usedVision = true)
                }
            }
        )
        lateinit var mode: InputModeManager
        try {
            compose.atLargeType {
                mode = LocalInputModeManager.current
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker,
                    LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) { ChatScreen(model) }
            }
            compose.waitForIdle()
            if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
            compose.runOnIdle {
                mode.requestInputMode(InputMode.Keyboard)
                photos.forEach { check(model.addStagedAttachment(it)) }
                val old = model.uiState.value
                model.updateDraft("Keep the dates.")
                model.prepareScreenshotDraft(old, ScreenshotPreset.NOTES)
                assertEquals("Keep the dates.", model.uiState.value.draftText)
            }
            for (choice in listOf(ScreenshotPreset.TIMELINE, ScreenshotPreset.NOTES, ScreenshotPreset.RECEIPTS)) {
                compose.onNodeWithText(choice.label).performScrollTo().assertHeightIsAtLeast(48.dp).enter()
                compose.waitForIdle()
                assertEquals(choice.prompt + "\n\nKeep the dates.", model.uiState.value.draftText)
                assertEquals(photos, model.uiState.value.stagedAttachments)
                assertTrue(sent.isEmpty())
            }
            val receipts = compose.onNodeWithText("Receipts")
            receipts.performScrollTo().enter()
            compose.runOnIdle {
                assertEquals("Keep the dates.", model.uiState.value.draftText)
                assertEquals(photos, model.uiState.value.stagedAttachments)
                assertTrue(sent.isEmpty())
            }
            receipts.performScrollTo().enter()
            compose.onNodeWithContentDescription("Send message").performScrollTo().enter()
            val review = waitFor("Review receipts")
            compose.onNodeWithText("What stands out?").assertDoesNotExist()
            compose.onNodeWithText("What’s hard to read?").assertDoesNotExist()
            review.performScrollTo().enter()
            assertEquals(1, sent.size)
            assertEquals(photos, sent.single().attachments)
            assertTrue(sent.single().messages.last().content.startsWith(ScreenshotPreset.RECEIPTS.prompt))
            compose.onNodeWithText("1 photo isn’t listed. Check the details against the original photos.").assertExists()
            compose.onNode(hasText("Merchant") and hasAnySibling(hasText("Shop")), useUnmergedTree = true)
                .performScrollTo().assertTextFits()
            compose.onNodeWithText("Shop", useUnmergedTree = true).performScrollTo().assertTextFits()
            // The dialog owns a separate input-mode manager from the chat window.
            compose.runOnIdle { ShadowDialog.getLatestDialog().window!!.decorView.requestFocusFromTouch() }
            compose.onNodeWithText("Photo 2").performScrollTo().enter()
            compose.onNodeWithText("Photo 2 of 3").assertIsDisplayed().assertTextFits()
            compose.onNodeWithContentDescription("Close preview").performClick()
            assertEquals(0, picker.requests)
            val save = compose.onNodeWithText("Save CSV").assertIsDisplayed()
            save.performClick()
            compose.runOnIdle { picker.finish(null) }
            assertEquals(0, output.size())
            save.enter()
            compose.runOnIdle {
                assertEquals(2, picker.requests)
                assertEquals("orbit-receipts.csv", picker.file)
                picker.finish(uri)
            }
            waitFor("File saved.").assertIsDisplayed()
            assertEquals("\"Photo\",\"Merchant\",\"Date\",\"Total\",\"Currency\"\r\n" +
                "\"2\",\"Shop\",\"Monday\",\"19.99\",\"CAD\"\r\n" +
                "\"1\",\"'=3+4\",\"Not visible\",\"Not visible\",\"Not visible\"\r\n", output.toString("UTF-8"))
            compose.onNodeWithContentDescription("Close results").performClick()
            review.assertIsFocused()
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test fun longTimelineRendersOnlyVisibleRowsAndCanReachTheLastSourceAtLargeType() {
        val batch = (1..200).map { photos[0].copy(id = "p$it") }
        val timeline = "Photo|Time|Speaker|Message\n" + (1..200).joinToString("\n") {
            "$it|09:45|Team $it|Message $it of the timeline"
        }
        compose.atLargeType {
            ScreenshotReply(ScreenshotPreset.TIMELINE, answer.copy(content = timeline),
                source.copy(photos = batch), filtered = false, canSave = false)
        }
        waitFor("Review chat timeline").performClick()
        compose.onNodeWithText("09:45, Team 1").performScrollTo().assertTextFits()
        compose.onNodeWithText("Message 1 of the timeline").performScrollTo().assertTextFits()
        compose.onNodeWithText("Message 200 of the timeline").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(200)
        compose.onNodeWithText("Message 200 of the timeline").performScrollTo().assertTextFits()
        compose.onNodeWithText("Photo 200").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Photo 200 of 200").assertIsDisplayed()
    }

    @Test fun partialTruncatedAndFilteredRepliesCannotBecomeFilesOrOpenProposals() {
        val current = mutableStateOf(answer.copy(status = MessageStatus.STREAMING))
        val hidden = mutableStateOf(false)
        compose.atLargeType {
            ScreenshotReply(ScreenshotPreset.RECEIPTS, current.value, source, filtered = hidden.value, canSave = true)
        }
        for (status in listOf(MessageStatus.STREAMING, MessageStatus.CANCELLED, MessageStatus.FAILED)) {
            compose.runOnIdle { current.value = answer.copy(status = status) }
            compose.onNodeWithText(receipt).assertExists()
            compose.onNodeWithText("Review receipts").assertDoesNotExist()
        }
        for (meta in listOf(GeminiTurnMetadata(isTruncated = true), GeminiTurnMetadata(finishReason = "content_filter"))) {
            compose.runOnIdle { current.value = answer.copy(turnMetadata = meta) }
            compose.onNodeWithText("This reply didn’t form", substring = true).assertExists()
            compose.onNodeWithText("Review receipts").assertDoesNotExist()
        }
        compose.runOnIdle { current.value = answer.copy(turnMetadata = GeminiTurnMetadata(finishReason = "STOP")); hidden.value = true }
        compose.onNodeWithText("Review receipts").assertDoesNotExist()
        compose.runOnIdle { hidden.value = false }
        waitFor("Review receipts").performClick()
        compose.onNodeWithText("Save CSV").assertIsDisplayed()
    }

    @Test fun tableWithAnOtherwiseValidPcRequestStaysPlainAndCannotOfferAnAction() {
        val question = ChatMessage("question", "turn", MessageRole.USER, ScreenshotPreset.RECEIPTS.prompt, 1, attachments = photos)
        val content = receipt + "\n\n```orbit-pc\naction: preview\npath: C:\\Shared\\table.txt\nreason: Read the table.\n```"
        check(AskPcProposals.parse(content) != null)
        assertEquals(receipt, AskPcProposals.displayText(content))
        val chat = Conversation("chat", "Receipts", 1, 2, messages = listOf(question, answer.copy(content = content)))
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                ChatBodyContent(
                    modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(),
                    state = ChatUiState(isLoading = false, conversations = listOf(chat),
                        activeConversationId = chat.id, readiness = ProviderReadiness(configured = true)),
                    onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {},
                    onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                    onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> },
                    onAskPcAction = { _, _ -> error("No proposal should be active") }
                )
            }
        }
        compose.onNodeWithText("This reply didn’t form", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(receipt).assertExists()
        compose.onNodeWithText("Review receipts").assertDoesNotExist()
        compose.onNodeWithText("Orbit suggests asking your PC").assertDoesNotExist()
        compose.onNodeWithText("Read the table.", substring = true).assertDoesNotExist()
    }

    @Test fun privateChatsPermitReviewButNeverExportAndStalePicksCannotSaveAnotherReply() {
        val picker = installPicker()
        val current = mutableStateOf(source)
        val allowed = mutableStateOf(false)
        val notes = mutableStateOf(answer.copy(content = "Photo|Heading|Paragraph\n1|Draft|Hello"))
        compose.atLargeType {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                ScreenshotReply(ScreenshotPreset.NOTES, notes.value, current.value, filtered = false, canSave = allowed.value)
            }
        }
        waitFor("Review notes").performClick()
        compose.onNodeWithText("Save text").assertDoesNotExist()
        compose.runOnIdle { allowed.value = true }
        compose.onNodeWithText("Save text").performClick()
        compose.runOnIdle {
            assertEquals("orbit-notes.txt", picker.file)
            current.value = source.copy(chatId = "other")
        }
        compose.onNodeWithContentDescription("Close results").assertDoesNotExist()
        compose.runOnIdle { picker.finish(uri) }
        waitFor("Review notes").performClick()
        assertEquals(0, output.size())
        compose.onNodeWithText("Save text").performClick()
        compose.runOnIdle { notes.value = notes.value.copy(content = "Photo|Heading|Paragraph\n1|Draft|Revised") }
        compose.onNodeWithContentDescription("Close results").assertDoesNotExist()
        compose.runOnIdle { picker.finish(uri) }
        waitFor("Review notes").performClick()
        assertEquals(0, output.size())
        compose.onNodeWithText("Save text").performClick()
        compose.runOnIdle { picker.finish(uri) }
        waitFor("File saved.").assertIsDisplayed()
        assertEquals("Draft (Photo 1)\nRevised", output.toString("UTF-8"))
        compose.onNodeWithText("Save text").performClick()
        compose.runOnIdle { picker.finish(uri) }
        waitFor("Couldn’t verify the file. Try another location.").assertIsDisplayed()
        assertEquals("Draft (Photo 1)\nRevised", output.toString("UTF-8"))
    }
}
