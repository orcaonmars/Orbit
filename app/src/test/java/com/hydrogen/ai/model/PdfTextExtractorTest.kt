package com.hydrogen.ai.model

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfTextExtractorTest {

    @Test
    fun mixedDocumentAttemptsKeepOmittedGlyphsMarkedPartial() {
        fun wordArchive(xml: String): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("word/document.xml"))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            return out.toByteArray()
        }
        val xml = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">" +
            "<w:body><w:p><w:r><w:t>Agenda &amp; notes</w:t></w:r></w:p></w:body></w:document>"
        val wordBytes = wordArchive(xml)
        val pdfBytes = pdf(flate("BT (Agenda notes) Tj ET"))
        val partialBytes = type0Pdf("BT /F4 12 Tf <000100020003000400FF> Tj ET", withToUnicode = true)
        val cutPdf = pdfBytes.copyOf(String(pdfBytes, Charsets.ISO_8859_1).lastIndexOf("trailer"))

        assertEquals(DocxTextExtractor.REASON_NOT_DOCX, DocxTextExtractor.extract(ByteArray(0)).reason)
        assertEquals(PdfTextExtractor.REASON_NOT_PDF, PdfTextExtractor.extract(ByteArray(0)).reason)
        val word = DocxTextExtractor.extract(wordBytes)
        val complete = PdfTextExtractor.extract(pdfBytes)
        assertEquals(DocxTextExtractor.Result("Agenda & notes", false, null), word)
        assertEquals(PdfTextExtractor.Result("Agenda notes", 1, false, null), complete)

        assertEquals(
            DocxTextExtractor.Result("", false, DocxTextExtractor.REASON_ERROR),
            DocxTextExtractor.extract(wordArchive(xml.substringBefore("Agenda")))
        )
        assertEquals(PdfTextExtractor.Result("Agenda notes", 1, true, null), PdfTextExtractor.extract(cutPdf))
        val partial = PdfTextExtractor.extract(partialBytes)
        assertEquals(PdfTextExtractor.Result("Hijk", 1, true, null), partial)

        assertEquals(DocxTextExtractor.REASON_NO_TEXT, DocxTextExtractor.extract(wordArchive(xml.replace("Agenda &amp; notes", ""))).reason)
        assertEquals(PdfTextExtractor.REASON_NO_TEXT, PdfTextExtractor.extract(pdf(content("BT () Tj ET"))).reason)
        assertEquals(partial, PdfTextExtractor.extract(partialBytes))
        assertEquals(word, DocxTextExtractor.extract(wordBytes))
        assertEquals(complete, PdfTextExtractor.extract(pdfBytes))
        assertEquals(PdfTextExtractor.Result("Hijk", 1, true, null), partial)
    }

    @Test
    fun characterLimitDoesNotSplitASurrogatePair() {
        val result = PdfTextExtractor.extract(
            type0Pdf("BT /F4 12 Tf <00010011> Tj ET", withToUnicode = true),
            maxChars = 2
        )
        assertNull(result.reason)
        assertEquals("H", result.text)
        assertTrue(result.truncated)
    }

    @Test
    fun tjArrayCannotResumeAfterSurrogateBoundaryTruncation() {
        val result = PdfTextExtractor.extract(
            type0Pdf("BT /F4 12 Tf [<00010011> <0002>] TJ ET", withToUnicode = true),
            maxChars = 2
        )
        assertNull(result.reason)
        assertEquals("H", result.text)
        assertTrue(result.truncated)
    }

    @Test
    fun surrogatePairFitsExactlyWithoutTruncation() {
        val result = PdfTextExtractor.extract(
            type0Pdf("BT /F4 12 Tf <00010011> Tj ET", withToUnicode = true),
            maxChars = 3
        )
        assertNull(result.reason)
        assertEquals("H\uD83D\uDE00", result.text)
        assertFalse(result.truncated)
    }

    private class S(val dict: String, val data: ByteArray)

    private fun content(text: String, dict: String = "") = S(dict, text.toByteArray(Charsets.ISO_8859_1))

    private fun flate(text: String): S {
        val deflater = Deflater()
        deflater.setInput(text.toByteArray(Charsets.ISO_8859_1))
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(1024)
        while (!deflater.finished()) out.write(buf, 0, deflater.deflate(buf))
        deflater.end()
        return S("/Filter /FlateDecode", out.toByteArray())
    }

    private fun pdf(vararg streams: S, trailer: String = ""): ByteArray {
        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        w("%PDF-1.4\n%âãÏÓ\n")
        w("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        streams.forEachIndexed { index, s ->
            w("${index + 3} 0 obj\n<< ${s.dict} /Length ${s.data.size} >>\nstream\n")
            out.write(s.data)
            w("\nendstream\nendobj\n")
        }
        w("trailer\n<< /Root 1 0 R $trailer >>\n%%EOF\n")
        return out.toByteArray()
    }

    @Test
    fun plainTjIsExtracted() {
        val r = PdfTextExtractor.extract(pdf(content("BT /F1 12 Tf 72 712 Td (Hello, world!) Tj ET")))
        assertNull(r.reason)
        assertEquals("Hello, world!", r.text)
        assertEquals(1, r.pagesWithText)
        assertFalse(r.truncated)
    }

    @Test
    fun flateDecodeStreamsAreInflatedAndCountedPerPage() {
        val r = PdfTextExtractor.extract(
            pdf(flate("BT /F1 12 Tf (First page) Tj ET"), flate("BT /F1 12 Tf (Second page) Tj ET"))
        )
        assertNull(r.reason)
        assertEquals("First page\n\nSecond page", r.text)
        assertEquals(2, r.pagesWithText)
    }

    @Test
    fun unsupportedContentFilterKeepsPrefixAndMarksPartial() {
        val result = PdfTextExtractor.extract(
            pdf(
                content("BT (Readable prefix) Tj ET"),
                content("425420284C617465722920546A204554>", dict = "/Filter /ASCIIHexDecode")
            )
        )
        assertNull(result.reason)
        assertEquals("Readable prefix", result.text)
        assertTrue(result.truncated)
    }

    @Test
    fun cappedFlateStreamKeepsReadablePrefixAndReportsOmittedContent() {
        val stream = "BT (Readable prefix) Tj ET\n" +
            " ".repeat(8 * 1024 * 1024) + "\nBT (Omitted ending) Tj ET"
        val result = PdfTextExtractor.extract(pdf(flate(stream)))
        assertNull(result.reason)
        assertEquals("Readable prefix", result.text)
        assertTrue("Inflation stopped before the complete content stream was read", result.truncated)
    }

    @Test
    fun manySmallCompressedStreamsStopAtTheDocumentBudget() {
        // Each stream is a few KB on disk and 8 MB inflated; together they pass the whole-file budget.
        val filler = flate(" ".repeat(8 * 1024 * 1024))
        val bombs = Array(PdfTextExtractor.MAX_DOCUMENT_INFLATED_BYTES / (8 * 1024 * 1024) + 2) { filler }
        val file = pdf(flate("BT (First page) Tj ET"), *bombs, flate("BT (Past the budget) Tj ET"))
        assertTrue("fixture stays small on disk", file.size < 1024 * 1024)
        val result = PdfTextExtractor.extract(file)
        assertNull(result.reason)
        assertEquals("First page", result.text)
        assertTrue("streams past the budget are reported as not read", result.truncated)
    }

    @Test
    fun objectStreamsCountAgainstTheDocumentBudget() {
        val body = "1 0 " + " ".repeat(8 * 1024 * 1024)
        val objectStream = flate(body).let { S("/Type /ObjStm /N 1 /First 4 /Filter /FlateDecode", it.data) }
        val streams = Array(PdfTextExtractor.MAX_DOCUMENT_INFLATED_BYTES / (8 * 1024 * 1024) + 2) { objectStream }
        val result = PdfTextExtractor.extract(pdf(*streams, flate("BT (Page text) Tj ET")))
        assertEquals("", result.text)
        assertTrue(result.reason != null || result.truncated)
    }

    @Test
    fun completeFlateStreamAtInflationLimitIsNotReportedPartial() {
        val passage = "BT (Complete at cap) Tj ET\n"
        val stream = passage + " ".repeat(8 * 1024 * 1024 - passage.length)
        val result = PdfTextExtractor.extract(pdf(flate(stream)))
        assertNull(result.reason)
        assertEquals("Complete at cap", result.text)
        assertFalse(result.truncated)
    }

    @Test
    fun tjArrayKerningAddsSpaceOnlyForLargeGaps() {
        val r = PdfTextExtractor.extract(pdf(content("BT [(Hel) -20 (lo) -350 (there)] TJ ET")))
        assertEquals("Hello there", r.text)
    }

    @Test
    fun literalEscapesNestingAndOctal() {
        val r = PdfTextExtractor.extract(pdf(content("BT (a \\(b\\) (nested) c\\\\d \\101\\102\\103 tab\\there) Tj ET")))
        assertEquals("a (b) (nested) c\\d ABC tab\there", r.text)
    }

    @Test
    fun hexStringsIncludingUtf16() {
        val r = PdfTextExtractor.extract(pdf(content("BT <48656C6C6F> Tj T* <FEFF00480069> Tj ET")))
        assertEquals("Hello\nHi", r.text)
    }

    /** A Chrome/Word-style PDF: Type0 Identity-H font, 2-byte glyph ids, ToUnicode CMap (bfchar + bfrange). */
    private fun type0Pdf(contentText: String, withToUnicode: Boolean, flateCmap: Boolean = false): ByteArray {
        val cmap = "/CIDInit /ProcSet findresource begin 12 dict begin begincmap\n" +
            "1 begincodespacerange <0000> <FFFF> endcodespacerange\n" +
            "2 beginbfchar <0001> <0048> <0005> <0020> endbfchar\n" +
            "2 beginbfrange <0002> <0004> <0069> <0010> <0011> [<00C9> <D83DDE00>] endbfrange\n" +
            "endcmap CMapName currentdict /CMap defineresource pop end end"
        val cmapStream = if (flateCmap) flate(cmap) else content(cmap)
        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        w("%PDF-1.7\n")
        w("1 0 obj\n<< /Type /Page /Resources << /Font << /F4 5 0 R >> >> /Contents 3 0 R >>\nendobj\n")
        w("3 0 obj\n<< /Length ${contentText.length} >>\nstream\n$contentText\nendstream\nendobj\n")
        val toUnicode = if (withToUnicode) "/ToUnicode 6 0 R" else ""
        w("5 0 obj\n<< /Type /Font /Subtype /Type0 /BaseFont /AAAAAA+Test /Encoding /Identity-H $toUnicode >>\nendobj\n")
        w("6 0 obj\n<< ${cmapStream.dict} /Length ${cmapStream.data.size} >>\nstream\n")
        out.write(cmapStream.data)
        w("\nendstream\nendobj\ntrailer\n<< /Root 1 0 R >>\n%%EOF\n")
        return out.toByteArray()
    }

    @Test
    fun type0FontsAreDecodedThroughToUnicode() {
        val r = PdfTextExtractor.extract(
            type0Pdf("BT /F4 12 Tf 1 0 0 -1 0 26 Tm <0001000200030004> Tj <0005> Tj <00100011> Tj ET", withToUnicode = true, flateCmap = true)
        )
        assertNull(r.reason)
        assertEquals("Hijk É😀", r.text)
    }

    @Test
    fun type0FontWithoutToUnicodeFallsBackAsUnreadable() {
        val r = PdfTextExtractor.extract(type0Pdf("BT /F4 12 Tf <0034005800440055> Tj ET", withToUnicode = false))
        assertEquals(PdfTextExtractor.REASON_UNREADABLE, r.reason)
    }

    @Test
    fun lineOperatorsStartNewLines() {
        val r = PdfTextExtractor.extract(
            pdf(content("BT 72 700 Td (Line one) Tj 0 -14 Td (Line two) Tj T* (Line three) Tj (Line four) ' 100 0 Td (same line) Tj ET"))
        )
        assertEquals("Line one\nLine two\nLine three\nLine four same line", r.text)
    }

    @Test
    fun kernedRunsOnOneLineAreNotSplitIntoWords() {
        // Chrome-style output: words split into runs moved with Td, real spaces written as glyphs.
        val r = PdfTextExtractor.extract(
            pdf(content("BT /F1 22 Tf 1 0 0 -1 0 26 Tm (Quar) Tj 51.2 0 Td (t) Tj 8.5 0 Td (erly Notes) Tj ET " +
                "BT /F1 11 Tf 1 0 0 -1 0 56 Tm (The date is ) Tj ET BT 1 0 0 -1 90.7 56 Tm (Nov) Tj 21.3 0 Td (ember 22) Tj ET"))
        )
        assertEquals("Quarterly Notes\nThe date is November 22", r.text)
    }

    @Test
    fun textOutsideBtEtAndCommentsAreIgnored() {
        val r = PdfTextExtractor.extract(pdf(content("% (comment) Tj\n(stray) Tj\nBT (kept) Tj ET")))
        assertEquals("kept", r.text)
    }

    @Test
    fun encryptedFilesAreRefused() {
        val r = PdfTextExtractor.extract(pdf(content("BT (secret) Tj ET"), trailer = "/Encrypt 9 0 R"))
        assertEquals(PdfTextExtractor.REASON_ENCRYPTED, r.reason)
        assertEquals("", r.text)
    }

    @Test
    fun garbageAndEmptyInputNeverThrow() {
        assertEquals(PdfTextExtractor.REASON_NOT_PDF, PdfTextExtractor.extract(ByteArray(0)).reason)
        assertEquals(PdfTextExtractor.REASON_NOT_PDF, PdfTextExtractor.extract(ByteArray(5000) { (it * 37).toByte() }).reason)
        val broken = "%PDF-1.4\n1 0 obj\n<< /Filter /FlateDecode >>\nstream\nnot zlib BT".toByteArray()
        assertEquals(PdfTextExtractor.REASON_NO_TEXT, PdfTextExtractor.extract(broken).reason)
        val unterminated = "%PDF-1.4\n1 0 obj\n<< >>\nstream\nBT (open [<4 Tj".toByteArray()
        PdfTextExtractor.extract(unterminated) // must simply not throw
    }

    @Test
    fun cutInsideLaterStreamPreservesEarlierTextAndMarksTruncated() {
        val full = pdf(content("BT (Hello) Tj ET"), content("BT (" + "x".repeat(200) + ") Tj ET"))
        val raw = String(full, Charsets.ISO_8859_1)
        val cutAt = raw.indexOf("BT (" + "x".repeat(20)) + 50
        assertTrue(cutAt > 50 && cutAt < full.size)
        val result = PdfTextExtractor.extract(full.copyOf(cutAt))
        assertNull(result.reason)
        assertTrue(result.text.startsWith("Hello"))
        assertTrue(result.truncated)
    }

    @Test
    fun missingTrailerAfterCompleteStreamsMarksTruncated() {
        val full = pdf(content("BT (Readable) Tj ET"))
        val raw = String(full, Charsets.ISO_8859_1)
        val cut = full.copyOf(raw.lastIndexOf("trailer"))
        val incomplete = PdfTextExtractor.extract(cut)
        assertNull(incomplete.reason)
        assertEquals("Readable", incomplete.text)
        assertTrue(incomplete.truncated)
        assertFalse(PdfTextExtractor.extract(full).truncated)
    }

    @Test
    fun earlierEofDoesNotHideTruncatedIncrementalUpdate() {
        val first = pdf(content("BT (Earlier) Tj ET"))
        val update = "\n9 0 obj\n<< /Length 20 >>\nstream\nBT (Later) Tj ET\nendstream\nendobj\n"
            .toByteArray(Charsets.ISO_8859_1)
        val incomplete = PdfTextExtractor.extract(first + update)
        assertNull(incomplete.reason)
        assertEquals("Earlier\n\nLater", incomplete.text)
        assertTrue(incomplete.truncated)
        val completed = PdfTextExtractor.extract(first + update + "trailer\n<< >>\n%%EOF\n".toByteArray())
        assertNull(completed.reason)
        assertEquals(incomplete.text, completed.text)
        assertFalse(completed.truncated)
    }

    @Test
    fun eofTextInsideContentIsNotACompleteFileTrailer() {
        val full = pdf(content("BT (Literal %%EOF text) Tj ET"))
        val raw = String(full, Charsets.ISO_8859_1)
        val cut = full.copyOf(raw.lastIndexOf("trailer"))
        val result = PdfTextExtractor.extract(cut)
        assertNull(result.reason)
        assertEquals("Literal %%EOF text", result.text)
        assertTrue(result.truncated)
    }

    @Test
    fun truncatesAtMaxChars() {
        val r = PdfTextExtractor.extract(pdf(content("BT (" + "x".repeat(500) + ") Tj ET")), maxChars = 100)
        assertTrue(r.truncated)
        assertEquals(100, r.text.length)
    }

    @Test
    fun imageAndFontStreamsAreSkipped() {
        val image = S("/Type /XObject /Subtype /Image /Filter /DCTDecode", "BT (jpegbytes) Tj ET".toByteArray())
        val font = S("/Length1 20", "BT (fontbytes) Tj ET".toByteArray())
        val r = PdfTextExtractor.extract(pdf(image, font, content("BT (real text) Tj ET")))
        assertEquals("real text", r.text)
        assertEquals(1, r.pagesWithText)
    }

    @Test
    fun inlineImageDataIsNotReadAsText() {
        val r = PdfTextExtractor.extract(pdf(content("BI /W 2 /H 2 ID (fake) Tj BT EI\nBT (after image) Tj ET")))
        assertEquals("after image", r.text)
    }

    @Test
    fun customFontEncodingIsReportedUnreadable() {
        val r = PdfTextExtractor.extract(pdf(content("BT <0102030405060708090A0B0C> Tj ET")))
        assertEquals(PdfTextExtractor.REASON_UNREADABLE, r.reason)
        assertEquals("", r.text)
    }

    @Test
    fun partiallyUnreadableDocumentReportsUnreadableInsteadOfDroppingPage() {
        val readablePage = content("BT (Cover page with plenty of readable text so overall ratio stays high) Tj ET")
        val unreadablePage = content("BT <0102030405060708090A0B0C> Tj ET")
        val r = PdfTextExtractor.extract(pdf(readablePage, unreadablePage))
        assertEquals(PdfTextExtractor.REASON_UNREADABLE, r.reason)
        assertEquals("", r.text)
        assertEquals(2, r.pagesWithText)
    }

    @Test
    fun perPagePrintableThresholdBoundary() {
        val firstPage = content("BT (Readable first page with enough text to dominate overall ratio) Tj ET")
        val atBoundary = PdfTextExtractor.extract(
            pdf(firstPage, content("BT (abcdef) Tj <01020304> Tj ET"))
        )
        assertNull(atBoundary.reason)
        assertEquals(2, atBoundary.pagesWithText)
        assertEquals(
            "Readable first page with enough text to dominate overall ratio\n\nabcdef",
            atBoundary.text
        )

        val belowBoundary = PdfTextExtractor.extract(
            pdf(firstPage, content("BT (abcde) Tj <0102030405> Tj ET"))
        )
        assertEquals(PdfTextExtractor.REASON_UNREADABLE, belowBoundary.reason)
        assertEquals("", belowBoundary.text)
    }

    @Test
    fun noTextOperatorsMeansNoText() {
        val r = PdfTextExtractor.extract(pdf(content("0 0 m 100 100 l S")))
        assertEquals(PdfTextExtractor.REASON_NO_TEXT, r.reason)
    }

    /** Two pages that both call their font F1, each with its own letters for the same codes. */
    private fun twoPages(first: String, second: String, parent: String = "", more: String = ""): ByteArray = buildString {
        fun obj(number: Int, text: String) { append("$number 0 obj\n$text\nendobj\n") }
        fun stream(number: Int, text: String, dict: String = "") = obj(number, "<< $dict /Length ${text.length} >>\nstream\n$text\nendstream")
        fun letters(from: String) = "1 begincodespacerange <0000> <FFFF> endcodespacerange\n1 beginbfrange <0001> <001A> <$from> endbfrange"
        append("%PDF-1.7\n")
        obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        obj(2, "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 $parent >>")
        obj(3, "<< /Type /Page /Parent 2 0 R $first >>")
        obj(4, "<< /Type /Page /Parent 2 0 R $second >>")
        stream(5, "BT /F1 12 Tf <000100020003> Tj ET")
        stream(6, "BT /F1 12 Tf <000100020003> Tj ET")
        obj(7, "<< /Type /Font /Subtype /Type0 /Encoding /Identity-H /ToUnicode 9 0 R >>")
        obj(8, "<< /Type /Font /Subtype /Type0 /Encoding /Identity-H /ToUnicode 10 0 R >>")
        stream(9, letters("0041"))
        stream(10, letters("0061"))
        append(more)
        append("trailer\n<< /Root 1 0 R >>\n%%EOF\n")
    }.toByteArray(Charsets.ISO_8859_1)

    @Test
    fun pagesThatShareAFontNameKeepTheirOwnFonts() {
        fun own(font: Int) = "/Resources << /Font << /F1 $font 0 R >> >>"
        fun fontList(number: Int, font: Int) = "$number 0 obj\n<< /F1 $font 0 R >>\nendobj\n"
        val layouts = mapOf(
            "in the page" to twoPages("${own(7)} /Contents 5 0 R", "/Contents [6 0 R] ${own(8)}"),
            "from the parent" to twoPages("/Contents 5 0 R", "/Contents 6 0 R ${own(8)}", parent = own(7)),
            "in objects of their own" to twoPages("/Resources 11 0 R /Contents 13 0 R", "/Resources << /Font 12 0 R >> /Contents 6 0 R",
                more = "11 0 obj\n<< /Font << /F1 7 0 R >> >>\nendobj\n" + fontList(12, 8) + "13 0 obj\n[5 0 R]\nendobj\n")
        )
        for ((name, file) in layouts) {
            val result = PdfTextExtractor.extract(file)
            assertNull(name, result.reason)
            assertEquals(name, "ABC\n\nabc", result.text)
        }
    }

    @Test
    fun aFormUsesItsOwnFonts() {
        val form = "BT /F1 12 Tf <00040005> Tj ET"
        val result = PdfTextExtractor.extract(twoPages("/Resources << /Font << /F1 7 0 R >> >> /Contents 5 0 R", "/Contents 6 0 R",
            more = "11 0 obj\n<< /Type /XObject /Subtype /Form /Resources << /Font << /F1 8 0 R >> >> /Length ${form.length} >>\nstream\n$form\nendstream\nendobj\n"))
        // The second page names no fonts at all, so the first font with that name is the best guess.
        assertEquals("ABC\n\nABC\n\nde", result.text)
    }

    @Test
    fun pagesThatPointAtEachOtherEnd() {
        val loop = twoPages("/Contents 5 0 R", "/Contents 4 0 R", parent = "/Parent 2 0 R")
        assertTrue(PdfTextExtractor.extract(loop).text.length < 20)
    }
}
