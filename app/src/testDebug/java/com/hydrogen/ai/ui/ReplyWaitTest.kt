package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** What a reply shows before its first word, and after Stop. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReplyWaitTest {
    @get:Rule val compose = createNamedComposeRule()

    private var message by mutableStateOf(ChatMessage("a", "t", MessageRole.ASSISTANT, "", 1L, modelId = "demo",
        status = MessageStatus.DISPATCHED))
    private var continued = 0

    private fun show(canContinue: Boolean = false) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            HydrogenAITheme(darkTheme = true) {
                Column {
                    MessageItem(message, isSending = false, onRetry = {}, canEdit = { false },
                        onContinue = if (canContinue) ({ continued++ }) else null)
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
    }

    private fun shown(text: String, count: Int) =
        compose.onAllNodesWithText(text, substring = true, useUnmergedTree = true).assertCountEquals(count)

    @Test fun aShortWaitShowsNothingAndALongOneCounts() {
        show()
        thinking(false)
        compose.mainClock.advanceTimeBy(500)
        thinking(false)
        compose.mainClock.advanceTimeBy(700)
        thinking(true)
        // The seconds are only drawn. A screen reader hears the same calm words all along.
        compose.mainClock.advanceTimeBy(5_000)
        thinking(true)

        message = message.copy(content = "First words", status = MessageStatus.STREAMING)
        compose.mainClock.advanceTimeBy(100)
        thinking(false)
    }

    private fun thinking(yes: Boolean) =
        compose.onAllNodesWithContentDescription("Orbit is thinking", useUnmergedTree = true).assertCountEquals(if (yes) 1 else 0)

    @Test fun theSecondsStartAtThree() {
        val words = RuntimeEnvironment.getApplication().resources
        assertEquals("Thinking", thinkingWords(words, 1))
        assertEquals("Thinking", thinkingWords(words, 2))
        assertEquals("Thinking for 3 s", thinkingWords(words, 3))

        compose.mainClock.autoAdvance = false
        var seconds = -1
        compose.setContent { seconds = rememberWaited("a", waiting = true, askedAtEpochMs = null).value }
        assertEquals(0, seconds)
        compose.mainClock.advanceTimeBy(3_100)
        assertEquals(3, seconds)
    }

    @Test fun comingBackToTheChatKeepsTheRealWait() {
        var seconds = -1
        compose.setContent {
            seconds = rememberWaited("a", waiting = true, askedAtEpochMs = System.currentTimeMillis() - 42_500).value
        }
        assertTrue("$seconds", seconds >= 42)
    }

    @Test fun aStoppedReplyKeepsItsWordsAndOffersTheRest() {
        message = message.copy(content = "Half an answer", status = MessageStatus.CANCELLED)
        show(canContinue = true)
        shown("Half an answer", 1)
        shown("Stopped early", 1)
        compose.onNodeWithText("Try again").assertIsDisplayed()
        compose.onNodeWithText("Continue").performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(1, continued)
    }

    @Test fun aReplyStoppedBeforeItsFirstWordHasNothingToContinue() {
        message = message.copy(status = MessageStatus.CANCELLED)
        show()
        shown("Stopped early", 1)
        shown("Continue", 0)
    }

    private fun openLongChat(status: MessageStatus) {
        val question = ChatMessage("q", "t", MessageRole.USER, "Tell me about tides", 1L)
        val reply = message.copy(content = List(80) { "Paragraph $it about the tide." }.joinToString("\n\n"), status = status)
        val chat = Conversation("chat", "Tides", 1, 2, messages = listOf(question, reply))
        compose.setContent {
            HydrogenAITheme(darkTheme = true) {
                // Still marks, so the screen can come to rest while the reply is written.
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    ChatBodyContent(
                        modifier = Modifier.fillMaxSize().testTag("chat"), speaker = rememberMessageSpeaker(),
                        state = ChatUiState(isLoading = false, conversations = listOf(chat), activeConversationId = chat.id,
                            readiness = ProviderReadiness(configured = true)),
                        onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {}, onContinueMessage = {},
                        onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                        onDraftChange = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> }
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun drag(by: Float) {
        compose.onNodeWithTag("chat").performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(0f, by / 20)); advanceEventTime(50) }
            // Held still before letting go, so nothing is flung.
            advanceEventTime(500)
            moveBy(Offset.Zero)
            up()
        }
        compose.waitForIdle()
    }

    private fun jumpOffered(yes: Boolean) =
        compose.onAllNodesWithContentDescription(JUMP).assertCountEquals(if (yes) 1 else 0)

    @Test fun comingBackNearTheEndFollowsAReplyBeingWritten() {
        openLongChat(MessageStatus.STREAMING)
        jumpOffered(false)
        drag(400f)
        jumpOffered(true)
        // Still far from the end: reading there is left alone.
        drag(-150f)
        jumpOffered(true)
        drag(-250f)
        jumpOffered(false)
    }

    @Test fun aFinishedReplyIsNotPulledToItsEnd() {
        openLongChat(MessageStatus.COMPLETED)
        drag(200f)
        jumpOffered(true)
        drag(-160f)
        jumpOffered(true)
    }

    private companion object { const val JUMP = "Jump to latest" }
}
