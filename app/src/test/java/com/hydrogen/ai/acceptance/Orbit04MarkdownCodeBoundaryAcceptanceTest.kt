package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CodeHighlighter
import com.hydrogen.ai.model.CodeToken
import com.hydrogen.ai.model.CodeTokenKind
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.ReplyPart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit04MarkdownCodeBoundaryAcceptanceTest {

    @Test
    fun inputBeyondParserCapIsCutAtTheCapAndKeptAsOneParagraph() {
        val max = MarkdownParser.MAX_INPUT_CHARS
        val blocks = MarkdownParser.parse("日".repeat(max) + "尾尾")
        assertEquals(listOf(MdBlock.Paragraph(listOf(MdSpan("日".repeat(max))))), blocks)
    }

    @Test
    fun streamingUnicodeLinkStaysLiteralUntilDestinationCloses() {
        val full = "见 [文档](https://example.com/a) 😀"
        val close = full.indexOf(')')
        for (end in 1 until close) {
            val prefix = full.substring(0, end)
            assertEquals(prefix, listOf(MdSpan(prefix)), MarkdownParser.parseInline(prefix))
        }
        val link = MdSpan("文档", url = "https://example.com/a")
        assertEquals(listOf(MdSpan("见 "), link), MarkdownParser.parseInline(full.substring(0, close + 1)))
        assertEquals(listOf(MdSpan("见 "), link, MdSpan(" 😀")), MarkdownParser.parseInline(full))
    }

    @Test
    fun backslashParityDecidesWhetherTheNextDelimiterFormats() {
        // Two backslashes: an escaped backslash, then a real italic run.
        assertEquals(
            listOf(MdSpan("\\"), MdSpan("x", italic = true)),
            MarkdownParser.parseInline("\\\\*x*")
        )
        // Three backslashes: an escaped backslash, then an escaped star, so nothing formats.
        assertEquals(listOf(MdSpan("\\*x*")), MarkdownParser.parseInline("\\\\\\*x*"))
        // A backslash before a non-escapable char, and a trailing backslash, are kept verbatim.
        val literal = "\\d+ 日本 \\"
        assertEquals(listOf(MdSpan(literal)), MarkdownParser.parseInline(literal))
    }

    @Test
    fun codeSpansAreAtomicInheritOuterBoldAndIgnoreEmptyPairs() {
        assertEquals(listOf(MdSpan("a `` b")), MarkdownParser.parseInline("a `` b"))
        assertEquals(
            listOf(MdSpan("**日本**", code = true), MdSpan(" 😀")),
            MarkdownParser.parseInline("`**日本**` 😀")
        )
        assertEquals(
            listOf(
                MdSpan("a ", bold = true),
                MdSpan("b", bold = true, code = true),
                MdSpan(" c", bold = true)
            ),
            MarkdownParser.parseInline("**a `b` c**")
        )
    }

    @Test
    fun blankAndMarkerOnlyInputsProduceStableMinimalBlocks() {
        assertTrue(MarkdownParser.parse("\n\n   \n\t").isEmpty())
        assertTrue(MarkdownParser.parseInline("").isEmpty())
        assertEquals(listOf(MdBlock.CodeBlock("", "", closed = false)), MarkdownParser.parse("```"))
        assertEquals(listOf(MdBlock.CodeBlock("", "", closed = true)), MarkdownParser.parse("```\n```"))
        assertEquals(listOf(MdBlock.Quote(emptyList())), MarkdownParser.parse(">"))
        assertEquals(listOf(MdBlock.Paragraph(listOf(MdSpan("#")))), MarkdownParser.parse("#"))
        assertEquals(listOf(CodeToken(0, 3, CodeTokenKind.PLAIN)), CodeHighlighter.tokenize("   ", "kotlin"))
    }

    @Test
    fun backtickFenceIgnoresTildeRunsAndCloserLinesWithTrailingText() {
        val md = "```js\n~~~\n``` not closer\n  中文 ✓\n   ```\nafter"
        assertEquals(
            listOf(
                MdBlock.CodeBlock("js", "~~~\n``` not closer\n  中文 ✓", closed = true),
                MdBlock.Paragraph(listOf(MdSpan("after")))
            ),
            MarkdownParser.parse(md)
        )
    }

    @Test
    fun tableRowAndColumnCapsSpillExtraContentIntoParagraphs() {
        val rowCount = MarkdownParser.MAX_TABLE_ROWS + 100
        val rowLines = (0 until rowCount).map { "| r$it | 日$it |" }
        val blocks = MarkdownParser.parse((listOf("| 名 | 值 |", "|:--|--:|") + rowLines).joinToString("\n"))
        assertEquals(2, blocks.size)
        val table = blocks[0] as MdBlock.Table
        assertEquals(listOf(MdAlign.START, MdAlign.END), table.align)
        assertEquals(listOf(listOf(MdSpan("名")), listOf(MdSpan("值"))), table.header)
        assertEquals(MarkdownParser.MAX_TABLE_ROWS, table.rows.size)
        assertEquals(listOf(listOf(MdSpan("r499")), listOf(MdSpan("日499"))), table.rows.last())
        val spill = rowLines.drop(MarkdownParser.MAX_TABLE_ROWS).joinToString("\n")
        assertEquals(MdBlock.Paragraph(listOf(MdSpan(spill))), blocks[1])

        fun row(n: Int, cell: (Int) -> String) = (0 until n).joinToString(" | ", "| ", " |") { cell(it) }
        val maxCols = MarkdownParser.MAX_TABLE_COLUMNS
        val atCap = MarkdownParser.parse(row(maxCols) { "c$it" } + "\n" + row(maxCols) { "---" })
        assertEquals(maxCols, (atCap.single() as MdBlock.Table).align.size)
        val overHeader = row(maxCols + 1) { "c$it" }
        val overDelimiter = row(maxCols + 1) { "---" }
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(MdSpan("$overHeader\n$overDelimiter")))),
            MarkdownParser.parse("$overHeader\n$overDelimiter")
        )
    }

    @Test
    fun stringOpenedBeforeHighlightCapEndsExactlyAtTheCapEvenMidSurrogatePair() {
        val max = CodeHighlighter.MAX_INPUT_CHARS
        val code = "val s = \"" + "😀".repeat(max / 2)
        assertTrue(code.length > max)
        assertTrue(Character.isHighSurrogate(code[max - 1]))
        assertEquals(
            listOf(
                CodeToken(0, 3, CodeTokenKind.KEYWORD),
                CodeToken(3, 8, CodeTokenKind.PLAIN),
                CodeToken(8, max, CodeTokenKind.STRING)
            ),
            CodeHighlighter.tokenize(code, "kotlin")
        )
    }

    @Test
    fun headingLevelsStopAtSixAndRequireSpaceForUnicodeTitles() {
        assertEquals(listOf(MdBlock.Heading(6, listOf(MdSpan("六")))), MarkdownParser.parse("###### 六"))
        assertEquals(listOf(MdBlock.Paragraph(listOf(MdSpan("####### 七")))), MarkdownParser.parse("####### 七"))
        assertEquals(listOf(MdBlock.Paragraph(listOf(MdSpan("#七")))), MarkdownParser.parse("#七"))
        assertEquals(listOf(MdBlock.Heading(2, listOf(MdSpan("标题")))), MarkdownParser.parse("## 标题 ##"))
        assertEquals(
            listOf(MdBlock.Heading(1, listOf(MdSpan("粗", bold = true), MdSpan(" 体")))),
            MarkdownParser.parse("# **粗** 体")
        )
    }

    @Test
    fun underscoreItalicNeedsNonLetterAfterCloserWhileStarDoesNotForCjk() {
        assertEquals(
            listOf(MdSpan("日本", italic = true), MdSpan("。")),
            MarkdownParser.parseInline("_日本_。")
        )
        assertEquals(listOf(MdSpan("_日本_語")), MarkdownParser.parseInline("_日本_語"))
        assertEquals(
            listOf(MdSpan("日本", italic = true), MdSpan("語")),
            MarkdownParser.parseInline("*日本*語")
        )
    }

    @Test
    fun listMarkersNormaliseParenNumbersCapIndentAndDigitCount() {
        val md = "3) 第三项\n+ 加号\n\t- 子项\n            - 深"
        assertEquals(
            listOf(
                MdBlock.ListItem("3.", 0, listOf(MdSpan("第三项"))),
                MdBlock.ListItem("•", 0, listOf(MdSpan("加号"))),
                MdBlock.ListItem("•", 2, listOf(MdSpan("子项"))),
                MdBlock.ListItem("•", 4, listOf(MdSpan("深")))
            ),
            MarkdownParser.parse(md)
        )
        assertEquals(
            listOf(MdBlock.ListItem("123456789.", 0, listOf(MdSpan("九位")))),
            MarkdownParser.parse("123456789. 九位")
        )
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(MdSpan("1234567890. 十位")))),
            MarkdownParser.parse("1234567890. 十位")
        )
    }

    @Test
    fun curlyQuotedUnicodeTitleAtLengthBoundIsKeptVerbatim() {
        val title = "题".repeat(160)
        val content = "<pdf title=“$title”>\n# 正文\n</pdf>"
        assertTrue(PdfMarkdown.hasDocument(content))
        assertEquals(
            listOf(ReplyPart.Document(title, "# 正文", complete = true)),
            PdfMarkdown.splitReply(content)
        )
    }
}
