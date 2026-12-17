package com.hydrogen.ai.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class PageArrivalTest {
    @get:Rule val compose = createComposeRule()
    private val reduced = mutableStateOf(false)
    private val page = mutableStateOf("first")
    private lateinit var layer: Modifier
    private lateinit var inputMode: InputModeManager
    private var clicks = 0

    private fun openChat(motionOff: Boolean = false) {
        reduced.value = motionOff
        compose.atLargeType {
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced.value)) {
                layer = Modifier.orbitArrival(page.value)
                LazyColumn(Modifier.fillMaxWidth().then(layer)) {
                    item { Button(onClick = { clicks++ }) { Text("Copy reply") } }
                    items(12) { Text("Message ${it + 1}") }
                }
            }
        }
    }

    // Deliver writes through Android's looper before stepping the paused Compose clock.
    private fun change(ms: Long = 32, change: () -> Unit = {}) {
        compose.runOnIdle(change)
        compose.runOnUiThread { Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(ms)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun reEnablingMotionDoesNotReplayASettledChatOrChangeItsFocusedAction() {
        openChat()
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        val copy = compose.onNodeWithText("Copy reply")
        copy.performSemanticsAction(SemanticsActions.RequestFocus).assertIsFocused()
        val original = copy.fetchSemanticsNode().id
        compose.mainClock.autoAdvance = false

        change(600)
        compose.runOnIdle { assertSame(Modifier, layer) }
        change { reduced.value = true }
        change { reduced.value = false }
        compose.runOnIdle { assertSame("An already open page must not fade again", Modifier, layer) }
        assertEquals(original, copy.assertIsFocused().assertIsDisplayed().fetchSemanticsNode().id)
        copy.performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test fun motionStaysOffForTheCurrentPageButANewPageCanStillEnter() {
        openChat(motionOff = true)
        compose.mainClock.autoAdvance = false
        change { reduced.value = false }
        compose.runOnIdle { assertSame("A page opened without motion stays put", Modifier, layer) }

        change { page.value = "second" }
        compose.runOnIdle { assertNotSame("An actual page change still enters", Modifier, layer) }
        change { reduced.value = true }
        compose.runOnIdle { assertSame("Disable motion during the fade", Modifier, layer) }
        change { reduced.value = false }
        compose.runOnIdle { assertSame("Do not resume the interrupted fade", Modifier, layer) }

        change { page.value = "third" }
        compose.runOnIdle { assertNotSame(Modifier, layer) }
        change(600)
        compose.runOnIdle { assertSame(Modifier, layer) }
    }
}
