package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.content.ClipboardManager
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.SpendReceipt
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The newest reply keeps its buttons; a long press on any message opens a sheet with the same actions. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h1000dp-xhdpi")
class ReplyActionsTest {
    @get:Rule val compose = createNamedComposeRule()

    private val older = "The times and heights of high and low water at one place."
    private val linked = "See the [tide pages](https://example.com/tides) for your port."
    private val newest = "At Dover, high water comes about every 12 hours and 25 minutes."
    private val turns = listOf("What does a tide table show?" to older, "Where do I find one?" to linked, "Give me an example" to newest)
    private val chat = Conversation("tides", "Tides", 1, 2, messages = turns.flatMapIndexed { i, (ask, answer) ->
        listOf(
            ChatMessage("q$i", "turn$i", MessageRole.USER, ask, i * 2L),
            ChatMessage("a$i", "turn$i", MessageRole.ASSISTANT, answer, i * 2L + 1, modelId = "gemini-2.5-flash",
                spend = listOf(SpendReceipt("Google Gemini", input = 6_000, output = 1_200, estimatedNanoUsd = 4_000_000)),
                replyMs = 3_100)
        )
    })
    private val branched = mutableListOf<String>()
    private val retried = mutableListOf<String>()
    private val deleted = mutableListOf<String>()
    private lateinit var input: InputModeManager

    private fun show(dark: Boolean = true, scale: Float = 1f, chat: Conversation = this.chat) {
        RuntimeEnvironment.setFontScale(scale)
        val state = ChatUiState(isLoading = false, conversations = listOf(chat),
            activeConversationId = chat.id, readiness = ProviderReadiness(configured = true))
        compose.setContent {
            input = LocalInputModeManager.current
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                        ChatBodyContent(
                            modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = state,
                            onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = { retried += it }, onContinueMessage = {},
                            onShowVersion = { _, _ -> }, onCompare = {}, onBranch = { branched += it }, onLoadModels = {},
                            onDraftChange = {}, onEditMessage = {}, onDeleteMessage = { deleted += it }, onSetSystemPrompt = { _, _ -> },
                            onAskPcAction = { _, _ -> }
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "reply-actions").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** A reply that opens its menu with a long press. Your own messages also open theirs with a tap. */
    private val menuOnly = SemanticsMatcher("opens a menu with a long press only") {
        it.config.getOrElseNullable(SemanticsActions.OnLongClick) { null }?.label == "Message options" &&
            it.config.getOrElseNullable(SemanticsActions.OnClick) { null } == null
    }

    private fun hold(text: String) {
        compose.onNodeWithText(text, useUnmergedTree = true).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    /** The row answers with a check, then the menu closes by itself. */
    private fun copyFromMenu() {
        compose.onNodeWithText("Copy").performClick()
        compose.onNodeWithText("Copied").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_600)
        compose.waitForIdle()
        for (name in listOf("Copied", "Copy", "Read aloud")) compose.onNodeWithText(name).assertDoesNotExist()
        assertEquals("Only a failed copy needs a notice", null, latestNotice())
    }

    private fun assertOneRow() {
        compose.onNodeWithText(older, useUnmergedTree = true).assertIsDisplayed()
        for (name in listOf("Copy", "Try again", "More reply actions")) {
            compose.onAllNodesWithContentDescription(name).assertCountEquals(1)
            compose.onNodeWithContentDescription(name).assertHeightIsAtLeast(48.dp)
        }
        for (name in listOf("Read aloud", "Share")) compose.onAllNodesWithContentDescription(name).assertCountEquals(0)
        // Only the newest reply says what it took.
        compose.onAllNodesWithText("Gemini 2.5 Flash · 7,200 tokens · $0.004 · 3.1 s", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test fun onlyTheNewestReplyHasButtons() { show(); keep("dark-100"); assertOneRow() }
    @Test fun theSameInLight() { show(dark = false); keep("light-100"); assertOneRow() }
    @Test fun theSameWithLargerTextInDark() { show(scale = 1.3f); keep("dark-130"); assertOneRow() }
    @Test fun theSameWithLargerTextInLight() { show(dark = false, scale = 1.3f); keep("light-130"); assertOneRow() }

    /** Reduced motion is on here, so the dot is still and the word says what is happening. */
    private fun working(name: String, dark: Boolean, scale: Float) {
        show(dark, scale, chat.copy(messages = chat.messages.dropLast(1) + chat.messages.last()
            .copy(content = "", status = MessageStatus.DISPATCHED, spend = emptyList(), replyMs = null)))
        compose.mainClock.advanceTimeBy(1_100)
        keep(name)
        compose.onNodeWithContentDescription("Pagoda is thinking", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithText("3.1 s", substring = true, useUnmergedTree = true).assertCountEquals(0)
    }

    /** Half an answer stays, with a way to get the rest. */
    private fun stopped(name: String, dark: Boolean, scale: Float) {
        show(dark, scale, chat.copy(messages = chat.messages.dropLast(1) + chat.messages.last().copy(status = MessageStatus.CANCELLED)))
        keep(name)
        for (action in listOf("Continue", "Try again")) {
            compose.onNodeWithText(action).assertIsDisplayed().assertIsEnabled()
        }
    }

    @Test fun aStoppedReplyInDark() = stopped("stopped-dark-100", dark = true, scale = 1f)
    @Test fun aStoppedReplyInLight() = stopped("stopped-light-100", dark = false, scale = 1f)
    @Test fun aStoppedReplyWithLargerTextInDark() = stopped("stopped-dark-130", dark = true, scale = 1.3f)
    @Test fun aStoppedReplyWithLargerTextInLight() = stopped("stopped-light-130", dark = false, scale = 1.3f)

    @Test fun aReplyOnItsWayInDark() = working("working-dark-100", dark = true, scale = 1f)
    @Test fun aReplyOnItsWayInLight() = working("working-light-100", dark = false, scale = 1f)
    @Test fun aReplyOnItsWayWithLargerTextInDark() = working("working-dark-130", dark = true, scale = 1.3f)
    @Test fun aReplyOnItsWayWithLargerTextInLight() = working("working-light-130", dark = false, scale = 1.3f)

    @Test fun moreHoldsTheOtherActions() {
        show()
        compose.onNodeWithContentDescription("More reply actions").performClick()
        keep("more")
        for (name in listOf("Read aloud", "Share", "Share as image", "Ask another model", "Branch from here"))
            compose.onNodeWithText(name).assertIsDisplayed()
        compose.onNodeWithText("Branch from here").performClick()
        assertEquals(listOf("a2"), branched)
        compose.onNodeWithContentDescription("Try again").performClick()
        assertEquals(listOf("a2"), retried)
    }

    @Test fun aLongPressOnAnOlderReplyOpensItsActions() {
        show()
        hold(older)
        keep("menu")
        for (name in listOf("Copy", "Read aloud", "Share", "Share as image", "Branch from here", "Select text"))
            compose.onNodeWithText(name).performScrollTo().assertIsDisplayed()
        // These belong to the newest reply.
        for (name in listOf("Try again", "Ask another model")) compose.onNodeWithText(name).assertDoesNotExist()
        copyFromMenu()
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        assertEquals(older, clipboard.primaryClip!!.getItemAt(0).text.toString())
        hold(older)
        compose.onNodeWithText("Branch from here").performClick()
        assertEquals(listOf("a0"), branched)
    }

    @Test fun selectingTextLastsUntilDone() {
        show()
        hold(older)
        compose.onNodeWithText("Select text").performClick()
        compose.waitForIdle()
        // The long press now belongs to the text. (Pressing it here would need a real screen for the magnifier.)
        compose.onAllNodes(menuOnly).assertCountEquals(2)
        compose.onNodeWithText("Done selecting").performClick()
        compose.onAllNodes(menuOnly).assertCountEquals(3)
    }

    private fun sheetOf(name: String, dark: Boolean, scale: Float) {
        show(dark, scale)
        hold(newest)
        keep(name)
        for (row in listOf("Copy", "Select text", "Try again", "Read aloud", "Branch from here", "Share", "Delete"))
            compose.onNodeWithText(row).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    @Test fun theSheetInDark() = sheetOf("sheet-dark-100", dark = true, scale = 1f)
    @Test fun theSheetInLight() = sheetOf("sheet-light-100", dark = false, scale = 1f)
    @Test fun theSheetWithLargerTextInDark() = sheetOf("sheet-dark-130", dark = true, scale = 1.3f)
    @Test fun theSheetWithLargerTextInLight() = sheetOf("sheet-light-130", dark = false, scale = 1.3f)

    @Test fun aReplyWithMarkdownCanBeCopiedBothWays() {
        show()
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        fun copy(row: String): String {
            // The words with a link are a stop of their own, so the menu opens from the name above them.
            compose.onAllNodes(menuOnly)[1].performSemanticsAction(SemanticsActions.OnLongClick)
            compose.onNodeWithText(row).performClick()
            compose.onNodeWithText("Copied").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(1_600)
            compose.waitForIdle()
            return clipboard.primaryClip!!.getItemAt(0).text.toString()
        }
        assertEquals("See the tide pages (https://example.com/tides) for your port.", copy("Copy text"))
        assertEquals(linked, copy("Copy as Markdown"))
    }

    @Test fun deletingAsksFirstAndSaysWhatGoes() {
        show()
        hold(older)
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.onNodeWithText("Delete this reply?").assertIsDisplayed()
        compose.onNodeWithText("Your question stays. You can’t undo this.").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(emptyList<String>(), deleted)
        hold("Where do I find one?")
        keep("sheet-own")
        compose.onNodeWithText("Edit and resend").assertIsDisplayed()
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.onNodeWithText("Its reply is deleted too. You can’t undo this.").assertIsDisplayed()
        keep("delete")
        compose.onNodeWithText("Delete").performClick()
        assertEquals(listOf("q1"), deleted)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun screenReadersAndKeyboardsReachTheMenuToo() {
        show()
        val replies = compose.onAllNodes(menuOnly)
        replies.assertCountEquals(3)
        replies.fetchSemanticsNodes().forEach {
            assertTrue(it.config.getOrElseNullable(SemanticsProperties.ContentDescription) { null }.orEmpty().isNotEmpty())
        }
        replies.fetchSemanticsNodes().forEach { reply ->
            val actions = reply.config.getOrElseNullable(SemanticsActions.CustomActions) { null }.orEmpty().map { it.label }
            assertTrue(actions.toString(), actions.containsAll(listOf("Select text", "Read aloud", "Share", "Delete")))
        }
        replies[0].performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithText("Read aloud").assertIsDisplayed()
        copyFromMenu()
        compose.runOnIdle { input.requestInputMode(InputMode.Keyboard) }
        replies[1].performSemanticsAction(SemanticsActions.RequestFocus)
        replies[1].performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithText("Read aloud").assertIsDisplayed()
    }
}
