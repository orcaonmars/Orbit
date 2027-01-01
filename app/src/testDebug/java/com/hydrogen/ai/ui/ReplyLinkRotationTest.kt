package com.hydrogen.ai.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.LinkAnnotation
import androidx.test.core.app.ActivityScenario
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class ReplyLinkRotationTest {
    @get:Rule val compose = createNamedEmptyComposeRule()

    @Test fun rotationKeepsTheExactDestinationUntilAChoiceAndNeverOpensItTwice() {
        val url = "https://sky.example/guide/friday?day=2"
        val opened = mutableListOf<String>()
        val handler = object : UriHandler {
            override fun openUri(uri: String) { opened.add(uri) }
        }
        ActivityScenario.launch(ComponentActivity::class.java).use { host ->
            fun show() = host.onActivity { activity ->
                activity.setContent {
                    HydrogenAITheme {
                        CompositionLocalProvider(LocalUriHandler provides handler) {
                            MarkdownMessage("[Viewing guide]($url)")
                        }
                    }
                }
            }
            fun tapLink() {
                val text = compose.onNodeWithText("Viewing guide", useUnmergedTree = true)
                    .fetchSemanticsNode().config[SemanticsProperties.Text].single()
                val link = text.getLinkAnnotations(0, text.length).single().item as LinkAnnotation.Url
                compose.runOnIdle { link.linkInteractionListener!!.onClick(link) }
                compose.onNodeWithText("Open sky.example?").assertIsDisplayed()
            }
            show()
            tapLink()
            host.recreate()
            show()
            compose.onNodeWithText("Open sky.example?").assertIsDisplayed()
            compose.onNodeWithText(url, substring = true).assertIsDisplayed()
            compose.onNodeWithText("Cancel").performClick()
            host.recreate()
            show()
            compose.onNodeWithText("Open sky.example?").assertDoesNotExist()
            assertEquals(emptyList<String>(), opened)
            tapLink()
            host.recreate()
            show()
            compose.onNodeWithText("Open").performClick()
            host.recreate()
            show()
            compose.onNodeWithText("Open sky.example?").assertDoesNotExist()
            assertEquals(listOf(url), opened)
        }
    }
}
