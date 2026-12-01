package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.TableCsv
import org.junit.Assert.assertEquals
import org.junit.Test

class Orbit28CsvFormatContractAcceptanceTest {

    private fun cells(texts: List<String>): List<List<MdSpan>> = texts.map { listOf(MdSpan(it)) }

    private fun table(header: List<String>, vararg rows: List<String>): MdBlock.Table =
        MdBlock.Table(cells(header), header.map { MdAlign.START }, rows.map { cells(it) })

    /** Minimal RFC 4180 reader used only to check that exported CSV reads back to the intended cell values. */
    private fun parseCsv(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i += 2
                        continue
                    }
                    inQuotes = false
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> inQuotes = true
                    ',' -> { row.add(field.toString()); field.setLength(0) }
                    '\n' -> {
                        row.add(field.toString()); field.setLength(0)
                        rows.add(row); row = mutableListOf()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        row.add(field.toString())
        rows.add(row)
        return rows
    }

    @Test
    fun headerCellsAreQuotedAndGuardedExactlyLikeBodyCells() {
        val t = table(
            listOf("Price, USD", "+Delta", "\"Z\u00FCrich\" HQ"),
            listOf("9,99", "+1", "\"Bern\"")
        )
        assertEquals(
            "\"Price, USD\",'+Delta,\"\"\"Z\u00FCrich\"\" HQ\"\n\"9,99\",'+1,\"\"\"Bern\"\"\"",
            TableCsv.toCsv(t)
        )
        assertEquals(
            "Price, USD\t'+Delta\t\"\"\"Z\u00FCrich\"\" HQ\"\n9,99\t'+1\t\"\"\"Bern\"\"\"",
            TableCsv.toTsv(t)
        )
        assertEquals(
            listOf(
                listOf("Price, USD", "'+Delta", "\"Z\u00FCrich\" HQ"),
                listOf("9,99", "'+1", "\"Bern\"")
            ),
            parseCsv(TableCsv.toCsv(t))
        )
    }

    @Test
    fun nonAsciiTextPassesThroughUnchangedInBothFormats() {
        val t = table(
            listOf("City", "Greeting", "Note"),
            listOf("\u6771\u4EAC", "\uD83D\uDE00 hi", "e\u0301"),
            listOf("\u05E9\u05DC\u05D5\u05DD", "\uD83D\uDC68\u200D\uD83D\uDC69", "caf\u00E9, cr\u00E8me")
        )
        assertEquals(
            "City,Greeting,Note\n" +
                "\u6771\u4EAC,\uD83D\uDE00 hi,e\u0301\n" +
                "\u05E9\u05DC\u05D5\u05DD,\uD83D\uDC68\u200D\uD83D\uDC69,\"caf\u00E9, cr\u00E8me\"",
            TableCsv.toCsv(t)
        )
        assertEquals(
            "City\tGreeting\tNote\n" +
                "\u6771\u4EAC\t\uD83D\uDE00 hi\te\u0301\n" +
                "\u05E9\u05DC\u05D5\u05DD\t\uD83D\uDC68\u200D\uD83D\uDC69\tcaf\u00E9, cr\u00E8me",
            TableCsv.toTsv(t)
        )
    }

    @Test
    fun invisiblePrefixedHeaderFormulaIsGuardedAndThenCsvQuoted() {
        val t = table(listOf("\uFEFF@x,y", "\u200BName"), listOf("1", "2"))
        assertEquals("\"'\uFEFF@x,y\",\u200BName\n1,2", TableCsv.toCsv(t))
        assertEquals("'\uFEFF@x,y\t\u200BName\n1\t2", TableCsv.toTsv(t))
    }

    @Test
    fun embeddedLineBreaksStayInsideCsvQuotesAndFlattenInTsv() {
        val t = table(listOf("Line1\nLine2"), listOf("\"a\"\n\"b\""), listOf("x\r\ny"))
        val csv = TableCsv.toCsv(t)
        assertEquals("\"Line1\nLine2\"\n\"\"\"a\"\"\n\"\"b\"\"\"\n\"x\r\ny\"", csv)
        assertEquals(
            listOf(listOf("Line1\nLine2"), listOf("\"a\"\n\"b\""), listOf("x\r\ny")),
            parseCsv(csv)
        )
        val tsv = TableCsv.toTsv(t)
        assertEquals("Line1 Line2\n\"\"\"a\"\" \"\"b\"\"\"\nx y", tsv)
        assertEquals(3, tsv.split("\n").size)
    }

    @Test
    fun csvReadsBackToGuardedCellValuesForMixedContent() {
        val header = listOf("Name", "Comment", "Formula")
        val rows = listOf(
            listOf("O'Brien, Jr.", "said \"ok\"\nthen left", "=1+1"),
            listOf("\u00C5sa", "\uD83D\uDE00,\uD83D\uDE00", "-2+3"),
            listOf("", "\u200B+44", "-7")
        )
        val t = table(header, *rows.toTypedArray())
        val expected = (listOf(header) + rows).map { row -> row.map { TableCsv.guardFormula(it) } }
        assertEquals(expected, parseCsv(TableCsv.toCsv(t)))
        assertEquals("'\u200B+44", expected[3][1])
        assertEquals("'-2+3", expected[2][2])
        assertEquals("-7", expected[3][2])
    }

    @Test
    fun tsvKeepsOnePhysicalLinePerRowWithStableColumnCount() {
        val t = table(
            listOf("A", "B"),
            listOf("multi\nline\tcell", "\"q\" here"),
            listOf("\t=x", "tail\r\n")
        )
        val tsv = TableCsv.toTsv(t)
        assertEquals("A\tB\nmulti line cell\t\"\"\"q\"\" here\"\n'=x\ttail", tsv)
        assertEquals(listOf(2, 2, 2), tsv.split("\n").map { it.split("\t").size })
        assertEquals("A,B\n\"multi\nline\tcell\",\"\"\"q\"\" here\"\n'=x,tail", TableCsv.toCsv(t))
    }

    @Test
    fun guardIsIdempotentAndReexportingTsvFieldsIsStable() {
        val inputs = listOf("=A1", "\t=x", "\uFEFF+1", "-", "-5", "\u200B", "", "plain", "@@", "'=SAFE")
        inputs.forEach { raw ->
            val once = TableCsv.guardFormula(raw)
            assertEquals(once, TableCsv.guardFormula(once))
        }
        assertEquals("'\t=x", TableCsv.guardFormula("\t=x"))

        val first = table(listOf("X", "Y"), listOf("=SUM(A1)", "@user"), listOf("-3", "-x"))
        val out1 = TableCsv.toTsv(first)
        assertEquals("X\tY\n'=SUM(A1)\t'@user\n-3\t'-x", out1)
        assertEquals(out1, TableCsv.toTsv(first))

        val reparsed = out1.split("\n").map { it.split("\t") }
        val second = table(reparsed.first(), *reparsed.drop(1).toTypedArray())
        assertEquals(out1, TableCsv.toTsv(second))
        assertEquals("X,Y\n'=SUM(A1),'@user\n-3,'-x", TableCsv.toCsv(second))
    }

    @Test
    fun multiSpanCellsAreJoinedTrimmedThenGuardedAndEscaped() {
        val formula = listOf(MdSpan(" "), MdSpan("=SUM"), MdSpan("(A1)"))
        val quoted = listOf(MdSpan("say "), MdSpan("\"hi\""))
        val number = listOf(MdSpan(" -"), MdSpan("5 "))
        val t = MdBlock.Table(
            header = listOf(listOf(MdSpan("Total"), MdSpan(" (EUR)")), listOf(MdSpan("Q")), listOf(MdSpan("N"))),
            align = listOf(MdAlign.START, MdAlign.START, MdAlign.START),
            rows = listOf(listOf(formula, quoted, number))
        )
        assertEquals("=SUM(A1)", TableCsv.cellText(formula))
        assertEquals("say \"hi\"", TableCsv.cellText(quoted))
        assertEquals("-5", TableCsv.cellText(number))
        assertEquals("Total (EUR),Q,N\n'=SUM(A1),\"say \"\"hi\"\"\",-5", TableCsv.toCsv(t))
        assertEquals("Total (EUR)\tQ\tN\n'=SUM(A1)\tsay \"hi\"\t-5", TableCsv.toTsv(t))
    }

    @Test
    fun localeNumbersStayUnguardedWhileOtherDashTextIsGuarded() {
        val t = table(
            listOf("Amount"),
            listOf("-1,000"), listOf("-1.000,50"), listOf("\u22125"), listOf("-1e3"), listOf("-.5")
        )
        assertEquals(
            "Amount\n\"-1,000\"\n\"-1.000,50\"\n\u22125\n'-1e3\n'-.5",
            TableCsv.toCsv(t)
        )
        assertEquals(
            "Amount\n-1,000\n-1.000,50\n\u22125\n'-1e3\n'-.5",
            TableCsv.toTsv(t)
        )
    }

    @Test
    fun csvLeavesInnerTabsUnquotedAndUnguarded() {
        val t = table(listOf("K", "V"), listOf("x\t=b", "tab\tonly"))
        assertEquals("K,V\nx\t=b,tab\tonly", TableCsv.toCsv(t))
        assertEquals("K\tV\nx =b\ttab only", TableCsv.toTsv(t))
    }

    @Test
    fun narrowUnicodeHeaderIsPaddedAndHeaderOnlyTableIsEscaped() {
        val narrow = MdBlock.Table(
            header = cells(listOf("\u03A9")),
            align = listOf(MdAlign.START),
            rows = listOf(cells(listOf("\u03B1,\u03B2", "\"\u03B3\"")))
        )
        assertEquals("\u03A9,\n\"\u03B1,\u03B2\",\"\"\"\u03B3\"\"\"", TableCsv.toCsv(narrow))
        assertEquals("\u03A9\t\n\u03B1,\u03B2\t\"\"\"\u03B3\"\"\"", TableCsv.toTsv(narrow))
        assertEquals(
            listOf(listOf("\u03A9", ""), listOf("\u03B1,\u03B2", "\"\u03B3\"")),
            parseCsv(TableCsv.toCsv(narrow))
        )

        val headerOnly = table(listOf("\"Name\"", "\u00DCn\u00EFc\u00F6d\u00E9, Ltd"))
        assertEquals("\"\"\"Name\"\"\",\"\u00DCn\u00EFc\u00F6d\u00E9, Ltd\"", TableCsv.toCsv(headerOnly))
        assertEquals("\"\"\"Name\"\"\"\t\u00DCn\u00EFc\u00F6d\u00E9, Ltd", TableCsv.toTsv(headerOnly))
    }
}
