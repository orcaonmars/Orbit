package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.TableCsv
import com.hydrogen.ai.model.ThinkingSplitter
import com.hydrogen.ai.model.ThoughtLineText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release acceptance flows for exporting a model reply's table: ThinkingSplitter separates thinking from the answer,
 * MarkdownParser turns the answer into a table, and TableCsv produces CSV and TSV.
 */
class Orbit28CsvFormatWorkflowAcceptanceTest {

    private fun cells(vararg texts: String): List<List<MdSpan>> = texts.map { listOf(MdSpan(it)) }

    private fun table(header: List<List<MdSpan>>, vararg rows: List<List<MdSpan>>): MdBlock.Table =
        MdBlock.Table(header, List(header.size) { MdAlign.START }, rows.toList())

    private fun parseSingleTable(markdown: String): MdBlock.Table =
        MarkdownParser.parse(markdown).filterIsInstance<MdBlock.Table>().single()

    /** Feeds [chunks] in order and joins the released parts, as the stream reader does. */
    private fun stream(chunks: List<String>): ThinkingSplitter.Part {
        val splitter = ThinkingSplitter()
        val answer = StringBuilder()
        val thinking = StringBuilder()
        (chunks.map { splitter.feed(it) } + splitter.finish()).forEach {
            answer.append(it.answer)
            thinking.append(it.thinking)
        }
        return ThinkingSplitter.Part(answer.toString(), thinking.toString())
    }

    @Test
    fun thinkThenTableReplyExportsOnlyTheAnswerTable() {
        val reply = "<think>\nmake a table\n</think>\n\n| City | Pop |\n|---|--:|\n| Paris | 2.1 |\n| Rome | 2.8 |"
        val part = ThinkingSplitter.split(reply)
        assertEquals("\nmake a table\n", part.thinking)

        val t = parseSingleTable(part.answer)
        val csv = TableCsv.toCsv(t)
        val tsv = TableCsv.toTsv(t)
        assertEquals("City,Pop\nParis,2.1\nRome,2.8", csv)
        assertEquals("City\tPop\nParis\t2.1\nRome\t2.8", tsv)
        assertFalse(csv.contains("make a table"))
        assertFalse(tsv.contains("make a table"))
    }

    @Test
    fun streamedReplySplitInsideTagsAndRowsExportsSameAsWholeReply() {
        val chunks = listOf("<thi", "nk>plan</th", "ink>\n| A | B |\n|---", "|---|\n| 1,000 | say \"hi\" |")
        val streamed = stream(chunks)
        val whole = ThinkingSplitter.split(chunks.joinToString(""))
        assertEquals(whole, streamed)
        assertEquals("plan", streamed.thinking)

        val t = parseSingleTable(streamed.answer)
        assertEquals("A,B\n\"1,000\",\"say \"\"hi\"\"\"", TableCsv.toCsv(t))
        assertEquals("A\tB\n1,000\tsay \"hi\"", TableCsv.toTsv(t))
    }

    @Test
    fun orphanClosingTagReplyExportsGuardedFormulaTable() {
        val reply = "Need a formula column.\n</think>\n\n| X |\n|---|\n| =HYPERLINK(\"http://evil\") |"
        val part = ThinkingSplitter.split(reply)
        assertEquals("Need a formula column.\n", part.thinking)

        val t = parseSingleTable(part.answer)
        assertEquals("X\n\"'=HYPERLINK(\"\"http://evil\"\")\"", TableCsv.toCsv(t))
        assertEquals("X\n'=HYPERLINK(\"http://evil\")", TableCsv.toTsv(t))
    }

    @Test
    fun formattedAnswerTableAfterThinkingExportsPlainText() {
        val reply = "<think>format it</think>\n" +
            "| Name | Note |\n|---|---|\n| **Bold** | `code` and [link](https://example.com) |"
        val part = ThinkingSplitter.split(reply)
        assertEquals("format it", part.thinking)

        val t = parseSingleTable(part.answer)
        assertEquals("Name,Note\nBold,code and link", TableCsv.toCsv(t))
        assertEquals("Name\tNote\nBold\tcode and link", TableCsv.toTsv(t))
    }

    @Test
    fun reasoningTranscriptExportsThoughtLabelsThinkingAndAnswerColumns() {
        val first = ThinkingSplitter.split("<think>Two plus two.</think>\n\nThe answer is 4.")
        val second = ThinkingSplitter.split("Hello, world")
        val third = ThinkingSplitter.split("Check \"units\".\n</think>\n\n=A1*2 is the formula")

        val t = table(
            cells("Thought line", "Thinking", "Answer"),
            cells(ThoughtLineText.label(live = false, thinkingMs = 12_400), first.thinking, first.answer),
            cells(ThoughtLineText.label(live = false, thinkingMs = null), second.thinking, second.answer),
            cells(ThoughtLineText.label(live = false, thinkingMs = 250_000), third.thinking, third.answer)
        )

        assertEquals(
            "Thought line,Thinking,Answer\n" +
                "Thought for 12 seconds,Two plus two.,The answer is 4.\n" +
                "Show thinking,,\"Hello, world\"\n" +
                "Thought for 4 minutes,\"Check \"\"units\"\".\",'=A1*2 is the formula",
            TableCsv.toCsv(t)
        )
        assertEquals(
            "Thought line\tThinking\tAnswer\n" +
                "Thought for 12 seconds\tTwo plus two.\tThe answer is 4.\n" +
                "Show thinking\t\tHello, world\n" +
                "Thought for 4 minutes\tCheck \"units\".\t'=A1*2 is the formula",
            TableCsv.toTsv(t)
        )
    }

    @Test
    fun multilineThinkingIsCsvQuotedAndTsvFlattened() {
        val part = ThinkingSplitter.split("<think>\nstep one\nstep two\n</think>\nDone.")
        assertEquals("Done.", part.answer)

        val t = table(cells("Thinking", "Answer"), cells(part.thinking, part.answer))
        assertEquals("Thinking,Answer\n\"step one\nstep two\",Done.", TableCsv.toCsv(t))
        assertEquals("Thinking\tAnswer\nstep one step two\tDone.", TableCsv.toTsv(t))
    }

    @Test
    fun unicodeAnswerStreamedAfterSeparateCloseChunkSurvivesExport() {
        val answerText = "Z\u00fcrich, \u6771\u4eac \uD83D\uDE00 \"caf\u00e9\""
        val part = stream(listOf("<think>", "traduire", "</think>", answerText))
        assertEquals("traduire", part.thinking)
        assertEquals(answerText, part.answer)

        val t = table(cells("St\u00e4dte \u2713"), cells(part.answer))
        assertEquals(
            "St\u00e4dte \u2713\n\"Z\u00fcrich, \u6771\u4eac \uD83D\uDE00 \"\"caf\u00e9\"\"\"",
            TableCsv.toCsv(t)
        )
        assertEquals("St\u00e4dte \u2713\n$answerText", TableCsv.toTsv(t))
    }

    @Test
    fun exportIsIdenticalForEveryStreamingChunkSize() {
        val reply = "<think>plan, \"quoted\"</think>\n\n=SUM(A1:A2), then -5"
        val expectedCsv = "Thinking,Answer\n\"plan, \"\"quoted\"\"\",\"'=SUM(A1:A2), then -5\""
        val expectedTsv = "Thinking\tAnswer\nplan, \"quoted\"\t'=SUM(A1:A2), then -5"

        for (size in 1..reply.length) {
            val part = stream(reply.chunked(size))
            val t = table(cells("Thinking", "Answer"), cells(part.thinking, part.answer))
            assertEquals("chunk size $size", expectedCsv, TableCsv.toCsv(t))
            assertEquals("chunk size $size", expectedTsv, TableCsv.toTsv(t))
        }
        assertTrue(ThinkingSplitter().apply { feed(reply) }.sawThinkingBlock)
    }
}
