package com.hydrogen.ai.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import com.hydrogen.ai.MainActivity
import com.hydrogen.ai.desktop.DeskFix
import com.hydrogen.ai.model.download.ModelDownload
import com.hydrogen.ai.model.download.PhoneDownloadWorker
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.GgufHeader
import com.hydrogen.ai.model.offline.HubModelLink
import com.hydrogen.ai.network.catalog.HubServices
import com.hydrogen.ai.network.catalog.HuggingFaceCatalog
import java.net.URI
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PhoneHubCatalogTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val repo = "demo/Alder-GGUF"
    private val rev = "b1".repeat(20)
    private val main = "a2".repeat(32)
    private val mm = "c4".repeat(32)
    private val requests = mutableListOf<URI>()
    private var download: ModelDownload? = null
    private val memory = BrowserMemory(6_000_000_000, 2_000_000_000, false)

    private fun sibling(name: String, sha: String) =
        """{"rfilename":"$name","size":4000,"lfs":{"size":4000,"sha256":"$sha"}}"""
    private val row = sibling("small-Q4_K_M.gguf", main)
    private val vision = sibling("mmproj-F16.gguf", mm)
    private fun page(gated: String = "false", files: String = "$row,$vision", revision: String = rev) =
        """{"id":"$repo","downloads":80,"tags":["gguf"],"private":false,"gated":$gated,"sha":"$revision",
           "gguf":{"total":90000000},"cardData":{"license":"mit"},"siblings":[$files]}"""
    private fun catalog(body: String = page(), free: Long = 8_000_000_000): PhoneHubCatalog {
        val service = HuggingFaceCatalog({ uri ->
            requests += uri
            if (uri.path == "/api/models") "[$body]" else body
        })
        return PhoneHubCatalog(ctx, { memory }, HubServices(catalog = service), { free }) { download = it }
    }

    private fun share(raw: String) = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Model page").putExtra(Intent.EXTRA_TEXT, raw)

    @Test fun linksAndScreenshotsStayWithTheirOwnShareTargets() {
        val link = "https://hf.co/$repo"
        val normal = share(link).setClass(ctx, MainActivity::class.java)
        assertEquals(link, sharedModelLink(normal))
        assertNull(DeskFix.shared(normal, ctx.packageName))

        val fix = share(link).setClassName(ctx, DeskFix.ENTRY)
        assertNull(sharedModelLink(fix))
        assertNull(DeskFix.shared(fix, ctx.packageName))
        val image = Uri.parse("content://screens.example/captures/42")
        fix.setType("image/png").putExtra(Intent.EXTRA_STREAM, image)
        assertEquals(image.toString(), DeskFix.shared(fix, ctx.packageName))
        assertNull(sharedModelLink(fix))
    }

    @Test fun sharesAcceptOnlyAnExactModelLinkWithoutAttachments() {
        val short = "https://hf.co/$repo"
        val file = "https://huggingface.co/$repo/resolve/main/small-Q4_K_M.gguf?download=true"
        for (link in listOf(short, file)) assertEquals(link, sharedModelLink(share(link)))
        for (value in listOf("A regular note", "See $short", "$short and more", "http://hf.co/$repo",
            "https://hf.co.example/$repo", "https://hf.co@elsewhere.org/$repo",
            "https://hf.co/$repo/blob/main/..%2Fhidden.gguf", "$short?token=private")) {
            assertNull(sharedModelLink(share(value)))
        }
        val uri = Uri.parse("content://source/photo")
        assertNull(sharedModelLink(share(short).putExtra(Intent.EXTRA_STREAM, uri)))
        assertNull(sharedModelLink(share(short).apply { clipData = ClipData.newRawUri("attachment", uri) }))
        assertEquals(short, sharedModelLink(share(short).apply { clipData = ClipData.newPlainText("link", short) }))
        assertNull(sharedModelLink(share(short).apply { clipData = ClipData.newPlainText("note", "unrelated note") }))
        assertNull(sharedModelLink(share(short).setAction(Intent.ACTION_SEND_MULTIPLE)))
        assertNull(sharedModelLink(share(short).setType("image/png")))
    }

    @Test fun searchAndFileSelectionKeepTheSameBudgetRevisionAndDigest() {
        val browser = catalog()
        assertEquals(listOf(BrowserModel(repo, 80)), browser.search("Alder", browser.limit))
        assertTrue(requests.single().query.contains("num_parameters=max:${browser.limit}"))
        val link = requireNotNull(HubModelLink.parse("https://hf.co/$repo/blob/$rev/small-Q4_K_M.gguf"))
        val files = browser.files(link) as BrowserFiles.Available
        assertEquals("/api/models/$repo/revision/$rev", requests.last().path)
        assertEquals(rev, files.revision)
        assertEquals("mit", files.licence)
        assertEquals("Q4_K_M", files.variants.single().label)
        assertTrue(files.variants.single().selectable)
        assertNotNull(files.variants.single().rating)
        assertNull(files.projectors.single().rating)
        assertNull(download)
        files.onDownload(files.variants.single(), files.projectors.single())
        val plan = requireNotNull(download)
        assertEquals(main, plan.model.sha256)
        assertEquals(mm, plan.vision?.sha256)
        assertEquals(rev, plan.model.revision)
        assertEquals(8000L, plan.bytes)
        val work = PhoneDownloadWorker.request(plan.model, "main", true, plan).workSpec.input
        assertEquals(plan, PhoneDownloadWorker.selection(work, plan.model))
        assertEquals(2, requests.size)
    }

    @Test fun aMovedPinMissingPathDuplicateOrGateCannotSelectAnotherFile() {
        val link = HubModelLink(repo, rev, "small-Q4_K_M.gguf")
        assertSame(BrowserFiles.Unavailable, catalog(page(revision = "f".repeat(40))).files(link))
        assertSame(BrowserFiles.Unavailable, catalog().files(link.copy(file = "missing.gguf")))
        assertSame(BrowserFiles.Unavailable, catalog(page(files = "$row,$row")).files(link))
        assertSame(BrowserFiles.Gated, catalog(page(gated = "\"manual\"")).files(link))
        assertSame(BrowserFiles.Unavailable, catalog(page().replace("\"private\":false","\"private\":true")).files(link))
        assertNull(download)
    }

    @Test fun legacyLinksAndSpacesKeepTheExactCatalogPath() {
        val name = "Alder"
        val file = "q/Alder small-Q4_K_M.gguf"
        val browser = catalog(page(files = sibling(file, main)).replace(repo, name))
        val url = "https://hf.co/$name/resolve/main/q/Alder%20small-Q4_K_M.gguf"
        val link = requireNotNull(HubModelLink.parse(requireNotNull(sharedModelLink(share(url)))))
        assertEquals(listOf(BrowserModel(name, 80)), browser.search(name, browser.limit))
        val files = browser.files(link) as BrowserFiles.Available
        assertEquals("/api/models/Alder/revision/main", requests.last().path)
        assertEquals(file, files.variants.single().filename)
        files.onDownload(files.variants.single(), null)
        assertEquals("https://huggingface.co/Alder/resolve/$rev/q/Alder%20small-Q4_K_M.gguf",
            requireNotNull(download).model.url.toExternalForm())
    }

    @Test fun specialRoutesAndEncodedControlCharactersStayOutOfDownloads() {
        val browser = catalog()
        for (name in listOf("datasets", "spaces/test", "api", "models", "a/b/c", "bad.git")) {
            assertSame(BrowserFiles.Unavailable, browser.files(name))
        }
        assertTrue(requests.isEmpty())
        for (file in listOf("../file.gguf", "a%2fb.gguf", "name?x.gguf", "x#y.gguf", "a /b.gguf", " a.gguf", "a\nb.gguf")) {
            assertThrows(IllegalArgumentException::class.java) {
                com.hydrogen.ai.model.download.ModelFileRef("demo", rev, file, 4000, main)
            }
        }
        assertNull(download)
    }

    @Test fun aRenamedCopyOfTheModelCannotBeSelectedAsItsOwnProjector() {
        val browser = catalog(page(files = "$row,${sibling("mmproj-F16.gguf", main)}"))
        val files = browser.files(repo) as BrowserFiles.Available
        assertTrue(files.projectors.isEmpty())
        assertSame(BrowserFiles.Unavailable, browser.files(HubModelLink(repo, rev, "mmproj-F16.gguf")))
        assertNull(download)
        files.onDownload(files.variants.single(), null)
        assertEquals(main, download?.model?.sha256)
        assertNull(download?.vision)
    }

    @Test fun theDiskMarginAppliesToTheSelectedFilesTogetherBeforePreview() {
        val insufficient = catalog(free = 1_000_003_999).files(repo) as BrowserFiles.Available
        assertFalse(insufficient.variants.single().selectable)
        val single = catalog(free = 1_000_004_000).files(repo) as BrowserFiles.Available
        val model = single.variants.single()
        assertTrue(model.selectable)
        assertEquals(FitVerdict.WONT_FIT, requireNotNull(single.checkFit)(model, single.projectors.single()))
        assertNull(download)
    }

    @Test fun unknownRatingsFallBackToFitAndHeadersAccountForTheProjector() {
        val file = sibling("weights.gguf", main)
        val choice = catalog(page(files = file)).files(repo) as BrowserFiles.Available
        assertNull(choice.variants.single().rating)
        val header = GgufHeader("llama", 12, 1024, 8, 2, null, null, 4096)
        assertEquals(FitVerdict.RUNS_WELL, memory.check(header, 200_000_000, 0))
        assertEquals(FitVerdict.WONT_FIT, memory.check(header, 200_000_000, 1_800_000_000))
        assertNull(memory.check(header.copy(layers = null), 200_000_000, 0))
        assertEquals(0L, memory.copy(low = true).maxParameters)
        assertEquals(0L, memory.copy(available = Long.MAX_VALUE).maxParameters)
    }
}
