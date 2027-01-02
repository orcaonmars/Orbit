package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageA11y
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderError
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What a screen reader gets from a chat: each message once, and one line when a reply ends. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-mdpi")
class SpokenMessagesTest {
    @get:Rule val compose = createNamedComposeRule()

    private val messages = mutableStateOf(emptyList<ChatMessage>())
    private val question = ChatMessage("q", "t", MessageRole.USER, "How far is the harbour?", System.currentTimeMillis())
    private fun reply(text: String, status: MessageStatus, error: ProviderError? = null) =
        ChatMessage("a", "t", MessageRole.ASSISTANT, text, System.currentTimeMillis(), status = status, error = error)

    @Test fun aReplyStartingAndEndingIsSaidOnceAndItsWordsAreNot() {
        compose.mainClock.autoAdvance = false
        show(reply("", MessageStatus.DISPATCHED))
        assertEquals("Responding", announced())
        show(reply("", MessageStatus.STREAMING))
        compose.mainClock.advanceTimeBy(5_000)
        listOf("Two", "Two kilo", "Two kilometres").forEach {
            show(reply(it, MessageStatus.STREAMING))
            assertEquals(null, announced())
        }
        show(reply("Two kilometres.", MessageStatus.COMPLETED))
        assertEquals("Response complete", announced())
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals("The line must not stay behind as a stop", null, announced())
    }

    @Test fun stoppingAndFailingSaySo() {
        compose.mainClock.autoAdvance = false
        show(reply("Two", MessageStatus.STREAMING))
        show(reply("Two", MessageStatus.CANCELLED))
        assertEquals("Reply stopped", announced())
        show(reply("", MessageStatus.DISPATCHED))
        assertEquals("Trying again is news", "Responding", announced())
        val error = ProviderError(ProviderErrorCategory.BAD_REQUEST_400, userMessage = "The fixture server is busy.")
        show(reply("", MessageStatus.FAILED, error))
        assertEquals("Reply failed. The fixture server is busy.", announced())
    }

    @Test fun aSavedPartialReplyNeverAnnouncesCompletion() {
        compose.mainClock.autoAdvance = false
        for ((reason, expected) in listOf(
            "stream_interrupted" to "The reply was cut off.",
            "tool_call_incomplete" to "An incomplete tool request was discarded.",
            "length" to "Reply reached its output limit"
        )) {
            show(reply("Two", MessageStatus.STREAMING))
            assertEquals("Responding", announced())
            show(reply("Two", MessageStatus.COMPLETED).copy(
                turnMetadata = GeminiTurnMetadata(finishReason = reason, isTruncated = true)
            ))
            assertEquals(expected, announced())
            compose.mainClock.advanceTimeBy(5_000)
            assertEquals(null, announced())
        }
    }

    @Test fun openingAFinishedChatSaysNothing() {
        show(reply("Two kilometres.", MessageStatus.COMPLETED))
        assertEquals(null, announced())
    }

    @Test @Config(qualifiers = "+zh-rCN") fun partialReplyFollowsThePhoneLanguage() {
        compose.mainClock.autoAdvance = false
        show(reply("两", MessageStatus.STREAMING))
        assertEquals("正在回复", announced())
        show(reply("两", MessageStatus.COMPLETED).copy(
            turnMetadata = GeminiTurnMetadata(finishReason = "stream_interrupted", isTruncated = true)
        ))
        assertEquals("回复中断了。", announced())
    }

    @Test fun aPlainReplyIsOneStopAndYourOwnWordsAreSaidOnce() {
        show(reply("Two kilometres.", MessageStatus.COMPLETED))
        compose.onNode(hasContentDescription("Pagoda, just now: Two kilometres.")).assertExists()
        assertHidden("Two kilometres.")
        compose.onNode(hasContentDescription("You, just now: How far is the harbour?")).assertExists()
        assertHidden("How far is the harbour?")
    }

    @Test fun aReplyWithALinkKeepsItsTextAsAStop() {
        show(reply("See [the harbour guide](https://example.com/harbour).", MessageStatus.COMPLETED))
        val label = compose.onNode(hasContentDescription("Pagoda, just now", substring = true)).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].single()
        assertEquals("Pagoda, just now", label)
        val body = compose.onNode(hasText("See the harbour guide."), useUnmergedTree = true).fetchSemanticsNode()
        assertFalse(generateSequence(body) { it.parent }.any { SemanticsProperties.HideFromAccessibility in it.config })
    }

    @Test fun onlyRepliesWithSomethingToActOnHaveTheirOwnStops() {
        assertFalse(MessageA11y.hasStops("# Title\n\nPlain **bold** text\n\n- one\n- two\n\n> quoted"))
        listOf("[a](https://example.com)", "- [a](https://example.com)", "```\nval a = 1\n```", "| a |\n| --- |\n| b |")
            .forEach { assertTrue(it, MessageA11y.hasStops(it)) }
    }

    @Test @Config(qualifiers = "+zh-rCN") fun labelsFollowThePhoneLanguage() {
        val words = SpokenMessageWords(RuntimeEnvironment.getApplication().resources)
        assertEquals("Pagoda，5 分钟前，1 个代码块：好\n（代码）", MessageA11y.label(
            MessageRole.ASSISTANT, "好\n```\na\n```", 0L, 5 * 60_000L, words = words
        ))
        assertEquals("你，刚刚，2 个附件", MessageA11y.header(MessageRole.USER, "好", 0L, 0L, attachmentCount = 2, words = words))
    }

    private var shown = false
    private fun show(answer: ChatMessage) {
        compose.waitForIdle()
        messages.value = listOf(question, answer)
        if (!shown) {
            shown = true
            compose.setContent {
                HydrogenAITheme(darkTheme = true) {
                    CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                        val chat = Conversation("chat", "Harbour", 1, 2, messages = messages.value)
                        ChatBodyContent(
                            modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(),
                            state = ChatUiState(isLoading = false, conversations = listOf(chat), activeConversationId = chat.id,
                                readiness = ProviderReadiness(configured = true)),
                            onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {}, onContinueMessage = {},
                            onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                            onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> }
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        repeat(3) { compose.mainClock.advanceTimeBy(100); compose.waitForIdle() }
    }

    /** The one live line this screen may hold; the replies themselves are never live. */
    private fun announced(): String? = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite), useUnmergedTree = true
    ).fetchSemanticsNodes().single().config.getOrNull(SemanticsProperties.ContentDescription)?.single()

    private fun assertHidden(text: String) {
        val node = compose.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(generateSequence(node) { it.parent }.any { SemanticsProperties.HideFromAccessibility in it.config })
    }
}
