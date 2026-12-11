package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import com.hydrogen.ai.ui.PdfExport
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * PDF export on a disposable debug emulator, through the real PdfDocument and PdfRenderer. It checks:
 * 1. the bytes are a PDF (`%PDF-` header) and the document runs to more than one A4 page;
 * 2. a document with a table and a fenced code block renders without error (the text itself is not read back);
 * 3. writeToCache puts the file in the app's documents cache, and a second call returns the same file;
 * 4. preview renders the first page at the requested width, and reports the same page count as render.
 *
 * Run it with `gradlew :app:pdfExportDeviceTest` (see docs/BUILDING.md). The Gradle task clears the debug app's data
 * first, and only on an emulator. Receipt: files/pdf-export.json in the debug app.
 */
class PdfExportInstrumentation : Instrumentation() {
    private var disposable = false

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
            val first = PdfExport.writeToCache(targetContext, TITLE, markdown)
            val second = PdfExport.writeToCache(targetContext, TITLE, markdown)
            check(first.isFile && first.length() > 0) { "The cached PDF is missing or empty" }
            check(first.absolutePath == second.absolutePath) { "The second call wrote a new file" }
            check(first.absolutePath.contains("documents")) { "The PDF is not in the documents cache: ${first.absolutePath}" }
            check(first.name.endsWith(".pdf")) { "The file name has no .pdf extension: ${first.name}" }

            val preview = PdfExport.preview(first, PREVIEW_WIDTH)
            check(preview.bitmap.width == PREVIEW_WIDTH) { "Preview is ${preview.bitmap.width} px wide" }
            check(preview.pages == pages) { "Preview reports ${preview.pages} pages, render reported $pages" }
            preview.bitmap.recycle()

            File(targetContext.filesDir, "pdf-export.json").writeText(
                """{"bytes":${pdf.size},"pages":$pages,"cachedFile":"${first.name}","passed":true}"""
            )
            report.putString("stream", "ORBIT_PDF_EXPORT_PASS: $pages pages, ${pdf.size} bytes, cached once, preview ${PREVIEW_WIDTH} px wide\n")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("stream", "ORBIT_PDF_EXPORT_FAIL: ${failure.message}\n${failure.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private companion object {
        const val TITLE = "Synthetic export"
        const val PARAGRAPHS = 120
        const val MIN_BYTES = 1024
        const val PREVIEW_WIDTH = 300
    }
}
