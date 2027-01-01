package com.hydrogen.ai.ui

import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.*
import kotlinx.coroutines.cancel
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h650dp-mdpi")
class ConversationBranchNavigatorTest {
    @get:Rule val compose = createNamedComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test fun forkFromUserMessageThenSwitchBackUsingTheTreeWithoutSending() {
        val root = Conversation("root", "Root chat", 1L, 2L, messages = listOf(
            ChatMessage("q", "turn", MessageRole.USER, "First question", 1L),
            ChatMessage("a", "turn", MessageRole.ASSISTANT, "First answer", 2L)))
        val requests = AtomicInteger()
        val model = ChatViewModel(object : ConversationStore {
            override suspend fun loadConversations() = listOf(root)
            override suspend fun saveConversations(conversations: List<Conversation>) = Unit
        }, object : RelayConfigStore {
            override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "fixture")
            override fun saveConfig(config: RelayConfig) = Unit
        }, InMemoryRelayCredentialStore(), object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = RelayHealthResult.Reachable(true, "fixture")
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                requests.incrementAndGet()
                return ChatDispatchResult.Success("Unexpected", "fixture")
            }
        })
        try {
            compose.atLargeType { ChatScreen(model) }
            // The production chat initially follows the newest reply. At 2x text, the earlier question
            // may not have a composed row until a reader scrolls back to it.
            compose.waitUntil(5_000) { !model.uiState.value.isLoading && model.uiState.value.activeConversationId == root.id }
            if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
            val answer = hasText("First answer") or hasContentDescription("First answer", substring = true)
            val conversation = hasScrollToIndexAction() and hasAnyDescendant(answer)
            compose.onNode(conversation).performScrollToIndex(0)
            val question = hasContentDescription("First question", substring = true) and hasClickAction()
            compose.onNode(question).assertIsDisplayed().performTouchInput { longClick() }
            compose.onNodeWithText("Branch from here").assertHeightIsAtLeast(48.dp).performClick()
            compose.waitUntil(5_000) { model.uiState.value.activeConversationId != root.id }
            val fork = model.uiState.value.activeConversation!!
            assertEquals(ConversationForkOrigin(root.id, "q"), fork.forkOrigin)
            assertEquals(listOf("First question"), fork.messages.map { it.content })
            compose.onNodeWithContentDescription("More options").performClick()
            compose.onNodeWithText("Branches").performScrollTo().performClick()
            val tree = hasAnyAncestor(isDialog())
            compose.onNode(hasText(fork.title) and tree).assertIsSelected().assertHeightIsAtLeast(48.dp)
            compose.onNode(hasText("Root chat") and tree).assertIsDisplayed().performClick()
            compose.waitUntil(5_000) { model.uiState.value.activeConversationId == root.id }
            compose.waitForIdle()
            assertEquals(root.messages, model.uiState.value.activeConversation!!.messages)
            // Returning to a branch preserves reading position. Scroll down to prove the later reply is still visible.
            val restored = hasScrollToIndexAction() and hasAnyDescendant(question or answer)
            compose.onNode(restored).performScrollToIndex(1)
            compose.onNodeWithText("First answer", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(0, requests.get())
        } finally { model.viewModelScope.cancel() }
    }
}
