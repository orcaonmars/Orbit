package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.OfficeKind
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.ui.DocumentCard
import com.hydrogen.ai.ui.OfficeCard
import com.hydrogen.ai.ui.visual.LocalVisualMessage
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import com.hydrogen.ai.ui.PdfExport
import com.hydrogen.ai.ui.diagram.HiddenPageDrawer
import com.hydrogen.ai.ui.document.DocumentPictures
import com.hydrogen.ai.ui.document.OfficeExport
import com.hydrogen.ai.ui.document.WordExport
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.runBlocking

/**
 * PDF, Word, PowerPoint and Excel files on a disposable debug emulator, through the real PdfDocument, PdfRenderer and WebView. It checks:
 * 1. the bytes are a PDF (`%PDF-` header) and the document runs to more than one A4 page;
 * 2. a document with a table and a fenced code block renders without error (the text itself is not read back);
 * 3. writeToCache puts the file in the app's documents cache, and a second call returns the same file;
 * 4. preview renders the first page at the requested width, and reports the same page count as render;
 * 5. a document with formulas, diagrams, a chart, code, a long table and Chinese text (assets/document.md) becomes a PDF
 *    with the drawings and colours in it, and a Word file with equations, pictures and the same words;
 * 6. a deck of 10 slides and a workbook of 3 sheets (the samples Orbit Desktop's tests use) become files with charts and
 *    formulas, and JSON with a mistake says where it is.
 *
 * Run it with `gradlew :app:pdfExportDeviceTest` (see docs/BUILDING.md). The Gradle task clears the debug app's data
 * first, and only on an emulator. Receipt: files/pdf-export.json, and the
 * files of the last two checks in files/documents, in the debug app.
 */
class PdfExportInstrumentation : Instrumentation() {
    private var disposable = false

    /** Opened once: Android would only bring it back a second time, and startActivitySync waits for a new one. */
    private val opened by lazy {
        startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as ComponentActivity
    }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }

    override fun onStart() {
        super.onStart()
        val report = Bundle()
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                "This test requires disposableSynthetic=true on a disposable debug emulator"
            }
            verifyPickerDismissal()
            val markdown = buildString {
                appendLine("Synthetic export notes")
                appendLine()
                repeat(PARAGRAPHS) { appendLine("Paragraph $it: a few plain sentences so the page fills and the layout breaks across pages.") ; appendLine() }
                appendLine("| Name | Value |")
                appendLine("| --- | --- |")
                appendLine("| alpha | 1 |")
                appendLine("| beta | 2 |")
                appendLine()
                appendLine("```kotlin")
                appendLine("fun greet() = println(\"hello\")")
                appendLine("```")
            }

            val bytes = ByteArrayOutputStream()
            val pages = PdfExport.render(TITLE, markdown, bytes)
            val pdf = bytes.toByteArray()
            check(pdf.size > MIN_BYTES) { "The PDF is only ${pdf.size} bytes" }
            check(String(pdf, 0, 5, Charsets.US_ASCII) == "%PDF-") { "The output has no PDF header" }
            check(pages > 1) { "A long document should span more than one page, got $pages" }

            // Cached once, reused on the second call.
            val first = runBlocking { PdfExport.writeToCache(targetContext, TITLE, markdown, HiddenPageDrawer) }
            val second = runBlocking { PdfExport.writeToCache(targetContext, TITLE, markdown, HiddenPageDrawer) }
            check(first.isFile && first.length() > 0) { "The cached PDF is missing or empty" }
            check(first.absolutePath == second.absolutePath) { "The second call wrote a new file" }
            check(first.absolutePath.contains("documents")) { "The PDF is not in the documents cache: ${first.absolutePath}" }
            check(first.name.endsWith(".pdf")) { "The file name has no .pdf extension: ${first.name}" }

            val preview = PdfExport.preview(first, PREVIEW_WIDTH)
            check(preview.bitmap.width == PREVIEW_WIDTH) { "Preview is ${preview.bitmap.width} px wide" }
            check(preview.pages == pages) { "Preview reports ${preview.pages} pages, render reported $pages" }
            preview.bitmap.recycle()

            val rich = richDocument()
            val office = officeFiles()

            File(targetContext.filesDir, "pdf-export.json").writeText(
                """{"bytes":${pdf.size},"pages":$pages,"cachedFile":"${first.name}","passed":true}"""
            )
            report.putString("stream", "ORBIT_PDF_EXPORT_PASS: $pages pages, ${pdf.size} bytes, cached once, preview ${PREVIEW_WIDTH} px wide; $rich; $office\n")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("stream", "ORBIT_PDF_EXPORT_FAIL: ${failure.message}\n${failure.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private fun richDocument(): String {
        // Word has no equation for the last formula, but the phone can draw it.
        val markdown = context.assets.open("document.md").use { it.readBytes().decodeToString() } + "\n\nThe best is $\\argmax_x f(x)$.\n"
        val kept = File(targetContext.filesDir, "documents").apply { mkdirs() }
        val start = System.nanoTime()
        val pdf = runBlocking { PdfExport.writeToCache(targetContext, RICH_TITLE, markdown, HiddenPageDrawer) }
        val pdfTime = (System.nanoTime() - start) / 1_000_000
        pdf.copyTo(File(kept, "sample.pdf"), overwrite = true)
        // Three drawings are in there as pictures. The fourth is broken, so its source is printed.
        val pictures = Regex("/Subtype ?/Image").findAll(pdf.readBytes().toString(Charsets.ISO_8859_1)).count()
        check(pictures >= 3) { "The PDF has $pictures pictures" }
        // A drawing fills its picture, whatever the density of the screen.
        val block = MdBlock.CodeBlock("mermaid", "flowchart LR\n  A[One] --> B[Two]", closed = true)
        val drawn = checkNotNull(runBlocking { DocumentPictures.draw(targetContext, listOf(block), HiddenPageDrawer) }[block]).bitmap
        val edge = IntArray(drawn.width / 4 * drawn.height)
        drawn.getPixels(edge, 0, drawn.width / 4, drawn.width - drawn.width / 4, 0, drawn.width / 4, drawn.height)
        check(edge.any { it != 0 }) { "The right side of a drawing is empty" }
        val colours = colours(pdf)
        for ((name, color) in listOf("keyword" to 0x8A5A00, "comment" to 0x5F666E)) {
            check(color in colours) { "No $name in its colour" }
        }

        val again = System.nanoTime()
        val word = runBlocking { WordExport.writeToCache(targetContext, RICH_TITLE, markdown, HiddenPageDrawer) }
        val wordTime = (System.nanoTime() - again) / 1_000_000
        check(word.name.endsWith(".docx")) { "The Word file is called ${word.name}" }
        word.copyTo(File(kept, "sample.docx"), overwrite = true)
        ZipFile(word).use { zip ->
            val text = zip.getInputStream(zip.getEntry("word/document.xml")).readBytes().decodeToString()
            for (part in listOf("潮池的水温在正午测量", "<m:oMath", "w:tblHeader", "Wait a minute", "This one is broken")) {
                check(part in text) { "The Word file lacks $part" }
            }
            check("<br" !in text && "&lt;br" !in text) { "A line break is printed as its tag" }
            val images = zip.entries().asSequence().count { it.name.startsWith("word/media/") && it.size > 500 }
            check(images == 4) { "The Word file has $images pictures" }
        }
        // A file that lacks a drawing is made again, and one that has them all is kept.
        check(File(word.parentFile, "incomplete").exists()) { "The broken drawing was not noticed" }
        val whole = markdown.replace("A[This one is broken", "A[This one works]")
        val kept1 = runBlocking { WordExport.writeToCache(targetContext, RICH_TITLE, whole, HiddenPageDrawer) }
        val time = kept1.lastModified()
        Thread.sleep(1_100)
        val kept2 = runBlocking { WordExport.writeToCache(targetContext, RICH_TITLE, whole, HiddenPageDrawer) }
        check(kept2 == kept1 && kept2.lastModified() == time) { "The whole Word file was made twice" }
        showsTheCard(markdown)
        return "rich PDF in $pdfTime ms with $pictures pictures, Word file in $wordTime ms"
    }

    private fun officeFiles(): String {
        fun sample(name: String) = context.assets.open(name).use { it.readBytes().decodeToString() }
        val kept = File(targetContext.filesDir, "documents")
        val start = System.nanoTime()
        val deck = runBlocking { OfficeExport.writeToCache(targetContext, OfficeKind.SLIDES, "Tide pools", sample("office-slides.json"), "Chart") }
        val time = (System.nanoTime() - start) / 1_000_000
        check(deck.count == 10 && deck.file.name.endsWith(".pptx") && deck.contents.isNotBlank()) { "${deck.file.name} has ${deck.count} slides" }
        deck.file.copyTo(File(kept, "sample.pptx"), overwrite = true)
        ZipFile(deck.file).use { zip ->
            val names = zip.entries().asSequence().map { it.name }.toList()
            check(names.count { Regex("ppt/slides/slide\\d+\\.xml").matches(it) } == 10) { "The deck has $names" }
            check(names.any { it.startsWith("ppt/charts/chart") }) { "The deck has no chart" }
        }
        val book = runBlocking { OfficeExport.writeToCache(targetContext, OfficeKind.SHEETS, "Budget", sample("office-sheets.json"), "Chart") }
        check(book.count == 3 && book.file.name.endsWith(".xlsx")) { "${book.file.name} has ${book.count} sheets" }
        book.file.copyTo(File(kept, "sample.xlsx"), overwrite = true)
        ZipFile(book.file).use { zip ->
            val sheets = (1..3).map { zip.getInputStream(zip.getEntry("xl/worksheets/sheet$it.xml")).readBytes().decodeToString() }
            check(sheets.any { "<f>" in it }) { "The workbook has no formulas" }
        }
        val again = runBlocking { OfficeExport.writeToCache(targetContext, OfficeKind.SHEETS, "Budget", sample("office-sheets.json"), "Chart") }
        check(again.file == book.file && again.contents == book.contents) { "The workbook was not kept" }
        val mistake = runCatching {
            runBlocking { OfficeExport.writeToCache(targetContext, OfficeKind.SHEETS, "Plan", BROKEN, "Chart") }
        }.exceptionOrNull()
        check(mistake is OfficeExport.Mistake && mistake.message.isNotBlank()) { "A broken formula gave $mistake" }
        showsTheOfficeCards(sample("office-slides.json"), sample("office-sheets.json"))
        return "a deck in $time ms and a workbook"
    }

    private fun showsTheOfficeCards(slides: String, sheets: String) {
        val ui = SyntheticUi(this, disposable)
        val activity = opened
        for ((theme, dark) in listOf("dark" to true, "light" to false)) {
            runOnMainSync {
                activity.setContent {
                    HydrogenAITheme(darkTheme = dark) {
                        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                            CompositionLocalProvider(LocalVisualMessage provides {}) {
                                Column(
                                    Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    OfficeCard(ReplyPart.Office(OfficeKind.SLIDES, "Tide pools", slides, complete = true), streaming = false)
                                    OfficeCard(ReplyPart.Office(OfficeKind.SHEETS, "", sheets, complete = true), streaming = false)
                                    OfficeCard(ReplyPart.Office(OfficeKind.SHEETS, "Plan", BROKEN, complete = true), streaming = false)
                                }
                            }
                        }
                    }
                }
            }
            ui.waitFor(targetContext.getString(R.string.office_fix_sheets), scroll = true)
            ui.waitFor(targetContext.resources.getQuantityString(R.plurals.office_slides, 10, 10), scrollBack = true)
            Thread.sleep(700)
            File(targetContext.filesDir, "documents/office-$theme.png").outputStream().use {
                uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    /** The card in both themes, and Save as Word up to Android's own file picker. */
    private fun showsTheCard(markdown: String) {
        val ui = SyntheticUi(this, disposable)
        val activity = opened
        declineUpdateChecks(targetContext)
        for ((theme, dark) in listOf("dark" to true, "light" to false)) {
            runOnMainSync {
                activity.setContent {
                    HydrogenAITheme(darkTheme = dark) {
                        Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                            Box(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                                DocumentCard(ReplyPart.Document(RICH_TITLE, markdown, complete = true), streaming = false)
                            }
                        }
                    }
                }
            }
            ui.waitFor(targetContext.getString(R.string.document_save_word), scroll = true)
            Thread.sleep(700)
            File(targetContext.filesDir, "documents/card-$theme.png").outputStream().use {
                uiAutomation.takeScreenshot().compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        val originalFlags = uiAutomation.serviceInfo.flags
        fun setWindowFlags(flags: Int) {
            uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply { this.flags = flags }
        }
        try {
            setWindowFlags(originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS)
            ui.click(targetContext.getString(R.string.document_save_word), scroll = true)
            val end = System.nanoTime() + 15_000_000_000
            while (pickerState() !in pickerStates) {
                check(System.nanoTime() < end) { "The file picker didn't open" }
                Thread.sleep(100)
            }
            closePicker()
        } finally {
            setWindowFlags(originalFlags)
        }
        ui.waitFor(targetContext.getString(R.string.document_save_word), scroll = true)
    }

    private enum class PickerState { KEYBOARD, PICKER, ORBIT, TRANSITION }

    /** Confirm the input-focused app, not just an accessibility root cached during an animation. */
    private fun pickerState(): PickerState {
        if (Build.VERSION.SDK_INT >= 34) uiAutomation.clearCache()
        val windows = uiAutomation.windows
        val focused = windows.singleOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
        val root = focused?.root ?: return PickerState.TRANSITION
        if (!root.refresh()) return PickerState.TRANSITION
        val owner = root.packageName?.toString() ?: return PickerState.TRANSITION
        if (owner == targetContext.packageName) return PickerState.ORBIT
        if (!owner.endsWith(".documentsui") || !hasVisibleNameEditor(root)) return PickerState.TRANSITION
        return if (windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD })
            PickerState.KEYBOARD else PickerState.PICKER
    }

    private fun hasVisibleNameEditor(node: AccessibilityNodeInfo): Boolean =
        (node.isEditable && node.isEnabled && node.isVisibleToUser) ||
            (0 until node.childCount).any { node.getChild(it)?.let(::hasVisibleNameEditor) == true }

    /**
     * A focused picker can report no keyboard until its auto-focus request is processed.
     * Confirm the same fully loaded state over a settling interval, and never press Back twice
     * in it, even if Android keeps returning a stale accessibility window.
     */
    private class PickerDismissal {
        private var previous = PickerState.TRANSITION
        private var sinceMs = 0L
        private var keyboardBackSent = false
        private var pickerBackSent = false

        fun ready(state: PickerState, nowMs: Long): Boolean {
            if (state != previous) {
                previous = state
                sinceMs = nowMs
                return false
            }
            return nowMs - sinceMs >= 2_000 && !pickerBackSent &&
                (state == PickerState.PICKER || (state == PickerState.KEYBOARD && !keyboardBackSent))
        }

        fun sent(state: PickerState) {
            if (state == PickerState.KEYBOARD) keyboardBackSent = true else pickerBackSent = true
        }

        fun describe(): String = "$previous, keyboard Back=$keyboardBackSent, picker Back=$pickerBackSent"
    }

    private fun closePicker() {
        val end = System.nanoTime() + 15_000_000_000
        val dismissal = PickerDismissal()
        while (true) {
            val state = pickerState()
            if (state == PickerState.ORBIT) return
            check(System.nanoTime() < end) { "The file picker didn't return to Orbit (${dismissal.describe()})" }
            if (dismissal.ready(state, System.nanoTime() / 1_000_000)) {
                // DocumentsUI auto-opens the IME after its first frame. In addition to the
                // stable snapshots, require a quiet accessibility window and sample it again.
                // On Android 8 the first Back may close only the keyboard; only a confirmed
                // later keyboard-free picker is eligible for the second Back.
                try {
                    uiAutomation.waitForIdle(750, 1_500)
                } catch (_: TimeoutException) {
                    Thread.sleep(100)
                    continue
                }
                val confirmed = pickerState()
                if (confirmed == PickerState.ORBIT) return
                check(System.nanoTime() < end) { "The file picker didn't return to Orbit (${dismissal.describe()})" }
                if (dismissal.ready(confirmed, System.nanoTime() / 1_000_000) && confirmed == state) {
                    check(uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
                    dismissal.sent(confirmed)
                }
            }
            Thread.sleep(100)
        }
    }

    /** The same navigation decisions, with the delayed keyboard sequence from a real emulator. */
    private fun verifyPickerDismissal() {
        fun verify(trace: List<Pair<Long, PickerState>>, expected: List<PickerState>) {
            val dismissal = PickerDismissal()
            val sent = buildList {
                for ((time, state) in trace) {
                    if (dismissal.ready(state, time)) {
                        add(state)
                        dismissal.sent(state)
                    }
                }
            }
            check(sent == expected) { "Unexpected picker navigation: $sent, expected $expected" }
        }
        val p = PickerState.PICKER
        val k = PickerState.KEYBOARD
        val t = PickerState.TRANSITION
        val o = PickerState.ORBIT
        // Initially absent keyboard, then the delayed auto-focus/IME show, then a real dismissal.
        verify(listOf(0L to p, 100L to p, 800L to p, 1_200L to k, 3_200L to k,
            3_300L to k, 3_500L to t, 3_600L to p, 5_600L to p, 5_700L to p, 6_000L to o), listOf(k, p))
        // No keyboard (hardware keyboard), repeated stale picker snapshots, then Orbit.
        verify(listOf(0L to p, 2_000L to p, 2_100L to p, 5_000L to p, 5_200L to o), listOf(p))
        // An unrelated or transient window never receives Back.
        verify(listOf(0L to p, 1_500L to p, 1_700L to t, 3_800L to t, 4_000L to o), emptyList())
        // A temporary reappearance of the same keyboard cannot cause another Back.
        verify(listOf(0L to k, 2_000L to k, 2_100L to t, 2_200L to k,
            4_200L to k, 4_300L to p, 6_300L to p, 8_500L to k), listOf(k, p))
    }

    /** Every colour on the first pages, without alpha. */
    private fun colours(pdf: File): Set<Int> {
        val found = HashSet<Int>()
        ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY).use { file ->
            PdfRenderer(file).use { renderer ->
                for (index in 0 until minOf(3, renderer.pageCount)) renderer.openPage(index).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width * 4, page.height * 4, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    for (pixel in pixels) found += pixel and 0xFFFFFF
                    bitmap.recycle()
                }
            }
        }
        return found
    }

    private companion object {
        val pickerStates = setOf(PickerState.KEYBOARD, PickerState.PICKER)
        const val BROKEN = """{"sheets":[{"name":"Plan","columns":[{"header":"Cost"}],"rows":[["=SUM(B2"]]}]}"""
        const val RICH_TITLE = "Tide pool report"
        const val TITLE = "Synthetic export"
        const val PARAGRAPHS = 120
        const val MIN_BYTES = 1024
        const val PREVIEW_WIDTH = 300
    }
}
