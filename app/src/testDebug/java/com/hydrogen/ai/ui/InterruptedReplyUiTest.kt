package com.hydrogen.ai.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h875dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class InterruptedReplyUiTest {
    @get:Rule val compose = createEmptyComposeRule()
    @get:Rule val root = TemporaryFolder()

    private val question = "Where is the sundial?"
    private val partial = "The sundial is"
    private val complete = "The sundial is in Gallery Seven."
    private val incompleteNote = "Connection ended early. Partial reply saved."
    private val otherReply = "The other exhibit has a telescope."
    private val otherDraft = "Draft about the telescope"
    private val composer = hasContentDescription("Message") and hasSetTextAction()

    // Each method gets its own Activity, storage and provider, not a retry of a failed test.
    @Test fun interruptedReplyPassOne() = verifyInterruptedReply()
    @Test fun interruptedReplyPassTwo() = verifyInterruptedReply()
    @Test fun interruptedReplyPassThree() = verifyInterruptedReply()

    private fun until(description: String, ready: () -> Boolean) {
        compose.waitUntil(description, 15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            ready()
        }
    }

    private fun visibleText(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true)
        until("Visible text: $text") { node.isDisplayed() }
    }

    private fun chat(id: String, title: String, time: Long, prompt: String, reply: String): Conversation =
        Conversation(id, title, time, time, modelId = "museum-fixture",
            preferredConnection = com.hydrogen.ai.model.ChatConnectionPreference.capture(
                RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "museum-fixture")), messages = listOf(
            ChatMessage("$id-q", "$id-turn", MessageRole.USER, prompt, time, modelId = "museum-fixture"),
            ChatMessage("$id-a", "$id-turn", MessageRole.ASSISTANT, reply, time, modelId = "museum-fixture"),
        ))

    private fun chooseChat(title: String) {
        compose.onNodeWithContentDescription("Open conversations").assertIsDisplayed().performClick()
        val row = compose.onNode(hasText(title) and hasClickAction())
        until("Visible drawer row: $title") { row.isDisplayed() }
        row.performClick()
    }

    private fun verifyInterruptedReply() {
        val calls = CopyOnWriteArrayList<ChatDispatchRequest>()
        val disconnect = CompletableDeferred<Unit>()
        val finishRetry = CompletableDeferred<Unit>()
        val store = FileConversationStore(root.root)
        val time = System.currentTimeMillis() - 2_000
        val original = chat("main", "Museum tour", time + 1_000, "What opens today?", "The exhibits open at ten.")
        val other = chat("other", "Other exhibit", time, "What else is here?", otherReply)
        runBlocking { store.saveConversations(listOf(original, other)) }
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                RelayHealthResult.Reachable(true, "Offline test fixture")

            override suspend fun sendChat(
                request: ChatDispatchRequest,
                config: RelayConfig,
                bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit
            ): ChatDispatchResult {
                check(bearerToken.isNullOrEmpty())
                calls += request
                return when (calls.size) {
                    1 -> {
                        onStreamDelta(StreamDelta(textDelta = partial))
                        disconnect.await()
                        // Use the reader's established shape for a partial EOF. Its wire behavior has separate coverage.
                        ChatDispatchResult.Success(
                            partial, request.modelId,
                            GeminiTurnMetadata(finishReason = "stream_interrupted", isTruncated = true),
                            wasStreamed = true
                        )
                    }
                    2 -> {
                        finishRetry.await()
                        onStreamDelta(StreamDelta(textDelta = complete))
                        ChatDispatchResult.Success(complete, request.modelId, wasStreamed = true)
                    }
                    else -> error("Unexpected extra dispatch")
                }
            }
        }
        lateinit var model: ChatViewModel
        ActivityScenario.launch(ComponentActivity::class.java).use { activity ->
            activity.onActivity { host ->
                model = ChatViewModel(store, object : RelayConfigStore {
                    override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "museum-fixture")
                    override fun saveConfig(config: RelayConfig) = Unit
                }, InMemoryRelayCredentialStore(), backend)
                host.setContent {
                    HydrogenAITheme(darkTheme = true) {
                        // Turn off the decorative animation that stays active during the gated stream.
                        CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                            ChatScreen(model)
                        }
                    }
                }
            }
            try {
                until("Museum chat loaded") { !model.uiState.value.isLoading && model.uiState.value.activeConversationId == original.id }
                if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
                compose.onNode(composer).assertIsDisplayed().performTextInput(question)
                compose.onNodeWithContentDescription("Send message").assertIsDisplayed().performClick()
                until("First text delta reached the chat") {
                    model.uiState.value.activeConversation?.messages?.lastOrNull()?.content == partial
                }
                // The live Markdown preview intentionally holds the last unfinished token.
                visibleText("The sundial")
                assertEquals(MessageStatus.STREAMING, model.uiState.value.activeConversation!!.messages.last().status)
                assertEquals(1, calls.size)

                assertTrue(disconnect.complete(Unit))
                visibleText(incompleteNote)
                visibleText(partial)
                until("First request settled") { !model.uiState.value.isSending }
                val interrupted = model.uiState.value.activeConversation!!.messages.last()
                assertEquals(true, interrupted.turnMetadata?.isTruncated)
                // Never wait for the store on this thread: a save that still holds its lock needs this thread to finish.
                fun readSaved() = CoroutineScope(Dispatchers.IO).async {
                    store.loadConversations().single { it.id == original.id }.messages.last()
                }
                var saved = readSaved()
                until("Incomplete reply saved to its own chat") {
                    saved.isCompleted && (saved.getCompleted() == interrupted).also { if (!it) saved = readSaved() }
                }
                assertEquals("A dropped stream must not retry itself", 1, calls.size)

                compose.onNodeWithContentDescription("Try again").assertIsDisplayed().assertIsEnabled().performClick()
                until("Explicit retry reached its gate") { calls.size == 2 && model.uiState.value.isSending }
                assertEquals(1, calls[1].messages.count { it.role == MessageRole.USER && it.content == question })

                chooseChat(other.title)
                until("Second chat active while the retry is pending") {
                    model.uiState.value.activeConversationId == other.id && model.uiState.value.isSending
                }
                visibleText(otherReply)
                compose.onNode(composer).assertIsDisplayed().performTextInput(otherDraft)
                assertTrue(finishRetry.complete(Unit))
                until("Retry settled with the second chat still selected") {
                    !model.uiState.value.isSending && model.uiState.value.activeConversationId == other.id
                }
                assertEquals(other, model.uiState.value.activeConversation)
                assertEquals(otherDraft, model.uiState.value.draftText)
                compose.onNode(composer and hasText(otherDraft)).assertIsDisplayed()
                compose.onNodeWithText(complete, useUnmergedTree = true).assertDoesNotExist()

                chooseChat(original.title)
                visibleText(complete)
                val messages = model.uiState.value.activeConversation!!.messages
                assertEquals(1, messages.count { it.role == MessageRole.USER && it.content == question })
                compose.onNodeWithContentDescription("Previous version").assertIsDisplayed().performClick()
                visibleText(partial)
                visibleText(incompleteNote)
                compose.onNodeWithContentDescription("Next version").assertIsDisplayed().performClick()
                visibleText(complete)

                chooseChat(other.title)
                visibleText(otherReply)
                assertEquals(otherDraft, model.uiState.value.draftText)
                compose.onNode(composer and hasText(otherDraft)).assertIsDisplayed()
                assertEquals(2, calls.size)
            } finally {
                model.viewModelScope.cancel()
            }
        }
    }
}
