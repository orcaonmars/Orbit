package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnections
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
class UnavailableConnectionNoticeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun theNoticeNamesBothServicesWithoutTheSavedAddressAndGoesAfterAChoice() {
        val now = RelayConfig(baseUrl = "https://api.openai.com", modelId = "current-model")
        val stale = ChatConnectionPreference(ProviderRoute.GEMINI_HYDROGEN_RELAY, "http://user:demo-secret@old.example/v1?key=demo", "old-model")
        fun state(saved: ChatConnectionPreference?) = ChatUiState(
            isLoading = false, relayConfig = now, activeConversationId = "chat",
            conversations = listOf(Conversation("chat", "Museum", 1, 2, preferredConnection = saved,
                messages = listOf(ChatMessage("q", "t", MessageRole.USER, "Hello", 1)))),
            readiness = ProviderReadiness(configured = true))
        val shown = mutableStateOf(state(stale))
        compose.atLargeType {
            ChatBodyContent(
                modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = shown.value,
                onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {},
                onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> },
                onKeepConnection = { shown.value = state(ChatConnectionPreference.capture(now)) }
            )
        }
        val notice = "This chat was saved with old-model on old.example, which can’t be used as saved. " +
            "Your next message goes to current-model on OpenAI instead. Pick another model at the top, or keep this one."
        compose.onNodeWithText(notice).performScrollTo().assertTextFits()
        compose.onNodeWithText("demo-secret", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Keep current-model for this chat").performScrollTo().performClick()
        compose.onNodeWithText(notice).assertDoesNotExist()
        compose.runOnIdle { assertEquals(null, shown.value.unavailableConnection) }
    }

    private fun undecided(saved: ChatConnectionPreference? = null, messages: Boolean = true) =
        ChatUiState(
            isLoading = false, relayConfig = RelayConfig(baseUrl = "http://192.168.1.9:1234", modelId = "current-model"),
            activeConversationId = "chat",
            conversations = listOf(Conversation("chat", "Museum", 1, 2, preferredConnection = saved,
                messages = if (messages) listOf(ChatMessage("q", "t", MessageRole.USER, "Hello", 1)) else emptyList())),
            readiness = ProviderReadiness(configured = true))

    private fun show(shown: androidx.compose.runtime.MutableState<ChatUiState>) = compose.atLargeType {
        ChatBodyContent(
            modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = shown.value,
            onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {},
            onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
            onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> },
            onKeepConnection = { shown.value = undecided(ChatConnectionPreference.capture(shown.value.relayConfig)) }
        )
    }

    @Test fun aChatWithNoSavedModelNamesWhereItWouldGoUntilAChoice() {
        val shown = mutableStateOf(undecided())
        show(shown)
        val notice = "This chat has no saved model. Your next message sends this chat to current-model on 192.168.1.9. " +
            "Pick another model at the top, or keep this one."
        compose.onNodeWithText(notice).performScrollTo().assertTextFits()
        compose.onNodeWithText("Keep current-model for this chat").performScrollTo().performClick()
        compose.onNodeWithText(notice).assertDoesNotExist()
    }

    @Config(qualifiers = "+zh-rCN")
    @Test fun theSameNoticeInChinese() {
        show(mutableStateOf(undecided()))
        compose.onNodeWithText("此对话没有保存模型。下一条消息会把此对话发送到 192.168.1.9 上的 current-model。" +
            "你可以在顶部选择其他模型，或继续使用当前模型。").performScrollTo().assertTextFits()
        compose.onNodeWithText("此对话使用 current-model").performScrollTo().assertTextFits()
    }

    @Test fun anEmptyChatShowsNothingExtra() {
        show(mutableStateOf(undecided(messages = false)))
        compose.onNodeWithText("no saved model", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Keep current-model", substring = true).assertDoesNotExist()
    }

    /** The card says "Pick another model at the top, or keep this one", so tapping the model in use there is an answer. */
    @Test fun pickingTheModelInUseAtTheTopIsAChoiceToo() {
        val current = RelayConfig(baseUrl = "http://192.168.1.9:1234", modelId = "current-model")
        val saved = SavedConnections.from(current, hasKey = false, nowEpochMs = 1L)!!
        var kept = 0
        val switched = mutableListOf<String>()
        compose.setContent {
            com.hydrogen.ai.ui.theme.HydrogenAITheme {
                ConnectionSwitcherSheet(
                    current = current, connections = listOf(saved), loading = false, problem = null, onRetry = {},
                    onSwitch = { switched += it.modelId }, onKeepCurrent = { kept++ }, onRemove = { _, _ -> }, onRemoveProvider = { _, _ -> },
                    onRename = {}, onPin = {}, onHide = {}, onOpenSettings = {}, onDismiss = {}
                )
            }
        }
        compose.onNodeWithText("Current Model").performClick()
        compose.runOnIdle { assertEquals(1, kept); assertEquals(emptyList<String>(), switched) }
    }
}
