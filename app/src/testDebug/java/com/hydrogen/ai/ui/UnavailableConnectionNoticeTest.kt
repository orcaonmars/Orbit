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
}
