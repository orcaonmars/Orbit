package com.hydrogen.ai.ui

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.diagram.DiagramDrawer
import com.hydrogen.ai.ui.diagram.DiagramJob
import com.hydrogen.ai.ui.diagram.LocalDiagramDrawer
import com.hydrogen.ai.ui.math.MathDrawings
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The card around a diagram. This runtime has no WebView, so a stand-in draws; DiagramInstrumentation covers the real one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DiagramCardTest {
    @get:Rule val compose = createNamedComposeRule()

    private class StandIn(private val picture: Bitmap?) : DiagramDrawer {
        val asked = mutableListOf<DiagramJob>()
        val go = CompletableDeferred<Unit>()
        override fun ready(job: DiagramJob): Bitmap? = null
        override fun knownSize(job: DiagramJob): Size? = null
        override suspend fun draw(context: Context, job: DiagramJob): Bitmap? {
            asked += job
            go.await()
            return picture
        }
    }

    private fun picture(width: Int) = Bitmap.createBitmap(width, 120, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawRect(10f, 10f, width - 10f, 110f, Paint().apply { color = Color.RED })
    }

    private val reply = mutableStateOf("Look:\n\n$BLOCK\n\nThe end.")

    private fun show(drawer: DiagramDrawer, dark: Boolean = false, scale: Float = 1f) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDiagramDrawer provides drawer) {
                    Surface(color = OrbitTheme.colors.bg) { Box(Modifier.padding(16.dp)) { MarkdownMessage(reply.value) } }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Not a touch: this runtime can't close the magnifier of selectable text, which a touch brings up. */
    private fun press(label: String) {
        compose.onNodeWithText(label).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    @Test fun theSourceShowsFirstAndThenTheDiagram() {
        val drawer = StandIn(picture(200))
        show(drawer)
        compose.onNodeWithText("A --> B", substring = true).assertIsDisplayed()
        compose.onNodeWithText("mermaid").assertIsDisplayed()
        drawer.go.complete(Unit)
        compose.waitForIdle()
        compose.onNodeWithText("Flowchart").assertIsDisplayed()
        compose.onNodeWithContentDescription("Flowchart. Source: $SOURCE").assertIsDisplayed()
        press("Show source")
        compose.onNodeWithText("A --> B", substring = true).assertIsDisplayed()
        press("Show diagram")
        compose.onNodeWithContentDescription("Flowchart. Source: $SOURCE").assertIsDisplayed()
        assertEquals(1, drawer.asked.size)
    }

    @Test fun copyKeepsTheSource() {
        show(StandIn(picture(200)).also { it.go.complete(Unit) })
        press("Copy")
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        assertEquals(SOURCE, clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test fun oneThatCantBeDrawnStaysCode() {
        show(StandIn(null).also { it.go.complete(Unit) })
        compose.onNodeWithText("A --> B", substring = true).assertIsDisplayed()
        compose.onNodeWithText("mermaid").assertIsDisplayed()
        compose.onNodeWithText("The end.").assertIsDisplayed()
        compose.onNodeWithText("Show source").assertDoesNotExist()
    }

    @Test fun nothingIsDrawnUntilTheBlockIsClosed() {
        reply.value = "Look:\n\n```mermaid\ngraph TD\n  A --"
        val drawer = StandIn(picture(200)).also { it.go.complete(Unit) }
        show(drawer)
        assertTrue(drawer.asked.isEmpty())
        compose.runOnIdle { reply.value = "Look:\n\n$BLOCK" }
        compose.waitForIdle()
        assertEquals(listOf(SOURCE), drawer.asked.map { it.source })
    }

    @Test fun aWideDiagramScrollsAndLargeTextAsksForALargerPicture() {
        val drawer = StandIn(picture(900)).also { it.go.complete(Unit) }
        show(drawer, dark = true, scale = 2f)
        compose.onNodeWithContentDescription("Flowchart. Source: $SOURCE").assertExists()
        compose.onNode(hasScrollAction()).assertExists()
        assertEquals(2f, drawer.asked.single().zoom)
        assertTrue(drawer.asked.single().colors.dark)
    }

    @Test fun manyFormulasAreDrawnInTheBackgroundAndThenShown() {
        val usual = MathDrawings.mainThreadNanos
        MathDrawings.mainThreadNanos = -1
        try {
            // A size no other test uses, so nothing is known yet.
            reply.value = "Wide \$a_1 + a_2 + a_3 + a_4 + a_5 + a_6 + a_7 + a_8 + a_9 + a_{10} + a_{11} + a_{12}\$"
            show(StandIn(null), scale = 1.35f)
            // Its source wraps like text. Once drawn it is one row that scrolls.
            compose.waitUntil(10_000) { compose.onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() }
        } finally {
            MathDrawings.mainThreadNanos = usual
        }
    }

    private companion object {
        const val SOURCE = "graph TD\n  A --> B"
        const val BLOCK = "```mermaid\n$SOURCE\n```"
    }
}
