package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.TableCsv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CsvFormatRegressionTest {

    private fun cells(vararg texts: String): List<List<MdSpan>> = texts.map { listOf(MdSpan(it)) }

    private fun table(header: List<List<MdSpan>>, vararg rows: List<List<MdSpan>>): MdBlock.Table =
        MdBlock.Table(header, List(header.size) { MdAlign.START }, rows.toList())

    private fun parsed(markdown: String): MdBlock.Table =
        MarkdownParser.parse(markdown).filterIsInstance<MdBlock.Table>().single()

    @Test
    fun headerParsedFromMarkdownKeepsEscapedPipeCommaAndAccentsThroughBothFormats() {
        val t = parsed("| Price, € | a \\| b | \"Zoë\" |\n|---|---|---|\n| 1 | 2 | 3 |")
        assertEquals("\"Price, €\",a | b,\"\"\"Zoë\"\"\"\n1,2,3", TableCsv.toCsv(t))
        assertEquals("Price, €\ta | b\t\"\"\"Zoë\"\"\"\n1\t2\t3", TableCsv.toTsv(t))
    }

    @Test
    fun crAndCrlfInsideCellsStayQuotedInCsvAndCollapseToOneSpaceInTsv() {
        val t = table(cells("H1", "H2", "H3"), cells("a\r\nb", "x\t\r\ny", "c\rd"))
        assertEquals("H1,H2,H3\n\"a\r\nb\",\"x\t\r\ny\",\"c\rd\"", TableCsv.toCsv(t))
        assertEquals("H1\tH2\tH3\na b\tx y\tc d", TableCsv.toTsv(t))
    }

    @Test
    fun unicodeLineAndParagraphSeparatorsAreNotTreatedAsRowBreaks() {
        val cell = "a\u2028b\u2029c\u0085d"
        val t = table(cells("H"), cells(cell))
        val csv = TableCsv.toCsv(t)
        val tsv = TableCsv.toTsv(t)
        assertEquals("H\n$cell", csv)
        assertEquals("H\n$cell", tsv)
        assertEquals(2, csv.split("\n").size)
        assertEquals(2, tsv.split("\n").size)
    }

    @Test
    fun invisiblePrefixFollowedByTabOrCrIsGuardedInCsvAndFlattenedInTsv() {
        val t = table(cells("A", "B"), cells("\u200B\t5", "\u200B\r=1"))
        assertEquals("A,B\n'\u200B\t5,\"'\u200B\r=1\"", TableCsv.toCsv(t))
        assertEquals("A\tB\n\u200B 5\t\u200B =1", TableCsv.toTsv(t))
    }

    @Test
    fun nonAsciiDigitsAfterMinusAreGuardedWhileAsciiNegativeNumbersAreNot() {
        assertEquals("'-\u0661\u0662", TableCsv.guardFormula("-\u0661\u0662"))
        assertEquals("'-\uFF11\uFF12", TableCsv.guardFormula("-\uFF11\uFF12"))
        assertEquals("'-1.", TableCsv.guardFormula("-1."))
        assertEquals("'-.5", TableCsv.guardFormula("-.5"))
        val t = table(cells("N"), cells("-\u0661\u0662"), cells("-1.5"), cells("-\uFF11"))
        assertEquals("N\n'-\u0661\u0662\n-1.5\n'-\uFF11", TableCsv.toCsv(t))
        assertEquals("N\n'-\u0661\u0662\n-1.5\n'-\uFF11", TableCsv.toTsv(t))
    }

    @Test
    fun formulaCharactersAfterTheFirstMeaningfulCharacterAreNotGuarded() {
        val t = table(
            cells("A", "B", "C", "D", "E", "F"),
            cells("a=1", "1+1", "orcaonmars@users.noreply.github.com", "5-3", "Total -", "x, =y")
        )
        assertEquals("A,B,C,D,E,F\na=1,1+1,orcaonmars@users.noreply.github.com,5-3,Total -,\"x, =y\"", TableCsv.toCsv(t))
        assertEquals("A\tB\tC\tD\tE\tF\na=1\t1+1\torcaonmars@users.noreply.github.com\t5-3\tTotal -\tx, =y", TableCsv.toTsv(t))
    }

    @Test
    fun decomposedAccentsAreNotNormalisedInEitherFormat() {
        val header = "Cafe\u0301, Zu\u0308rich"
        val body = "\"n\u0303\""
        val t = table(cells(header), cells(body))
        val csv = TableCsv.toCsv(t)
        val tsv = TableCsv.toTsv(t)
        assertEquals("\"$header\"\n\"\"\"n\u0303\"\"\"", csv)
        assertEquals("$header\n\"\"\"n\u0303\"\"\"", tsv)
        assertFalse(csv.contains("\u00E9"))
        assertFalse(tsv.contains("\u00FC"))
    }

    @Test
    fun emojiJoinerAndTagSequencesSurviveWhileJoinerPrefixedFormulaIsGuarded() {
        val dev = "\uD83D\uDC69\u200D\uD83D\uDCBB"
        val england = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F"
        val rainbow = "\uD83C\uDFF3\uFE0F\u200D\uD83C\uDF08"
        val t = table(cells("$dev Dev, Ops", england), cells("\u200D+1", rainbow))
        assertEquals("\"$dev Dev, Ops\",$england\n'\u200D+1,$rainbow", TableCsv.toCsv(t))
        assertEquals("$dev Dev, Ops\t$england\n'\u200D+1\t$rainbow", TableCsv.toTsv(t))
    }
}
