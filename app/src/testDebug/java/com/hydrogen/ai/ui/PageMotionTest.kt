package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pages, the start screen and new paragraphs move, and what is leaving can't be used on its way out. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class PageMotionTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun advance(ms: Long) {
        compose.runOnUiThread { Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(ms)
    }

    private fun picture(): Bitmap {
        val view = (compose.onNode(isRoot()).fetchSemanticsNode().root as ViewRootForTest).view.rootView
        return compose.runOnUiThread {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
    }

    /** How strongly the row of pixels from [top] to [bottom] differs from the background. */
    private fun ink(picture: Bitmap, top: Int, bottom: Int): Int {
        val back = picture.getPixel(picture.width - 1, picture.height - 1)
        return (top until bottom).maxOf { y ->
            (0 until picture.width).maxOf { x -> kotlin.math.abs(android.graphics.Color.red(picture.getPixel(x, y)) - android.graphics.Color.red(back)) }
        }
    }

    private fun content(reduced: Boolean = false, body: @androidx.compose.runtime.Composable () -> Unit) = compose.setContent {
        HydrogenAITheme(darkTheme = true) {
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced)) {
                Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text, content = body)
            }
        }
    }

    private fun drawer(reduced: Boolean) {
        val kept = Conversation("a", "Tide pools", 1, 2, messages = listOf(ChatMessage("m", "t", MessageRole.USER, "Hi", 1)))
        val old = kept.copy(id = "b", title = "Old trip", archived = true)
        val view = mutableStateOf(DrawerView.MAIN)
        content(reduced) {
            ConversationDrawerContent(
                state = ChatUiState(isLoading = false, conversations = listOf(kept, old), readiness = ProviderReadiness(configured = true)),
                view = view.value, backEnabled = true, onViewChange = { view.value = it }, onNewChat = {}, onNewChatInProject = {},
                onSelect = {}, onDelete = {}, onRename = { _, _ -> }, onTogglePin = {}, onArchive = { _, _ -> },
                onMoveToProject = { _, _ -> }, onEditProject = {}, onNewProject = {}, onRetryProjects = {}, onOpenSettings = {}
            )
        }
        compose.onNodeWithText("Tide pools").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Archived chats").performClick()
        advance(60)
        // Only the page that is arriving can be read or used.
        compose.onNodeWithText("Tide pools").assertDoesNotExist()
        compose.onNodeWithText("Old trip").assertExists()
        advance(400)
        compose.onNodeWithText("Old trip").assertIsDisplayed()
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { view.value = "project:gone" }
        compose.waitForIdle()
        // A project that no longer exists falls back to all chats.
        compose.runOnIdle { assertEquals(DrawerView.MAIN, view.value) }
        compose.onNodeWithText("Tide pools").assertIsDisplayed()
        compose.onNodeWithText("Old trip").assertDoesNotExist()
    }

    @Test fun aDrawerPageLeavesWithoutBeingUsable() = drawer(reduced = false)
    @Test fun aDrawerPageChangesAtOnceWithReducedMotion() = drawer(reduced = true)

    @Test fun theStartScreenLeavesAsTheFirstTurnArrives() {
        val empty = Conversation("a", "New chat", 1, 1)
        val sent = empty.copy(messages = listOf(
            ChatMessage("q", "t", MessageRole.USER, "What is a tide table?", 1),
            ChatMessage("r", "t", MessageRole.ASSISTANT, "", 2, status = MessageStatus.DISPATCHED)
        ))
        val chat = mutableStateOf(empty)
        content {
            ChatBodyContent(
                modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(),
                state = ChatUiState(isLoading = false, conversations = listOf(chat.value), activeConversationId = "a",
                    isSending = chat.value.messages.isNotEmpty(), readiness = ProviderReadiness(configured = true)),
                onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {}, onContinueMessage = {}, onShowVersion = { _, _ -> },
                onCompare = {}, onBranch = {}, onLoadModels = {}, onDraftChange = {}, onEditMessage = {},
                onSetSystemPrompt = { _, _ -> }, onAskPcAction = { _, _ -> }
            )
        }
        compose.onAllNodesWithTag("emptyChatMark").assertCountEquals(1)
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { chat.value = sent }
        advance(48)
        compose.onAllNodesWithTag("emptyChatMark").assertCountEquals(0)
        compose.onNodeWithText("What is a tide table?", useUnmergedTree = true).assertExists()
        advance(1_000)
        compose.onNodeWithText("What is a tide table?", useUnmergedTree = true).assertIsDisplayed()
    }

    private fun writing(second: String): List<Int> {
        val text = mutableStateOf("First words.")
        content { MarkdownMessage(text.value, writing = true) }
        compose.mainClock.autoAdvance = false
        val first = compose.onNodeWithText("First words.").fetchSemanticsNode().boundsInRoot.bottom.toInt()
        compose.runOnUiThread { text.value = "First words.\n\n$second" }
        advance(16)
        val early = ink(picture(), first + 2, 200)
        assertTrue("The first paragraph blinked", ink(picture(), 0, first) > 150)
        advance(300)
        val late = ink(picture(), first + 2, 200)
        // More words in a paragraph that is already there do not fade it again.
        compose.runOnUiThread { text.value += " And more." }
        advance(16)
        return listOf(early, late, ink(picture(), first + 2, 200))
    }

    @Test fun aNewParagraphFadesInOnce() {
        val (early, late, longer) = writing("Second words.")
        assertTrue("$early then $late", early < late / 2)
        assertTrue("It faded again: $longer after $late", longer > late * 9 / 10)
    }

    @Test fun codeAppearsAtOnce() {
        val (early, late) = writing("```\nval a = 1\n```")
        assertTrue("$early then $late", early > late * 9 / 10)
    }
}
