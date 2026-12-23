package com.hydrogen.ai.ui.voice

import android.Manifest
import android.os.Bundle
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.ChatScreen
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSpeechRecognizer
import org.robolectric.shadows.ShadowTextToSpeech
import java.util.Locale

/** Real composer → mode chooser → recording → same-chat send. No device, audio or network. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ManualVoiceLayoutTest {
    @get:Rule val compose = createNamedComposeRule()
    private val host = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }
    private val sent = mutableListOf<String>()
    private lateinit var vm: ChatViewModel
    private lateinit var inputMode: InputModeManager
    private val engine get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    private fun words(value: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(value))
    }
    private fun button(name: String) = compose.onNodeWithContentDescription(name)
    private fun hold() = compose.onNodeWithText("Hold to talk")

    /** Voice chat lives in the + menu. The mic in the composer only dictates. */
    private fun openVoiceChat() {
        button(MENU).assertIsDisplayed().performClick()
        compose.onNodeWithText("Voice chat").performScrollTo().performClick()
    }

    @Before fun open() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        vm = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(Conversation("chat", "Chat", 1L, 1L))
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local")
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("No service")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    sent += request.messages.last().content
                    return ChatDispatchResult.Success(assistantText = "Reply", modelId = "local", wasStreamed = false)
                }
            }
        )
        compose.atLargeType {
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(
                LocalLifecycleOwner provides host,
                LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)
            ) { ChatScreen(vm) }
        }
        openVoiceChat()
        compose.onNodeWithText("Hands-free", useUnmergedTree = true).performScrollTo().assertTextFits()
        compose.onNodeWithText("Push to talk", useUnmergedTree = true).performScrollTo().assertTextFits()
    }

    @After fun close() {
        host.lifecycle.currentState = Lifecycle.State.DESTROYED
        vm.viewModelScope.cancel()
    }

    private fun chooseManual() {
        compose.onNodeWithText("Push to talk").performClick()
        hold().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Hold to talk", useUnmergedTree = true).assertTextFits()
        assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    }

    @Test fun holdingRequiresReleaseAndShortOrCancelledPressCannotSend() {
        chooseManual()
        hold().performTouchInput { down(center); advanceEventTime(10); up() }
        compose.runOnIdle { engine.triggerOnResults(words("too fast")) }
        hold().performTouchInput { down(center); advanceEventTime(200); cancel() }
        compose.runOnIdle { engine.triggerOnResults(words("cancelled")) }
        hold().performTouchInput { down(center); advanceEventTime(300) }
        compose.runOnIdle { engine.triggerOnResults(words("one message")) }
        compose.onNodeWithText("Release to send", useUnmergedTree = true).assertIsDisplayed().assertTextFits()
        compose.runOnIdle { assertTrue(sent.isEmpty()) }
        compose.onNodeWithText("Release to send").performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf("one message"), sent) }
    }

    @Test fun accessibleFinishPlaysOneReplyAndThenLeavesTheMicOff() {
        chooseManual()
        ShadowTextToSpeech.addVoice(Voice("local", Locale.getDefault(), Voice.QUALITY_NORMAL,
            Voice.LATENCY_NORMAL, false, emptySet()))
        button("Start talking").performClick()
        compose.runOnIdle { engine.triggerOnResults(words("a message")) }
        compose.runOnIdle { assertTrue(sent.isEmpty()) }
        button("Finish and send").performClick()
        compose.onNode(hasContentDescription("Stop reading") and hasAnyAncestor(
            SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Voice chat")
        )).assertIsDisplayed()
        val playback = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())
        compose.runOnIdle { playback.onInitListener.onInit(TextToSpeech.SUCCESS) }
        button("Start talking").assertIsDisplayed()
        hold().assertIsDisplayed()
        compose.runOnIdle {
            assertEquals("Reply", playback.lastSpokenText)
            assertEquals(listOf("a message"), sent)
            assertTrue(engine.isDestroyed)
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun accessibleToggleCancelsOnMutePauseAndDraftChange() {
        chooseManual()
        val begin = button("Start talking").assertHasClickAction().assertHeightIsAtLeast(48.dp)
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        begin.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        begin.performKeyInput { pressKey(Key.Enter) }
        button("Finish and send").assertIsDisplayed().assertHasClickAction()
        compose.runOnIdle { engine.triggerOnResults(words("muted")) }
        button("Mute mic").performClick()
        button("Start talking").assertDoesNotExist()
        button("Unmute mic").performClick()
        button("Start talking").performClick()
        compose.runOnIdle { engine.triggerOnResults(words("wrong draft")); vm.updateDraft("My changes") }
        button("Finish and send").performClick()
        compose.runOnIdle { assertEquals("My changes", vm.uiState.value.draftText); vm.updateDraft("") }
        openVoiceChat()
        compose.onNodeWithText("Push to talk").performClick()
        button("Start talking").performClick()
        compose.runOnIdle {
            host.lifecycle.currentState = Lifecycle.State.STARTED
            engine.triggerOnResults(words("late"))
            host.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        button("Start talking").assertDoesNotExist()
        button(MENU).assertIsDisplayed()
        compose.runOnIdle { assertTrue(sent.isEmpty()) }
    }

    @Test fun switchingChatsCannotRedirectPendingWords() {
        chooseManual()
        button("Start talking").performClick()
        button("Finish and send").performClick()
        compose.runOnIdle {
            vm.createNewConversation()
            engine.triggerOnResults(words("late"))
        }
        compose.runOnIdle {
            assertNotEquals("chat", vm.uiState.value.activeConversationId)
            assertEquals("", vm.uiState.value.draftText)
            assertTrue(sent.isEmpty())
        }
    }

    @Test fun handsFreeStillStartsAfterExplicitChoice() {
        compose.onNodeWithText("Hands-free").performScrollTo().performClick()
        button("Done talking").assertIsDisplayed()
        hold().assertDoesNotExist()
        button("End voice chat").performClick()
        compose.runOnIdle { engine.triggerOnResults(words("late")); assertTrue(sent.isEmpty()) }
    }

    private fun leaveVoiceMode() {
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Push to talk").assertDoesNotExist()
    }

    @Test fun theComposerHasOneMicAndSendNeverTurnsIntoAnother() {
        leaveVoiceMode()
        button("Dictate").assertIsDisplayed().assertTouchHeightIsEqualTo(48.dp)
        button("Start voice chat").assertDoesNotExist()
        // Send keeps its place and name while there is nothing to send.
        button("Send message").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { vm.updateDraft("A note") }
        button("Send message").assertIsEnabled()
        button("Dictate").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun aKeyboardReachesVoiceChatInTheMenu() {
        leaveVoiceMode()
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        button(MENU).performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        button(MENU).performKeyInput { pressKey(Key.Enter) }
        val row = compose.onNode(hasText("Voice chat") and hasClickAction()).performScrollTo()
        row.assertHeightIsAtLeast(48.dp)
        for (text in listOf("Voice chat", "Talk with Orbit and hear the replies")) {
            compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertTextFits()
        }
        // The menu is its own window, so it leaves touch mode by itself.
        val menu = (row.fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle { menu.requestFocusFromTouch() }
        row.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        row.performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithText("Push to talk").performScrollTo().assertIsDisplayed()
    }

    @Test fun voiceChatWaitsUntilTheMessageIsSentOrCleared() {
        leaveVoiceMode()
        compose.runOnIdle { vm.updateDraft("Keep these words") }
        button(MENU).performClick()
        val row = compose.onNode(hasText("Voice chat") and hasText("Send or clear your message first"))
        row.performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { vm.updateDraft("") }
        row.assertDoesNotExist()
        compose.onNodeWithText("Voice chat").assertIsEnabled()
        assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer())
    }

    private companion object { const val MENU = "Add photos, files or voice chat" }
}
