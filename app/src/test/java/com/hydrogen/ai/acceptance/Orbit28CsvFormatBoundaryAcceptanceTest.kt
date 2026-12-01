package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.TableCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit28CsvFormatBoundaryAcceptanceTest {

    private val grin = "\uD83D\uDE00"      // U+1F600, supplementary plane
    private val party = "\uD83C\uDF89"     // U+1F389, supplementary plane
    private val cjkExtB = "\uD840\uDC0B"   // U+2000B, CJK Extension B

    private fun cells(vararg texts: String): List<List<MdSpan>> = texts.map { listOf(MdSpan(it)) }

    private fun tableOf(header: List<List<MdSpan>>, rows: List<List<List<MdSpan>>>): MdBlock.Table =
        MdBlock.Table(header, List(header.size) { MdAlign.START }, rows)

    private fun hasOnlyPairedSurrogates(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= text.length || !Character.isLowSurrogate(text[i + 1])) return false
                i += 2
                continue
            }
            if (Character.isLowSurrogate(ch)) return false
            i++
        }
        return true
    }

    /** Minimal RFC 4180 reader for the "\n"-separated output of TableCsv.toCsv. */
    private fun parseCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row.add(field.toString())
                        field.setLength(0)
                    }
                    '\n' -> {
                        row.add(field.toString())
                        field.setLength(0)
                        rows.add(row)
                        row = mutableListOf()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        row.add(field.toString())
        rows.add(row)
        return rows
    }

    @Test
    fun supplementaryPlaneTextIsQuotedWithSurrogatePairsIntact() {
        val t = tableOf(
            cells("名前$cjkExtB", "Note"),
            listOf(cells("$grin,$party", "e\u0301\"x\""))
        )
        val csv = TableCsv.toCsv(t)
        val tsv = TableCsv.toTsv(t)
        assertEquals("名前$cjkExtB,Note\n\"$grin,$party\",\"e\u0301\"\"x\"\"\"", csv)
        assertEquals("名前$cjkExtB\tNote\n$grin,$party\te\u0301\"x\"", tsv)
        assertTrue(hasOnlyPairedSurrogates(csv))
        assertTrue(hasOnlyPairedSurrogates(tsv))
        assertEquals("$grin=1", TableCsv.guardFormula("$grin=1"))
    }

    @Test
    fun bidiControlsAndSoftHyphenCannotHideFormulas() {
        assertEquals("'\u200E=1", TableCsv.guardFormula("\u200E=1"))
        assertEquals("'\u200F+1", TableCsv.guardFormula("\u200F+1"))
        assertEquals("'\u202E@x", TableCsv.guardFormula("\u202E@x"))
        assertEquals("'\u2060\u00AD=A1", TableCsv.guardFormula("\u2060\u00AD=A1"))
        assertEquals("\u200E-5", TableCsv.guardFormula("\u200E-5"))
        // A combining mark (category Mn) is not a format character, so it is not skipped.
        assertEquals("\u0301=1", TableCsv.guardFormula("\u0301=1"))

        val t = tableOf(cells("H"), listOf(cells("\u202E=1")))
        assertEquals("H\n'\u202E=1", TableCsv.toCsv(t))
        assertEquals("H\n'\u202E=1", TableCsv.toTsv(t))
    }

    @Test
    fun unicodeSpacePaddedFormulaIsTrimmedThenGuarded() {
        val padded = listOf(MdSpan("\u3000\u00A0"), MdSpan("=1+1"), MdSpan("\u2003"))
        assertEquals("=1+1", TableCsv.cellText(padded))
        assertEquals("\u200Bx\u200B", TableCsv.cellText(listOf(MdSpan("\u200Bx\u200B"))))

        val t = MdBlock.Table(
            cells("H", "N"),
            listOf(MdAlign.START, MdAlign.START),
            listOf(listOf(padded, listOf(MdSpan("\u00A0-7\u00A0"))))
        )
        assertEquals("H,N\n'=1+1,-7", TableCsv.toCsv(t))
        assertEquals("H\tN\n'=1+1\t-7", TableCsv.toTsv(t))
    }

    @Test
    fun bomPrefixedPlainHeaderPassesThroughUnguarded() {
        val t = tableOf(cells("\uFEFFName", "Ünit"), listOf(cells("a", "b")))
        val csv = TableCsv.toCsv(t)
        assertEquals("\uFEFFName,Ünit\na,b", csv)
        assertEquals("\uFEFFName\tÜnit\na\tb", TableCsv.toTsv(t))
        assertEquals(1, csv.count { it == '\uFEFF' })
        assertFalse(csv.contains('\''))
    }

    @Test
    fun cellsWithNoSpansExportAsEmptyFields() {
        assertEquals("", TableCsv.cellText(emptyList()))
        val t = MdBlock.Table(
            listOf(emptyList(), listOf(MdSpan("B"))),
            listOf(MdAlign.START, MdAlign.START),
            listOf(listOf(listOf(MdSpan("1")), emptyList()))
        )
        assertEquals(",B\n1,", TableCsv.toCsv(t))
        assertEquals("\tB\n1\t", TableCsv.toTsv(t))
    }

    @Test
    fun zeroColumnTableExportsEmptyString() {
        val t = MdBlock.Table(emptyList(), emptyList(), emptyList())
        assertEquals("", TableCsv.toCsv(t))
        assertEquals("", TableCsv.toTsv(t))
    }

    @Test
    fun longQuoteRunIsDoubledExactlyInBothFormats() {
        val run = "\"".repeat(5000)
        val t = tableOf(cells("Q"), listOf(cells(run)))
        val expectedField = "\"" + "\"\"".repeat(5000) + "\""
        assertEquals(10002, expectedField.length)
        assertEquals("Q\n$expectedField", TableCsv.toCsv(t))
        assertEquals("Q\n$expectedField", TableCsv.toTsv(t))
    }

    @Test
    fun wideTableKeepsEveryColumnInOrder() {
        val width = 300
        val headers = (0 until width).map { "h$it" }
        val values = (0 until width).map { "v$it" }
        val t = tableOf(cells(*headers.toTypedArray()), listOf(cells(*values.toTypedArray())))
        assertEquals(headers.joinToString(",") + "\n" + values.joinToString(","), TableCsv.toCsv(t))
        assertEquals(headers.joinToString("\t") + "\n" + values.joinToString("\t"), TableCsv.toTsv(t))
    }

    @Test
    fun manyRowsKeepOrderWithoutTrailingNewline() {
        val count = 1000
        val rows = (0 until count).map { cells("r$it", "-$it") }
        val t = tableOf(cells("Id", "Delta"), rows)
        val csv = TableCsv.toCsv(t)
        val expected = (listOf("Id,Delta") + (0 until count).map { "r$it,-$it" }).joinToString("\n")
        assertEquals(expected, csv)
        assertEquals(count + 1, csv.split("\n").size)
        assertFalse(csv.endsWith("\n"))
        assertFalse(csv.contains('\''))
    }

    @Test
    fun generatedTrickyGridRoundTripsThroughCsvParser() {
        val alphabet = listOf(
            "a", ",", "\"", "\n", "\r\n", "é", grin, "中", "\u05D0", " ", "=", "-", "\u200B", "'"
        )
        val columns = 6
        val grid: List<List<List<MdSpan>>> = (0..24).map { r ->
            (0 until columns).map { c ->
                val len = (r * 3 + c) % 6
                (0 until len).map { k -> MdSpan(alphabet[(r * 7 + c * 13 + k * 5) % alphabet.size]) }
            }
        } + listOf(cells(" a,\"b\"\r\nc ", "$grin\n中", "=\u05D0", "", "x", "-1"))

        val t = MdBlock.Table(grid.first(), List(columns) { MdAlign.START }, grid.drop(1))
        val csv = TableCsv.toCsv(t)
        val expected = grid.map { row -> row.map { TableCsv.guardFormula(TableCsv.cellText(it)) } }

        assertEquals(expected, parseCsv(csv))
        assertTrue(hasOnlyPairedSurrogates(csv))
    }
}
