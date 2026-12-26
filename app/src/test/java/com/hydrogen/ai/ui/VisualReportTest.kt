package com.hydrogen.ai.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.webkit.WebViewFeature
import com.hydrogen.ai.model.ToolCallRecord
import com.hydrogen.ai.model.VisualSource
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.visual.VisualPage
import com.hydrogen.ai.ui.visual.VisualReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a visual's page may say, and how a visual looks where it can't run. The page itself runs in `visualDeviceTest`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp")
class VisualReportTest {
    @get:Rule val compose = createComposeRule()

    @Test fun anUnavailableProviderLeavesTheFirstAndLaterVisualsInSourceMode() {
        assertFalse(VisualPage.supportsVisuals { throw ExceptionInInitializerError("No WebView installed") })
        assertFalse(VisualPage.supportsVisuals { throw NoClassDefFoundError("WebView provider") })
        assertFalse(VisualPage.supportsVisuals { throw IllegalStateException("WebView is updating") })
    }

    @Test fun aVisualStillRequiresBothWebViewFeatures() {
        val required = setOf(WebViewFeature.DOCUMENT_START_SCRIPT, WebViewFeature.PROXY_OVERRIDE)
        for (missing in required) assertFalse(VisualPage.supportsVisuals { it != missing })
        assertTrue(VisualPage.supportsVisuals { it in required })
    }

    @Test fun aReportIsCheckedAndCutToSize() {
        assertEquals(VisualReport.Ready, VisualReport.read("""{"is":"ready"}"""))
        assertEquals(VisualReport.Height(720), VisualReport.read("""{"is":"height","height":9000}"""))
        assertEquals(VisualReport.Height(120), VisualReport.read("""{"is":"height","height":3}"""))
        assertEquals(VisualReport.Problem("a b", 0), VisualReport.read("""{"is":"problem","message":" a\n\u202eb ","line":-4}"""))
        assertEquals(500, (VisualReport.read("""{"is":"ask","text":"${"a".repeat(3_000)}"}""") as VisualReport.Ask).text.length)
        for (bad in listOf(null, "", "[]", "{}", """{"is":"height","height":-1}""", """{"is":"height","height":1e9}""", """{"is":"ask","text":"  "}""", """{"is":"open"}""")) {
            assertNull(bad, VisualReport.read(bad))
        }
    }

    @Test fun withoutAUsableWebViewTheCodeCanStillBeRead() {
        compose.setContent { HydrogenAITheme { MarkdownMessage("```html visual\n<title>Two boxes</title>\n```") } }
        compose.onNodeWithText("Two boxes").assertIsDisplayed()
        compose.onNodeWithText("Update Android System WebView to see this visual.").assertIsDisplayed()
        compose.onNodeWithText("Show source").performClick()
        compose.onNodeWithText("<title>Two boxes</title>").assertIsDisplayed()
    }

    @Test fun aVisualFromTheToolStandsInTheReplyUnderItsOwnTitle() {
        fun call(id: String, name: String, arguments: String, executed: Boolean = true, server: String? = null) =
            ToolCallRecord(id, name, arguments, executed = executed, answered = true, server = server)
        compose.setContent { HydrogenAITheme { androidx.compose.foundation.layout.Column {
            ToolsUsedNote(listOf(call("1", VisualSource.TOOL, "{}", executed = false),
                call("2", VisualSource.TOOL, """{"title":"Two boxes","html":"x"}"""), call("3", "echo", "{}", server = "Notes")))
        } } }
        compose.onNodeWithText("Two boxes").assertIsDisplayed()
        compose.onNodeWithText("echo (Notes)", substring = true).assertIsDisplayed()
        compose.onNodeWithText(VisualSource.TOOL, substring = true).assertDoesNotExist()
    }
}
