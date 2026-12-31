package com.hydrogen.ai.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.HubModelLink
import com.hydrogen.ai.model.offline.PhoneModelRating
import com.hydrogen.ai.model.offline.PhoneWordSpeed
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

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h400dp-xhdpi")
    fun aLongSharedPathCanBeReviewedOnAShortScreen() {
        val file = "snapshots/portable-multilingual-checkpoints/".repeat(22) + samples.usual.filename
        val url = "https://hf.co/${samples.repo}/blob/main/$file"
        show(url)
        val review = compose.onNodeWithText("Review files on Hugging Face")
        review.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val bounds = review.getUnclippedBoundsInRoot()
        assertEquals(bounds.height, review.getBoundsInRoot().height)
        val details = compose.onNode(hasScrollAction() and hasAnyDescendant(hasText(file)))
        val vertical = details.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(vertical.maxValue() > 0f)
        details.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, vertical.maxValue()) }
        assertTrue(compose.onNodeWithText(file).getUnclippedBoundsInRoot().bottom <= bounds.top)
        assertEquals(bounds, review.getUnclippedBoundsInRoot())
        assertNull(opened.get())
        review.performClick()
        waitFor("Usual pick")
        assertEquals(HubModelLink.parse(url), opened.get())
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

    @Test fun rowsShowTheSuppliedPhoneRatingWithoutConvertingUnits() {
        val measured = PhoneModelRating(PhoneWordSpeed(6.0, measured = true), quality = 4)
        samples.details = {
            samples.files.copy(variants = listOf(samples.usual.copy(speed = "", rating = measured)), projectors = emptyList())
        }
        show(link)
        compose.onNodeWithText("Review files on Hugging Face").performClick()
        waitFor("Measured on this phone")
        compose.onNodeWithText("6 words/s", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Quality: 4/5 (estimated)").assertIsDisplayed()
        compose.onNodeWithText("tokens/s", substring = true).assertDoesNotExist()
    }

    @Test fun anUnratedFileShowsOnlyItsFitAlongsideTheSize() {
        samples.details = {
            samples.files.copy(variants = listOf(samples.usual.copy(speed = "", rating = null)), projectors = emptyList())
        }
        show(link)
        compose.onNodeWithText("Review files on Hugging Face").performClick()
        waitFor("Fits this phone")
        compose.onNodeWithText("Fits this phone", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Speed:", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Quality:", substring = true).assertDoesNotExist()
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
