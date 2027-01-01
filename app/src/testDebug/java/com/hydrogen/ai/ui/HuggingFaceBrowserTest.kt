package com.hydrogen.ai.ui

import android.os.Looper
import android.text.format.Formatter
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HuggingFaceBrowserTest {
    @get:Rule val compose = createNamedComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val catalog = SampleModels()
    private val field get() = compose.onNode(hasSetTextAction())

    private fun show() {
        compose.setContent { HydrogenAITheme(darkTheme = true) { HuggingFaceBrowser(catalog, 3_000_000_000) {} } }
        waitFor(catalog.repo)
    }

    private fun waitFor(text: String) {
        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun text(label: String) = compose.onNodeWithText(label, substring = true)
    private fun choose(label: String) {
        val target = hasText(label, substring = true)
        val insideList = target and hasAnyAncestor(hasScrollToIndexAction())
        if (compose.onAllNodes(target).fetchSemanticsNodes().isEmpty() ||
            compose.onAllNodes(insideList).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(target)
        }
        compose.onNode(target).assertIsDisplayed().performClick()
    }

    @Test fun missingDeviceLimitDoesNotSearchOrOfferAnUnboundedLink() {
        val contacted = AtomicBoolean(false)
        catalog.lookup = { contacted.set(true); emptyList() }
        compose.setContent { HydrogenAITheme(darkTheme = true) { HuggingFaceBrowser(catalog, 0) {} } }
        text("Couldn’t check this phone’s model limit").assertIsDisplayed()
        text("Open on Hugging Face").assertDoesNotExist()
        assertFalse(contacted.get())
    }

    @Test fun totalAndLicenceStayVisibleWhenTheListIsLong() {
        catalog.details = {
            catalog.files.copy(variants = listOf(catalog.usual) + List(80) {
                catalog.small.copy(filename = "file-$it.gguf", label = "Choice $it")
            })
        }
        show()
        text(catalog.repo).performClick()
        waitFor("Usual pick")
        text("View Apache 2.0 licence").assertIsDisplayed()
        text("Download ").assertIsDisplayed()
        choose("Choice 79")
        text("View Apache 2.0 licence").assertIsDisplayed()
        text("Download ").assertIsDisplayed()
        choose("Download ")
        assertEquals("file-79.gguf", catalog.download?.first?.filename)
    }

    @Test
    @Config(qualifiers = "en-rUS-w640dp-h320dp-land-xhdpi")
    fun shortWindowCanScrollToBothFileChoicesAndActions() {
        compose.setContent {
            HydrogenAITheme(darkTheme = false) { ModelFilePicker(catalog.repo, catalog.files, {}, {}) }
        }
        choose("Q3_K_S")
        choose("Projector Q8")
        choose("View Apache 2.0 licence")
        choose("Download ")
        assertEquals(catalog.small to catalog.projectors.last(), catalog.download)
    }

    @Test fun webListOpensWithoutTheEmptySearchParameterRejectedByTheSite() {
        show()
        text("Open on Hugging Face").performClick()
        val uri = checkNotNull(shadowOf(app).nextStartedActivity.data)
        assertFalse("The website rejects search=", "search" in uri.queryParameterNames)
        assertEquals("gguf", uri.getQueryParameter("library"))
        assertEquals("downloads", uri.getQueryParameter("sort"))
        assertEquals("max:3000000000", uri.getQueryParameter("num_parameters"))
        assertEquals(listOf("false"), uri.getQueryParameters("gated"))
    }

    @Test fun webViewKeepsTheSearchAndPhoneLimitAndExcludesGatedRepos() {
        show()
        field.performTextReplacement("pine + fog & snow")
        text("Open on Hugging Face").performClick()
        val uri = checkNotNull(shadowOf(app).nextStartedActivity.data)
        assertEquals("https", uri.scheme)
        assertEquals("huggingface.co", uri.authority)
        assertEquals("/models", uri.path)
        assertEquals("gguf", uri.getQueryParameter("library"))
        assertEquals("downloads", uri.getQueryParameter("sort"))
        assertEquals("max:3000000000", uri.getQueryParameter("num_parameters"))
        assertEquals(listOf("false"), uri.getQueryParameters("gated"))
        assertEquals("pine + fog & snow", uri.getQueryParameter("search"))
    }

    @Test fun usualPickIsSelectedAndProjectorsAreOptional() {
        show()
        text(catalog.repo).performClick()
        waitFor("Usual pick")
        text("Q4_K_M · Usual pick").assertIsSelected()
        text("Q8_0").assertIsNotEnabled()
        choose("View Apache 2.0 licence")
        assertEquals(catalog.files.licencePage.toString(), shadowOf(app).nextStartedActivity.dataString)
        assertNull(catalog.download)
        choose("Download ")
        assertEquals(catalog.usual to null, catalog.download)
    }

    @Test fun changingTheQuantAndTogglingVisionPassesOnlyTheChosenFiles() {
        show()
        text(catalog.repo).performClick()
        waitFor("Usual pick")
        choose("Q3_K_S")
        choose("Projector F16")
        text(Formatter.formatFileSize(app, 1_600_000_000)).assertExists()
        choose("Projector F16")
        text(Formatter.formatFileSize(app, 1_120_000_000)).assertExists()
        choose("Projector Q8")
        text("Projector Q8").assertIsSelected()
        choose("Download ")
        assertEquals(catalog.small to catalog.projectors.last(), catalog.download)
    }

    @Test fun resultsAreDistinctAndOrderedByDownloads() {
        val single = BrowserModel("north/Alder-1B-GGUF", 1)
        catalog.lookup = { listOf(single, BrowserModel(catalog.repo, 812), BrowserModel(catalog.repo, 816)) }
        show()
        compose.onAllNodesWithText(catalog.repo).assertCountEquals(1)
        val first = text(catalog.repo).fetchSemanticsNode().boundsInRoot
        val second = text(single.repo).fetchSemanticsNode().boundsInRoot
        assertTrue(first.bottom <= second.top)
        compose.onNodeWithText("816 downloads").assertExists()
        compose.onNodeWithText("1 download").assertExists()
    }

    @Test fun whenTheUsualPickCannotRunTheFirstUsableFileIsSelected() {
        catalog.details = { catalog.files.copy(variants = listOf(catalog.usual.copy(allowed = false), catalog.small)) }
        show()
        text(catalog.repo).performClick()
        waitFor("Usual pick")
        text("Q4_K_M").assertIsNotEnabled()
        text("Q3_K_S").assertIsSelected()
        choose("Download ")
        assertEquals(catalog.small to null, catalog.download)
    }

    @Test fun twoFilesWithTheSameQuantizationCanBeDistinguished() {
        val other = catalog.usual.copy(filename = "Maple-compact.Q4_K_M.gguf")
        catalog.details = { catalog.files.copy(variants = listOf(catalog.usual, other), projectors = emptyList()) }
        show()
        text(catalog.repo).performClick()
        waitFor("Usual pick")
        text(catalog.usual.filename).assertExists()
        choose(other.filename)
        choose("Download ")
        assertEquals(other to null, catalog.download)
    }

    @Test fun conflictingRowsForOneFileCannotBeDownloaded() {
        catalog.details = { catalog.files.copy(variants = listOf(catalog.usual, catalog.usual.copy(bytes = 500))) }
        show()
        text(catalog.repo).performClick()
        waitFor("No GGUF files")
        text("Download ").assertDoesNotExist()
        assertNull(catalog.download)
    }

    @Test fun aProjectorAloneDoesNotEnableDownload() {
        catalog.details = { catalog.files.copy(variants = listOf(catalog.usual.copy(bytes = 0))) }
        show()
        text(catalog.repo).performClick()
        waitFor("No GGUF files")
        text("Download ").assertDoesNotExist()
        text("Projector Q8").assertDoesNotExist()
        choose("Browse other models")
        waitFor(catalog.repo)
        assertNull(catalog.download)
    }

    @Test fun goingBackKeepsTheQueryAndGatedDetailsHaveNoDownload() {
        catalog.details = { BrowserFiles.Gated }
        show()
        field.performTextReplacement("maple")
        waitFor(catalog.repo)
        text(catalog.repo).performClick()
        waitFor("Needs a Hugging Face account, not supported yet")
        text("Download ").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back to models").performClick()
        waitFor(catalog.repo)
        field.assertTextContains("maple")
        assertNull(catalog.download)
    }

    @Test fun failedFileRequestCanRetryInsideTheSelectedModel() {
        val first = AtomicBoolean(true)
        catalog.details = { repo ->
            assertEquals(catalog.repo, repo)
            if (first.getAndSet(false)) throw IOException("private request details")
            catalog.files
        }
        show()
        text(catalog.repo).performClick()
        waitFor("Try again")
        text("private request details").assertDoesNotExist()
        text("Download ").assertDoesNotExist()
        text("Try again").performClick()
        waitFor("Usual pick")
        text(catalog.repo).assertIsDisplayed()
        text("Q4_K_M").assertIsSelected()
        assertNull(catalog.download)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h780dp-xhdpi")
    fun accountNoticeAndReturnActionAreLocalized() {
        catalog.details = { BrowserFiles.Gated }
        show()
        text("在 Hugging Face 上打开").assertIsDisplayed()
        text(catalog.repo).performClick()
        waitFor("需要 Hugging Face 账号")
        text("浏览其他模型").assertIsDisplayed().performClick()
        waitFor(catalog.repo)
        text(catalog.repo).assertIsDisplayed()
    }

    @Test fun failedSearchKeepsInputAndRetryCanReturnAnEmptyList() {
        val fail = AtomicBoolean(true)
        catalog.lookup = { query ->
            if (query.isEmpty()) listOf(BrowserModel(catalog.repo, 50))
            else if (fail.getAndSet(false)) throw IOException("private transport details")
            else emptyList()
        }
        show()
        field.performTextReplacement("orchid")
        waitFor("Try again")
        text("private transport details").assertDoesNotExist()
        text("Try again").performClick()
        waitFor("Try a shorter name")
        field.assertTextContains("orchid")
    }

    @Test fun oldSearchCannotReplaceNewResults() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val returned = CountDownLatch(1)
        catalog.lookup = { query ->
            if (query == "old") {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                returned.countDown()
            }
            listOf(BrowserModel(if (query.isEmpty()) catalog.repo else "north/$query", 100))
        }
        show()
        try {
            field.performTextReplacement("old")
            compose.waitUntil(5_000) { entered.count == 0L }
            field.performTextReplacement("new")
            waitFor("north/new")
        } finally {
            release.countDown()
        }
        assertTrue(returned.await(5, TimeUnit.SECONDS))
        compose.waitForIdle()
        text("north/new").assertIsDisplayed()
        text("old").assertDoesNotExist()
    }

    @Test fun missingOrIneligibleFilesAndUntrustedLicenceLinksCannotLaunchDownloads() {
        catalog.details = { catalog.files.copy(variants = emptyList()) }
        show()
        text(catalog.repo).performClick()
        waitFor("No GGUF files")
        text("Download ").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back to models").performClick()
        catalog.details = { catalog.files.copy(licence = null, licencePage = URI("https://huggingface.co.invalid/")) }
        waitFor(catalog.repo)
        text(catalog.repo).performClick()
        waitFor("Check licence")
        choose("Check licence")
        waitFor("No browser could open")
        assertNull(shadowOf(app).nextStartedActivity)
        assertNull(catalog.download)
    }
}

internal class SampleModels : BrowserCatalog {
    val repo = "north/Maple-2B-GGUF"
    val usual = BrowserFile("Maple.Q4_K_M.gguf", "Q4_K_M", 1_480_000_000, "Fits this phone", "About 10 tokens/s", true)
    val small = BrowserFile("Maple.Q3_K_S.gguf", "Q3_K_S", 1_120_000_000, "Fits this phone", "About 13 tokens/s", true)
    val projectors = listOf(
        BrowserFile("vision-F16.gguf", "Projector F16", 480_000_000, "Fits this phone", "About 8 tokens/s", true),
        BrowserFile("vision-Q8.gguf", "Projector Q8", 250_000_000, "Fits this phone", "About 9 tokens/s", true)
    )
    var download: Pair<BrowserFile, BrowserFile?>? = null
    val files = BrowserFiles.Available(
        "revision", "Apache 2.0", URI("https://huggingface.co/$repo/blob/main/LICENSE"),
        listOf(small, usual, BrowserFile("Maple.Q8_0.gguf", "Q8_0", 2_500_000_000, "Too large", "About 4 tokens/s", false)),
        projectors
    ) { model, projector -> download = model to projector }
    var details: (String) -> BrowserFiles = { files }
    var lookup: (String) -> List<BrowserModel> = {
        listOf(BrowserModel(repo, 10824), BrowserModel("north/Alder-1B-GGUF", 6128), BrowserModel("east/Birch-2B-GGUF", 920))
    }

    override fun search(query: String, maxParameters: Long): List<BrowserModel> {
        val rows = lookup(query)
        check(maxParameters == 3_000_000_000)
        return rows
    }

    override fun webSearch(query: String, maxParameters: Long) =
        URI("https://huggingface.co/models?library=gguf&sort=downloads&num_parameters=max:$maxParameters" +
            "&search=" + URLEncoder.encode(query, "UTF-8"))

    override fun files(repo: String) = details(repo)
}
