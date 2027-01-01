package com.hydrogen.ai.ui

import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.BuildConfig
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryAppVersionStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ScrollPerformanceBudgetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun scrollingToEarlierTurnsDoesNotRescanTheTranscript() {
        val rows = List(2_000) { i ->
            val role = if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
            ChatMessage("m$i", "m$i", role, "Entry $i", i.toLong())
        }
        var reads = 0
        val measured = object : AbstractList<ChatMessage>() {
            override val size = rows.size
            override fun get(index: Int) = rows[index].also { reads++ }
        }
        val chat = Conversation("thread", "Long chat", 1, 2, messages = measured)
        val state = ChatUiState(isLoading = false, conversations = listOf(chat),
            activeConversationId = chat.id, readiness = ProviderReadiness(configured = true))
        render { state }
        compose.waitForIdle()
        val opening = compose.runOnIdle { reads }
        val samples = listOf(1_500, 1_000, 500, 0, 1_200).map { index ->
            compose.runOnIdle { reads = 0 }
            compose.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
            compose.onNodeWithText("Entry $index", useUnmergedTree = true).assertIsDisplayed()
            compose.runOnIdle { reads }
        }
        println("ORBIT_SCROLL rows=${rows.size} opening=$opening jumpReads=$samples")
        assertTrue("Exceeded 512 row reads per jump: $samples", samples.all { it <= 512 })
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun touchScrollAndJumpKeepAnUnsentDraftInALongChat() {
        val latestText = "End of the observatory log"
        val draft = "Unsent atlas note"
        val rows = List(1_000) { i ->
            val role = if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT
            val text = if (i == 999) latestText else "Observatory entry $i"
            ChatMessage("scroll-$i", "scroll-turn-${i / 2}", role, text, i.toLong() + 1)
        }
        val chat = Conversation("observatory", "Observatory log", 1, 1_001, messages = rows)
        val dispatched = AtomicInteger()
        val contentReady = AtomicBoolean()
        // Loopback configuration makes the normal composer actionable; only this in-memory backend can dispatch.
        val model = ChatViewModel(
            object : ConversationStore {
                override suspend fun loadConversations() = listOf(chat)
                override suspend fun saveConversations(conversations: List<Conversation>) = Unit
            },
            object : RelayConfigStore {
                override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "scroll-fixture")
                override fun saveConfig(config: RelayConfig) = Unit
            },
            InMemoryRelayCredentialStore(),
            object : ChatBackend {
                override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) =
                    RelayHealthResult.Reachable(true, "Offline scroll fixture")
                override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                    onStreamDelta: suspend (StreamDelta) -> Unit): Nothing {
                    dispatched.incrementAndGet()
                    error("Reading history must not send a message")
                }
            },
            appVersionStore = InMemoryAppVersionStore(BuildConfig.VERSION_CODE)
        )
        try {
            compose.atLargeType {
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    ChatScreen(model, onContentReady = { contentReady.set(true) })
                }
            }
            val latest = compose.onNodeWithText(latestText, useUnmergedTree = true)
            val latestReply = compose.onNodeWithContentDescription(latestText, substring = true, useUnmergedTree = true)
            // Loaded state alone cannot tell us that the initial lazy viewport has drawn the newest reply.
            try { compose.waitUntil("Stored long chat displays its newest reply", 15_000) {
                shadowOf(Looper.getMainLooper()).idle()
                val state = model.uiState.value
                contentReady.get() && !state.isLoading && state.activeConversationId == chat.id &&
                    latestReply.isDisplayed() && latest.isDisplayed()
            } } catch (e: Throwable) {
                val st = model.uiState.value
                println("DIAG ready=${contentReady.get()} loading=${st.isLoading} active=${st.activeConversationId} n=${st.activeConversation?.messages?.size} whatsNew=${st.whatsNew} reply=${latestReply.isDisplayed()} latest=${latest.isDisplayed()}")
                fun walk(n: androidx.compose.ui.semantics.SemanticsNode, d: Int) {
                    val c = n.config.joinToString(" ") { it.key.name + "=" + it.value.toString().take(70) }
                    println("DIAG " + " ".repeat(d) + n.boundsInRoot + " " + c.take(330)); n.children.forEach { walk(it, d + 1) }
                }
                compose.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true).fetchSemanticsNodes().forEach { walk(it, 0) }
                throw e
            }
            val jump = compose.onNode(hasContentDescription("Jump to latest") and hasClickAction())
            val composer = compose.onNode(hasContentDescription("Message") and hasSetTextAction())
            val send = compose.onNodeWithContentDescription("Send message")
            val exactDraft = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(draft))
            latest.assertIsDisplayed()
            jump.assertDoesNotExist()
            composer.assertIsDisplayed().assertIsEnabled().performTextReplacement(draft)
            composer.assert(exactDraft)
            send.assertIsDisplayed().assertIsEnabled()

            // The narrow layout can keep another list in its drawer. Target the visible transcript.
            compose.onNode(
                hasScrollToIndexAction() and hasAnyDescendant(hasText(latestText)), useUnmergedTree = true
            ).performTouchInput {
                swipeDown(startY = height * 0.15f, endY = height * 0.88f, durationMillis = 320)
            }
            compose.waitUntil("Touch scroll left the newest entry", 5_000) {
                jump.isDisplayed() && !latest.isDisplayed()
            }
            composer.assert(exactDraft)
            jump.performClick()
            compose.waitUntil("Jump returned to the newest entry", 5_000) { latest.isDisplayed() && !jump.isDisplayed() }
            latest.assertIsDisplayed()
            jump.assertDoesNotExist()
            composer.assertIsDisplayed().assert(exactDraft)
            send.assertIsDisplayed().assertIsEnabled()
            compose.runOnIdle {
                assertEquals(draft, model.uiState.value.draftText)
                assertEquals(rows.map { it.id }, model.uiState.value.activeConversation?.messages?.map { it.id })
                assertEquals(0, dispatched.get())
            }
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test fun openMenuTracksTheCurrentChatAndUsesTheFirstMatchingId() {
        // Keep the duplicate well outside the viewport: only the policy sees both rows.
        val rows = List(501) { i ->
            ChatMessage("m$i", "m$i", if (i % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
                "Entry $i", i.toLong())
        }
        val chat = Conversation("thread", "Long chat", 1, 2, messages = rows)
        val normal = ChatUiState(isLoading = false, conversations = listOf(chat),
            activeConversationId = chat.id, readiness = ProviderReadiness(configured = true))
        val duplicate = rows.first().copy(id = "m500", role = MessageRole.ASSISTANT)
        val blocked = rows.last().copy(hasSideEffectsInProgress = true)
        val screen = mutableStateOf(normal)
        val edited = mutableListOf<String>()
        render(edit = { edited.add(it) }) { screen.value }
        compose.onNodeWithText("Entry 500").performClick()
        val action = compose.onNodeWithText("Edit and resend")
        action.assertIsDisplayed()
        for (readOnly in listOf(
            normal.copy(isSending = true),
            normal.copy(importingPhotoChats = setOf(chat.id)),
            normal.copy(conversations = listOf(chat.copy(messages = rows.dropLast(1) + blocked))),
            normal.copy(conversations = listOf(chat.copy(messages = listOf(duplicate) + rows.drop(1))))
        )) {
            compose.runOnIdle { screen.value = readOnly }
            compose.onNodeWithText("Copy").assertIsDisplayed()
            action.assertDoesNotExist()
            compose.runOnIdle { screen.value = normal }
            action.assertIsDisplayed()
        }
        action.performClick()
        compose.runOnIdle { assertEquals(listOf("m500"), edited) }
    }

    private fun render(edit: (String) -> Unit = {}, state: () -> ChatUiState) {
        compose.atLargeType {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                ChatBodyContent(
                    modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = state(),
                    onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {}, onContinueMessage = {},
                    onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                    onDraftChange = {}, onFollowUp = {}, onEditMessage = edit, onSetSystemPrompt = { _, _ -> },
                    onAskPcAction = { _, _ -> }
                )
            }
        }
    }
}
