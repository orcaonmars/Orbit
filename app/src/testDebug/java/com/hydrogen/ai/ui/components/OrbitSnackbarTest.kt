package com.hydrogen.ai.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.OrbitIndicator
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Short messages: one at a time, in the window people are looking at. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h240dp-xhdpi")
class OrbitSnackbarTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun gone(text: String) = compose.onAllNodesWithText(text).assertCountEquals(0)

    @Test fun messagesTakeTurnsForFourSecondsEach() {
        compose.setContent { HydrogenAITheme { Box(Modifier.fillMaxSize()) { OrbitSnackbarHost() } } }
        compose.runOnIdle {
            OrbitNotices.show("Saved")
            OrbitNotices.show("Saved")
            OrbitNotices.show(R.string.markdown_copy_failed)
        }
        compose.onNodeWithText("Saved").assertIsDisplayed()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
            .and(hasAnyDescendant(hasText("Saved"))), useUnmergedTree = true).assertExists()
        compose.mainClock.advanceTimeBy(3_500)
        compose.onNodeWithText("Saved").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(1_000)
        gone("Saved")
        assertEquals(R.string.markdown_copy_failed, OrbitNotices.waiting.value.single().textId)
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals(0, OrbitNotices.waiting.value.size)
    }

    @Test fun onlyTheWindowOnTopShowsAMessage() {
        var sheet by mutableStateOf(true)
        compose.setContent {
            HydrogenAITheme {
                Column {
                    Box { OrbitSnackbarHost() }
                    if (sheet) OrbitNoticesOver { Text("Sheet", Modifier.fillMaxSize()) }
                }
            }
        }
        compose.runOnIdle { OrbitNotices.show("Provider deleted") }
        compose.onAllNodesWithText("Provider deleted").assertCountEquals(1)
        assertEquals(2, compose.runOnIdle { OrbitNotices.hosts.size })
        // The sheet closes before the four seconds are over: the chat shows the message instead.
        compose.runOnIdle { sheet = false }
        compose.onNodeWithText("Provider deleted").assertIsDisplayed()
        assertEquals(1, compose.runOnIdle { OrbitNotices.hosts.size })
    }

    @Test fun aMessageStaysBehindASheetThatOpensAfterIt() {
        var sheet by mutableStateOf(false)
        compose.setContent {
            HydrogenAITheme {
                Column {
                    Box(Modifier.testTag("chat")) { OrbitSnackbarHost() }
                    if (sheet) OrbitNoticesOver(Modifier.testTag("sheet")) { Text("Sheet", Modifier.fillMaxSize()) }
                }
            }
        }
        compose.runOnIdle { OrbitNotices.show("Chat saved") }
        compose.onNodeWithText("Chat saved").assertIsDisplayed()
        compose.runOnIdle { sheet = true }
        compose.onNode(hasText("Chat saved") and hasAnyAncestor(hasTestTag("chat"))).assertExists()
        compose.onAllNodesWithText("Chat saved").assertCountEquals(1)
        // The next message belongs to the sheet.
        compose.runOnIdle { OrbitNotices.show("Provider deleted") }
        compose.mainClock.advanceTimeBy(5_000)
        compose.onNode(hasText("Provider deleted") and hasAnyAncestor(hasTestTag("sheet"))).assertExists()
    }

    @Test fun aMessageWaitsWhileOrbitIsInTheBackground() {
        val owner = object : LifecycleOwner { override val lifecycle = LifecycleRegistry(this) }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.STARTED }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) { HydrogenAITheme { Box { OrbitSnackbarHost() } } }
        }
        compose.runOnIdle { OrbitNotices.show("Chats backed up.") }
        compose.mainClock.advanceTimeBy(60_000)
        assertEquals(1, OrbitNotices.waiting.value.size)
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.mainClock.advanceTimeBy(5_000)
        assertEquals(0, OrbitNotices.waiting.value.size)
    }

    @Test fun aMessageCanOfferOneAction() {
        var undone = 0
        compose.setContent { HydrogenAITheme { Box { OrbitSnackbarHost() } } }
        compose.runOnIdle { OrbitNotices.show("Chat deleted", OrbitNoticeAction("Undo") { undone++ }) }
        compose.onNodeWithText("Undo").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertEquals(1, undone) }
        gone("Chat deleted")
    }

    private fun looks(dark: Boolean, scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                Scaffold(snackbarHost = { OrbitSnackbarHost() }) { room ->
                    Column(Modifier.fillMaxSize().background(OrbitTheme.colors.bg).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OrbitIndicator(spinning = false, size = 24.dp)
                        OrbitProgressRing({ 0.4f }, Modifier.size(40.dp))
                    }
                    room.calculateTopPadding()
                }
            }
        }
        val text = "Couldn't save and verify this backup. Try another place."
        compose.runOnIdle { OrbitNotices.show(text, OrbitNoticeAction("Try again") {}) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText(text).assertIsDisplayed()
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "notices").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "notice-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}.png").outputStream()
                .use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    @Test fun looksDark() = looks(true, 1f)
    @Test fun looksLight() = looks(false, 1f)
    @Test fun looksDarkLarger() = looks(true, 1.3f)
    @Test fun looksLightLarger() = looks(false, 1.3f)
}
