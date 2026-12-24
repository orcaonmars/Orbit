package com.hydrogen.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.util.Size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.ui.diagram.DiagramDrawer
import com.hydrogen.ai.ui.diagram.DiagramJob
import com.hydrogen.ai.ui.diagram.LocalDiagramDrawer
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class DiagramViewerTest {
    @get:Rule val compose = createComposeRule()

    private val picture = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888)
    private val jobs = mutableListOf<DiagramJob>()
    private val drawer = object : DiagramDrawer {
        override fun ready(job: DiagramJob) = picture.also { jobs += job }
        override fun knownSize(job: DiagramJob) = Size(picture.width, picture.height)
        override suspend fun draw(context: Context, job: DiagramJob) = picture
    }

    private fun show(markdown: String) = compose.setContent {
        HydrogenAITheme { CompositionLocalProvider(LocalDiagramDrawer provides drawer) { MarkdownMessage(markdown) } }
    }

    @Test fun aTapOpensTheDrawingAndCloseBringsTheReplyBack() {
        show("```mermaid\nmindmap\n  root((Trip))\n```")
        val spoken = "Mind map. Source: mindmap\n  root((Trip))"
        compose.onNodeWithContentDescription(spoken).assertHasClickAction().performClick()
        // Once in the reply and once full screen, with the same words for a screen reader.
        compose.onAllNodesWithContentDescription(spoken).assertCountEquals(2)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onAllNodesWithContentDescription(spoken).assertCountEquals(1)
    }

    @Test fun aChartIsDrawnAsAChartAndKeepsItsSource() {
        val spec = "{\"mark\": \"bar\"}"
        show("```chart\n$spec\n```")
        compose.onNodeWithText("Chart").assertExists()
        compose.onNodeWithContentDescription("Chart. Source: $spec").assertExists()
        assertEquals(setOf(true to spec), jobs.map { it.chart to it.source }.toSet())
        compose.onNodeWithText("Show source").performClick()
        compose.onNodeWithText(spec).assertExists()
    }
}
