package com.hydrogen.ai.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryPersonalStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.PersonalProfile
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class TemporaryProfileLayoutTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test fun freshChatStartsPrivateAndNeedsAnExplicitDecisionBeforeSharing() {
        val sent = mutableListOf<ChatDispatchRequest>()
        val vm = ChatViewModel(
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
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Not connected")
                override suspend fun sendChat(
                    request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit
                ): ChatDispatchResult {
                    sent += request
                    return ChatDispatchResult.Success("Reply", config.modelId, wasStreamed = false)
                }
            },
            personalStore = InMemoryPersonalStore(PersonalProfile(about = "Local fixture"))
        )
        lateinit var input: InputModeManager
        try {
            compose.atLargeType {
                input = LocalInputModeManager.current
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    ChatScreen(vm)
                }
            }
            compose.onNodeWithContentDescription(TemporaryChatCopy.TITLE).performClick()
            val off = compose.onNodeWithText(TemporaryChatCopy.PROFILE_OFF)
            off.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
            compose.onNodeWithText(TemporaryChatCopy.PROFILE_OFF, useUnmergedTree = true).assertTextFits()
            compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
            off.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            off.performKeyInput { pressKey(Key.Enter) }
            compose.onNodeWithText("Send your saved profile?").assertIsDisplayed().assertTextFits()
            compose.onNodeWithText("Orbit will send", substring = true).performScrollTo().assertTextFits()
            compose.onNodeWithText("Cancel").performClick()
            off.assertIsDisplayed().performClick()
            compose.onNodeWithText(TemporaryChatCopy.ALLOW).assertIsDisplayed().assertHasClickAction().performClick()
            val on = compose.onNodeWithText(TemporaryChatCopy.PROFILE_ON)
            on.assertIsDisplayed().assertHasClickAction()
            compose.runOnIdle {
                assertTrue(sent.isEmpty())
                vm.updateDraft("First")
                vm.sendMessage()
            }
            on.assertIsEnabled().performClick()
            compose.onNodeWithText("Turn off your profile?").assertIsDisplayed().assertTextFits()
            compose.onNodeWithText(TemporaryChatCopy.EXCLUDE).assertIsDisplayed().performClick()
            off.assertIsDisplayed()
            compose.runOnIdle {
                vm.updateDraft("Second")
                vm.sendMessage()
            }
            compose.runOnIdle {
                assertEquals(2, sent.size)
                assertTrue(sent[0].messages.first().content.contains("Local fixture"))
                assertFalse(sent[1].messages.any { "Local fixture" in it.content })
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test fun recreatingTheBannerUsesOnlyTheLiveChatAndNeverReplaysAConsentDialog() {
        val restore = StateRestorationTester(compose)
        val chat = Conversation("first", "Temporary", 1, 1, temporary = true)
        val state = mutableStateOf(ChatUiState(isLoading = false, activeConversationId = chat.id,
            conversations = listOf(chat), personal = PersonalProfile(about = "Local fixture")))
        restore.setContent {
            HydrogenAITheme(darkTheme = true) {
                TemporaryChatBanner(state.value, { _, _ -> error("No automatic decision") })
            }
        }
        compose.onNodeWithText(TemporaryChatCopy.PROFILE_OFF).performClick()
        compose.onNodeWithText(TemporaryChatCopy.ALLOW).assertIsDisplayed()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(TemporaryChatCopy.ALLOW).assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(temporaryProfileGrant = "session") }
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(TemporaryChatCopy.PROFILE_ON).assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(relayConfig = RelayConfig(webSearchEnabled = true)) }
        compose.onNodeWithText(TemporaryChatCopy.PROFILE_PAUSED).assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(temporaryProfileGrant = null) }
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText(TemporaryChatCopy.PROFILE_OFF).performClick()
        compose.onNodeWithText(TemporaryChatCopy.ALLOW).assertDoesNotExist()
        compose.onNodeWithText("OK").assertIsDisplayed().performClick()
    }
}
