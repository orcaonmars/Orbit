package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Suggested questions sit under the newest reply only. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h1000dp-xhdpi")
class FollowUpRowTest {
    @get:Rule val compose = createNamedComposeRule()

    // The third pair asks one of the suggestions, so its own row differs from the other two.
    private val suggestions = listOf("What’s an example?", "What am I missing?", "Why does that matter?")
    private val turns = listOf(
        "What does a tide table show?" to "The times and heights of high and low water at one place.",
        "Why are there two high tides a day?" to "The Moon pulls the near side more and the far side less, so water rises on both.",
        "What’s an example?" to "At Dover, high water comes about every 12 hours and 25 minutes."
    )
    private val chat = Conversation("tides", "Tides", 1, 2, messages = turns.flatMapIndexed { i, (ask, answer) ->
        listOf(
            ChatMessage("q$i", "turn$i", MessageRole.USER, ask, i * 2L),
            ChatMessage("a$i", "turn$i", MessageRole.ASSISTANT, answer, i * 2L + 1)
        )
    })
    private val ready = ChatUiState(isLoading = false, conversations = listOf(chat),
        activeConversationId = chat.id, readiness = ProviderReadiness(configured = true))

    private fun show(dark: Boolean = true, scale: Float = 1f, state: () -> ChatUiState) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                        ChatBodyContent(
                            modifier = Modifier.fillMaxSize(), speaker = rememberMessageSpeaker(), state = state(),
                            onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onRetryMessage = {}, onContinueMessage = {},
                            onShowVersion = { _, _ -> }, onCompare = {}, onBranch = {}, onLoadModels = {},
                            onDraftChange = {}, onFollowUp = {}, onEditMessage = {}, onSetSystemPrompt = { _, _ -> },
                            onAskPcAction = { _, _ -> }
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "follow-ups").apply { mkdirs() } } ?: return
        val view = (compose.onNode(isRoot()).fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun assertOneRow() {
        // All three replies are on the screen, so a row under an older one would be found.
        turns.forEach { compose.onNodeWithText(it.second, useUnmergedTree = true).assertIsDisplayed() }
        compose.onAllNodesWithText(suggestions[1]).assertCountEquals(1)
        compose.onAllNodesWithText(suggestions[2]).assertCountEquals(1)
    }

    @Test fun threeRepliesGiveOneRow() {
        show { ready }
        keep("dark-100")
        assertOneRow()
    }

    @Test fun oneRowInLight() {
        show(dark = false) { ready }
        keep("light-100")
        assertOneRow()
    }

    @Test fun oneRowWithLargerTextInDark() {
        show(scale = 1.3f) { ready }
        keep("dark-130")
        assertOneRow()
    }

    @Test fun oneRowWithLargerTextInLight() {
        show(dark = false, scale = 1.3f) { ready }
        keep("light-130")
        assertOneRow()
    }

    @Test fun writingHidesTheRowAndClearingBringsItBack() {
        val state = mutableStateOf(ready)
        show { state.value }
        assertOneRow()
        compose.runOnIdle { state.value = ready.copy(draftText = "And at Bristol") }
        compose.waitForIdle()
        suggestions.drop(1).forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        compose.runOnIdle { state.value = ready }
        compose.waitForIdle()
        assertOneRow()
    }
}
