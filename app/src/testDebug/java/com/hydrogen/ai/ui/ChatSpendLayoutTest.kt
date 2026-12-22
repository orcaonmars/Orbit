package com.hydrogen.ai.ui

import android.view.WindowManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.ConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.*
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.cancel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class ChatSpendLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val ask = ChatMessage("q", "turn", MessageRole.USER, "How far?", 1)
    private val answer = ChatMessage("a", "turn", MessageRole.ASSISTANT, "One mile.", 2,
        spend = listOf(
            SpendReceipt("Google Gemini", photoRead = true, input = 10_000, output = 1_000_000_000,
                cacheRead = 1000, cacheWrite = 2000, estimatedNanoUsd = 123_456_789L, estimatedSavingNanoUsd = -17L),
            SpendReceipt("OpenRouter", reportedNanoCredits = 0L)
        ))
    private val chat = Conversation("chat", "Route", 1, 2, messages = listOf(ask, answer))

    private fun verify(vararg labels: String) {
        for (text in labels) {
            compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText(text))
            compose.onNodeWithText(text).assertIsDisplayed().assertTextFits()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun keyboardCanOpenReadAndCloseThePrivateReceiptWithoutSendingAnything() {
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
        lateinit var input: InputModeManager
        try {
            compose.atLargeType {
                input = LocalInputModeManager.current
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) { ChatScreen(model) }
            }
            compose.waitForIdle()
            if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
            compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
            compose.onNodeWithContentDescription("More options").performSemanticsAction(SemanticsActions.RequestFocus)
                .assertIsFocused().performKeyInput { pressKey(Key.Enter) }
            compose.onNodeWithText("Chat info", useUnmergedTree = true).performScrollTo().assertTextFits()
            // The dropdown owns another window. Move it out of touch mode before keyboard navigation.
            val menu = compose.onNodeWithText("Chat info")
            val popup = menu.fetchSemanticsNode().root as ViewRootForTest
            compose.runOnIdle { popup.view.requestFocusFromTouch() }
            menu.assertHeightIsAtLeast(48.dp)
                .performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused().performKeyInput { pressKey(Key.Enter) }
            compose.onNodeWithText("Chat info").assertIsDisplayed().assertTextFits()
            val window = compose.runOnIdle { ShadowDialog.getLatestDialog().window!! }
            assertTrue(window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            verify("Estimated token cost: US$0.123456789", "OpenRouter reported: 0 credits",
                "Estimated extra cache cost: US$0.000000017", "Reads and writes priced for 1 of 2 requests.",
                "Reply 1, OpenRouter", "Photo read 1 for reply 1, Google Gemini",
                "Tokens: 10000 input, 1000000000 output, 1000 cached, 2000 written to cache")
            compose.runOnIdle { window.decorView.requestFocusFromTouch() }
            compose.onNodeWithContentDescription("Close chat info").assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
                .performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused().performKeyInput { pressKey(Key.Escape) }
            compose.onNodeWithContentDescription("Close chat info").assertDoesNotExist()
            assertEquals(0, sends.get())
        } finally {
            model.viewModelScope.cancel()
        }
    }

    @Test fun olderRepliesAndTemporaryChatsExplainMissingNumbers() {
        compose.atLargeType {
            ChatSpendDialog(chat.copy(temporary = true, messages = listOf(ask, answer.copy(spend = emptyList())))) {}
        }
        verify("No cost available", "Cache savings unavailable.", "Not saved after this temporary chat closes.",
            "Reply 1, Provider not recorded", "Cost unavailable", "Tokens not reported")
    }

    private fun showWithAFailedRequest() = compose.atLargeType {
        val lost = answer.copy(id = "lost", content = "", status = MessageStatus.FAILED,
            spend = listOf(SpendReceipt("OpenRouter", unfinished = true)))
        ChatSpendDialog(chat.copy(messages = listOf(ask, answer, lost))) {}
    }

    @Test fun aFailedRequestIsCountedWithoutACostAndExplained() {
        showWithAFailedRequest()
        verify("Cost available for 2 of 3 requests.", "Some failed requests may have been charged.", "Cost unavailable")
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun aFailedRequestIsExplainedInChinese() {
        showWithAFailedRequest()
        verify("共 3 次请求，其中 2 次有费用信息。", "部分失败的请求可能已被计费。")
    }

    @Test fun withoutFailedRequestsNothingIsSaidAboutThem() {
        compose.atLargeType { ChatSpendDialog(chat) {} }
        verify("Cost available for 2 of 2 requests.", "Newest first")
        compose.onNodeWithText("Some failed requests may have been charged.").assertDoesNotExist()
    }

    @Test fun pendingRequestsDontLookFree() {
        compose.atLargeType { ChatSpendDialog(chat.copy(messages = listOf(ask))) {} }
        verify("No finished requests yet. Check again after a reply.")
        compose.onNodeWithContentDescription("Close chat info").assertHasClickAction().assertIsDisplayed()
    }

    @Test fun reviewShowsThePhotoCountAndUnknownPriceBeforeDismissal() {
        val review = SendReview(11, 3, null, 20_000_000L, 10_000_000L, reachesCap = true, recoveringPhotos = false)
        var dismissed = false
        compose.atLargeType {
            PhotoJobDialog(review, onSend = { fail("Unexpected dispatch") }, onDismiss = { dismissed = true })
        }
        compose.onNodeWithText("11 photos take 3 planned requests", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Orbit doesn’t know this model’s price", substring = true).assertTextFits()
        compose.onNodeWithText("Not now").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(dismissed) }
    }

    @Test fun reviewSaysWhichFilesWouldBeLeftOut() {
        val review = SendReview(0, 1, null, 0L, null, reachesCap = false, recoveringPhotos = false, missingFiles = 2)
        var sent = false
        compose.atLargeType { PhotoJobDialog(review, onSend = { sent = true }, onDismiss = {}) }
        compose.onNodeWithText("Send without these files?").assertIsDisplayed()
        compose.onNodeWithText("2 photos or files from this question aren’t on this phone", substring = true).assertTextFits()
        compose.onNodeWithText("Not now").assertIsDisplayed()
        compose.onNodeWithText("Send").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(sent) }
    }

    @Test fun reviewNamesWhereThePhotosGoAndAnUnencryptedConnection() {
        val review = SendReview(11, 3, null, 0L, null, reachesCap = false, recoveringPhotos = false)
        compose.atLargeType {
            PhotoJobDialog(review.copy(destination = "192.168.1.20", modelId = "llava", unencrypted = true),
                onSend = { fail("Unexpected dispatch") }, onDismiss = {})
        }
        compose.onNodeWithText("This goes to 192.168.1.20, using", substring = true)
            .assertTextContains("Plain http is not encrypted", substring = true)
    }

    @Test @Config(qualifiers = "zh-rCN-w320dp-h568dp-mdpi")
    fun backupShowsTheChatCapBeforeTheDecision() {
        val prompt = RelayReviewPrompt("demo", "A", "B", "model", "Daily quota reached", "Light",
            0, 120, false, 0, false, listOf(MessageRole.USER to "Demo"),
            spendReview = SendReview(0, 1, 31_500_000L, 0L, 10_000_000L, reachesCap = true, recoveringPhotos = false))
        val decisions = mutableListOf<Boolean>()
        compose.atLargeType { RelayHandoffDialog(prompt) { decisions += it } }
        verify("这次发送将达到对话费用上限")
        val cost = "按标准价格约 0.03 美元"
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(cost, substring = true))
        compose.onNodeWithText(cost, substring = true).assertIsDisplayed().assertTextFits()
        compose.runOnIdle { assertTrue(decisions.isEmpty()) }
    }
}
