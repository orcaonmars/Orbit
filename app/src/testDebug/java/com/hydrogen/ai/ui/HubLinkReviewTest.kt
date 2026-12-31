package com.hydrogen.ai.ui

import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.HubModelLink
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HubLinkReviewTest {
    @get:Rule val compose = createNamedComposeRule()
    private val samples = SampleModels()
    private val link = "https://hf.co/${samples.repo}/blob/main/${samples.usual.filename}"
    private val queries = AtomicInteger()
    private val opened = AtomicReference<HubModelLink>()
    private val catalog = object : BrowserCatalog by samples {
        override fun search(query: String, maxParameters: Long): List<BrowserModel> {
            queries.incrementAndGet()
            return samples.search(query, maxParameters)
        }

        override fun files(link: HubModelLink): BrowserFiles {
            opened.set(link)
            return samples.files(link.repo)
        }
    }
    private fun show(input: String) {
        compose.setContent { HydrogenAITheme(darkTheme = false) { HuggingFaceBrowser(catalog, 3_000_000_000, input) {} } }
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun shareWaitsForExplicitReviewAndNeverBecomesASearchQuery() {
        show(link)
        compose.onNodeWithText("Review files on Hugging Face").assertIsDisplayed()
        assertEquals(0, queries.get())
        assertNull(opened.get())
        compose.onNodeWithText("Review files on Hugging Face").performClick()
        waitFor("Usual pick")
        assertEquals(HubModelLink.parse(link), opened.get())
        assertEquals(0, queries.get())
        assertNull(samples.download)
    }

    @Test fun aPasteWithAnUnexpectedHostOrQueryNeverLeavesTheField() {
        show(link)
        val field = compose.onNode(hasSetTextAction())
        for (invalid in listOf(link.replace("hf.co", "hf.co.invalid"), "$link?token=private", "http://hf.co/user/model")) {
            field.performTextReplacement(invalid)
            compose.onNodeWithText("Use an HTTPS", substring = true).assertIsDisplayed()
            compose.onNodeWithText("Review files on Hugging Face").assertDoesNotExist()
        }
        assertEquals(0, queries.get())
        assertNull(opened.get())
        field.performTextReplacement(link)
        compose.onNodeWithText("Review files on Hugging Face").performClick()
        waitFor("Usual pick")
        assertEquals(HubModelLink.parse(link), opened.get())
    }

    @Test fun eachSelectionNeedsItsOwnFitResult() {
        samples.details = {
            samples.files.copy(checkFit = { file, _ ->
                if (file == samples.usual) FitVerdict.WONT_FIT else FitVerdict.RUNS_WELL
            })
        }
        show(link)
        compose.onNodeWithText("Review files on Hugging Face").performClick()
        waitFor("Check fit")
        compose.onNodeWithText("Check fit").performClick()
        waitFor("Won’t fit")
        compose.onNode(hasText("Q3_K_S") and hasText("Fits this phone", substring = true)).assertExists()
        compose.onNodeWithText("· Won’t fit", substring = true).assertExists()
        compose.onNodeWithText("Download ", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Q3_K_S").performClick()
        compose.onNodeWithText("Check fit").performClick()
        waitFor("Download ")
        compose.onNodeWithText("Download ", substring = true).performClick()
        assertEquals(samples.small to null, samples.download)
    }
}
