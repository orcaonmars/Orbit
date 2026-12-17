package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.AppearanceStore
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.LocalAppearanceController
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class FollowUpLayoutTest {
    @get:Rule val compose = createComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test fun keyboardStagesOneEditableQuestionAndTurningItOffSurvivesAReopen() {
        val chat = Conversation("chat", "Route", 1, 2, messages = listOf(
            ChatMessage("q", "turn", MessageRole.USER, "Compare the routes", 1),
            ChatMessage("a", "turn", MessageRole.ASSISTANT, "The train is quicker.", 2)
        ))
        val sends = AtomicInteger()
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(chat)
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local")
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Offline fixture")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                    sends.incrementAndGet()
                    return ChatDispatchResult.Success("Unexpected", "local")
                }
            }
        )
        val app = RuntimeEnvironment.getApplication()
        val prefs = mutableStateOf(AppearanceStore(app).load())
        val settings = mutableStateOf(false)
        lateinit var input: InputModeManager
        try {
            compose.atLargeType {
                input = LocalInputModeManager.current
                val controller = AppearanceController(prefs.value) {
                    prefs.value = it
                    AppearanceStore(app).save(it)
                }
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true),
                    LocalAppearanceController provides controller) {
                    Box {
                        ChatScreen(model)
                        if (settings.value) AppearancePanel(controller,
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState()))
                    }
                }
            }
            compose.waitForIdle()
            if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
            compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
            val label = "Which would you pick?"
            val target = compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            for (text in listOf(label, "What’s the trade-off?")) {
                compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertTextFits()
            }
            target.performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            val action = target.fetchSemanticsNode().config[SemanticsActions.OnClick]
            assertEquals("Add to draft", action.label)
            target.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
            target.performKeyInput { pressKey(Key.Enter) }
            compose.onNodeWithContentDescription("Message").assertIsFocused()
            assertEquals(label, model.uiState.value.draftText)
            compose.runOnIdle {
                model.updateDraft("Keep my changes")
                action.action!!.invoke()
            }
            assertEquals("Keep my changes", model.uiState.value.draftText)
            compose.runOnIdle { model.updateDraft(""); settings.value = true }
            val toggle = compose.onNodeWithText("Follow-up questions")
            toggle.performScrollTo().assertIsOn().assertHeightIsAtLeast(48.dp).performClick()
            toggle.assertIsOff()
            compose.onNodeWithText("Follow-up questions", useUnmergedTree = true).performScrollTo().assertTextFits()
            compose.runOnIdle {
                prefs.value = AppearanceStore(app).load()
                assertFalse(prefs.value.followUpQuestions)
                settings.value = false
            }
            target.assertDoesNotExist()
            compose.onNodeWithText("What’s the trade-off?").assertDoesNotExist()
            compose.runOnIdle { action.action!!.invoke() }
            assertEquals("", model.uiState.value.draftText)
            assertEquals(0, sends.get())
        } finally {
            model.viewModelScope.cancel()
        }
    }
}
