package com.hydrogen.ai.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ActivityScenario
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.WhatsNew
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import kotlinx.coroutines.cancel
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h568dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class DrawerKeyboardFocusTest {
    @get:Rule val compose = createNamedEmptyComposeRule()
    @get:Rule val session = TemporaryFolder()

    private val search = hasContentDescription("Search chats") and hasSetTextAction()
    private val searchField get() = compose.onNode(search)

    // Run three fresh activities/folders, not retries after a failure.
    @Test fun closedDrawerFocusPassOne() = verifyClosedDrawerFocus()
    @Test fun closedDrawerFocusPassTwo() = verifyClosedDrawerFocus()
    @Test fun closedDrawerFocusPassThree() = verifyClosedDrawerFocus()

    @Test fun openModalDrawerDoesNotTabIntoTheCoveredChat() = verifyClosedDrawerFocus(checkOpen = true)

    private data class Stop(val ids: Set<Int>, val focused: String, val searchFocused: Boolean, val searchDisplayed: Boolean)

    private fun stops(count: Int, reverse: Boolean = false): List<Stop> = (0..count).map { step ->
        if (step > 0) compose.onRoot().performKeyInput {
            if (reverse) keyDown(Key.ShiftLeft)
            pressKey(Key.Tab)
            if (reverse) keyUp(Key.ShiftLeft)
        }
        val focused = compose.onAllNodes(isFocused()).fetchSemanticsNodes()
        val description = focused.joinToString(",") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
                ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString()
                ?: "node-${node.id}"
        }
        Stop(focused.map { it.id }.toSet(), description, compose.onAllNodes(search and isFocused()).fetchSemanticsNodes().isNotEmpty(), searchField.isDisplayed())
    }

    private fun distinctFocusStops(stops: List<Stop>): Int =
        stops.map { it.focused }.filter { it.isNotBlank() }.distinct().size

    private fun verifyClosedDrawerFocus(checkOpen: Boolean = false) {
        lateinit var model: ChatViewModel
        lateinit var inputMode: InputModeManager
        var widthDp = 0f
        val felt = mutableListOf<HapticFeedbackType>()
        val recorder = object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) { felt.add(hapticFeedbackType) }
        }
        val backendCalls = AtomicInteger()
        val backend = object : ChatBackend {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): Nothing {
                backendCalls.incrementAndGet()
                error("Focus traversal must not check a provider")
            }
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
                backendCalls.incrementAndGet()
                error("Focus traversal must not send")
            }
        }
        ActivityScenario.launch(ComponentActivity::class.java).use { host ->
            host.onActivity { activity ->
                model = ChatViewModel(FileConversationStore(session.root), object : RelayConfigStore {
                    override fun loadConfig() = RelayConfig(baseUrl = "http://127.0.0.1:11434", modelId = "local-fixture")
                    override fun saveConfig(config: RelayConfig) = Unit
                }, InMemoryRelayCredentialStore(), backend)
                activity.setContent {
                    inputMode = LocalInputModeManager.current
                    widthDp = LocalWindowInfo.current.containerDpSize.width.value
                    HydrogenAITheme(darkTheme = true) { CompositionLocalProvider(LocalHapticFeedback provides recorder) { ChatScreen(model) } }
                }
            }
            try {
                compose.waitUntil("Chat history finished loading", 15_000) {
                    shadowOf(Looper.getMainLooper()).idle()
                    !model.uiState.value.isLoading
                }
                if (model.uiState.value.whatsNew) compose.onNodeWithText(WhatsNew.DONE).performClick()
                compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
                assertTrue("Expected compact phone width, got $widthDp", widthDp in 250f..360f)
                val opener = compose.onNodeWithContentDescription("Open conversations")
                opener.assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                val closed = stops(14)
                opener.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                val reversed = stops(14, reverse = true)
                assertTrue("Forward Tab did not move focus: $closed", distinctFocusStops(closed) >= 3)
                assertTrue("Reverse Tab did not move focus: $reversed", distinctFocusStops(reversed) >= 3)
                assertTrue("The initial drawer must stay closed", (closed + reversed).none { it.searchDisplayed })

                opener.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused().performKeyInput { pressKey(Key.Enter) }
                compose.waitUntil("Drawer search is on screen", 10_000) { searchField.isDisplayed() }
                assertEquals("Opening the drawer is one light tick", listOf(HapticFeedbackType.TextHandleMove), felt)
                if (checkOpen) {
                    // #182 covered the reverse direction: a closed drawer attracting focus.
                    // Start here from a real keyboard activation, without manually focusing the drawer first.
                    val coveredIds = (closed + reversed).flatMap { it.ids }.toSet()
                    val forward = stops(16).drop(1)
                    val backward = stops(16, reverse = true).drop(1)
                    val leaked = (forward + backward).filter { step -> step.ids.any { it in coveredIds } }
                    assertTrue("Focus escaped behind the open drawer: $leaked", leaked.isEmpty())
                    assertTrue("Tab must move between visible controls: $forward", distinctFocusStops(forward) >= 3)
                    assertTrue("Shift+Tab must move between visible controls: $backward", distinctFocusStops(backward) >= 3)
                    assertTrue("The visible drawer must receive focus: $forward", forward.any { it.searchFocused })
                }
                compose.onNode(hasContentDescription("New chat") and hasClickAction())
                    .assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                val opened = stops(8)
                assertTrue("The visible search must be reachable by Tab: $opened", opened.any { it.searchDisplayed && it.searchFocused })

                host.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                compose.waitUntil("Back closed the drawer", 10_000) { !searchField.isDisplayed() }
                if (checkOpen) {
                    opener.assertIsFocused()
                    val chatIds = (closed + reversed).flatMap { it.ids }.toSet()
                    val postClose = stops(14)
                    assertTrue("Back left focus in the closed drawer: $postClose",
                        postClose.all { step -> step.ids.all { it in chatIds } })
                }
                opener.assertIsDisplayed().performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
                assertTrue("The drawer reopened without activation", stops(3).none { it.searchDisplayed })
                assertEquals(0, backendCalls.get())

                // Guard for https://github.com/orcaonmars/Orbit/issues/182: the closed drawer's search never takes focus.
                assertTrue("Tab must not focus the hidden Search chats: $closed", closed.none { it.searchFocused })
                assertTrue("Shift+Tab must not focus the hidden Search chats: $reversed", reversed.none { it.searchFocused })
            } finally {
                model.viewModelScope.cancel()
            }
        }
    }
}
