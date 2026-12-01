package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.CodeHighlighter
import com.hydrogen.ai.model.CodeToken
import com.hydrogen.ai.model.CodeTokenKind
import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.model.ReplyPart
import com.hydrogen.ai.model.SpeakableText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit04MarkdownCodeRegressionAcceptanceTest {

    private fun texts(code: String, tokens: List<CodeToken>, kind: CodeTokenKind): List<String> =
        tokens.filter { it.kind == kind }.map { code.substring(it.start, it.end) }

    private fun plain(spans: List<MdSpan>): String = spans.joinToString("") { it.text }

    private fun codeBlock(markdown: String): MdBlock.CodeBlock =
        MarkdownParser.parse(markdown).single() as MdBlock.CodeBlock

    @Test
    fun rawDelimitersEndingInBackslashCloseGoAndBashStringsButNotEscapableJsTemplates() {
        val go = codeBlock("```go\np := `C:\\dir\\`\nq := `line\n// kept`\nreturn p\n```")
        assertTrue(go.closed)
        assertEquals("go", go.language)
        assertEquals("p := `C:\\dir\\`\nq := `line\n// kept`\nreturn p", go.code)
        val goTokens = CodeHighlighter.tokenize(go.code, go.language)
        assertEquals(listOf("`C:\\dir\\`", "`line\n// kept`"), texts(go.code, goTokens, CodeTokenKind.STRING))
        assertEquals(listOf("return"), texts(go.code, goTokens, CodeTokenKind.KEYWORD))
        assertTrue(texts(go.code, goTokens, CodeTokenKind.COMMENT).isEmpty())

        val bash = codeBlock("```sh\necho 'C:\\dir\\'\nexit 0\n```")
        assertTrue(bash.closed)
        val bashTokens = CodeHighlighter.tokenize(bash.code, bash.language)
        assertEquals(listOf("'C:\\dir\\'"), texts(bash.code, bashTokens, CodeTokenKind.STRING))
        assertEquals(listOf("exit"), texts(bash.code, bashTokens, CodeTokenKind.KEYWORD))
        assertEquals(listOf("0"), texts(bash.code, bashTokens, CodeTokenKind.NUMBER))

        // JS template literals honour backslash escapes, so the same text never closes.
        val js = "p = `C:\\dir\\`\nreturn p"
        val jsTokens = CodeHighlighter.tokenize(js, "js")
        assertEquals(listOf(js.substring(4)), texts(js, jsTokens, CodeTokenKind.STRING))
        assertTrue(texts(js, jsTokens, CodeTokenKind.KEYWORD).isEmpty())
    }

    @Test
    fun kotlinRawStringEndingInBackslashInsideDocumentFenceKeepsLaterCodeHighlighted() {
        val reply = "<pdf title=\"Paths\">\n# Paths\n```kotlin\nval p = \"\"\"C:\\dir\\\"\"\"\nval q = 1\n```\n</pdf>"
        val doc = PdfMarkdown.splitReply(reply).single() as ReplyPart.Document
        assertTrue(doc.complete)
        assertEquals("Paths", doc.title)

        val blocks = MarkdownParser.parse(doc.markdown)
        assertEquals(2, blocks.size)
        assertEquals(MdBlock.Heading(1, listOf(MdSpan("Paths"))), blocks[0])
        val code = blocks[1] as MdBlock.CodeBlock
        assertTrue(code.closed)
        assertEquals("kotlin", code.language)
        assertEquals("val p = \"\"\"C:\\dir\\\"\"\"\nval q = 1", code.code)

        val tokens = CodeHighlighter.tokenize(code.code, code.language)
        assertEquals(listOf("\"\"\"C:\\dir\\\"\"\""), texts(code.code, tokens, CodeTokenKind.STRING))
        assertEquals(listOf("val", "val"), texts(code.code, tokens, CodeTokenKind.KEYWORD))
        assertEquals(listOf("1"), texts(code.code, tokens, CodeTokenKind.NUMBER))

        assertEquals("Paths\n${SpeakableText.CODE_BLOCK_NOTE}", SpeakableText.fromMarkdown(doc.markdown))
    }

    @Test
    fun evenBackslashRunBeforeDocumentTagKeepsCardAndRendersOneBackslash() {
        val even = "Path C:\\\\<pdf title=\"Notes\">\n# \u65E5\u672C\u8A9E\u30E1\u30E2\n</pdf>"
        assertTrue(PdfMarkdown.hasDocument(even))
        val parts = PdfMarkdown.splitReply(even)
        assertEquals(
            listOf(
                ReplyPart.Text("Path C:\\\\"),
                ReplyPart.Document("Notes", "# \u65E5\u672C\u8A9E\u30E1\u30E2", complete = true)
            ),
            parts
        )
        val text = MarkdownParser.parse((parts[0] as ReplyPart.Text).markdown).single() as MdBlock.Paragraph
        assertEquals(listOf(MdSpan("Path C:\\")), text.spans)
        val heading = MarkdownParser.parse((parts[1] as ReplyPart.Document).markdown).single() as MdBlock.Heading
        assertEquals(listOf(MdSpan("\u65E5\u672C\u8A9E\u30E1\u30E2")), heading.spans)
        assertEquals("Path C:\\\\\n# \u65E5\u672C\u8A9E\u30E1\u30E2", PdfMarkdown.plainText(even))

        val odd = "Path C:\\\\\\<pdf title=\"Notes\">x</pdf>"
        assertFalse(PdfMarkdown.hasDocument(odd))
        assertEquals(listOf(ReplyPart.Text(odd)), PdfMarkdown.splitReply(odd))
        assertEquals(odd, PdfMarkdown.plainText(odd))
        val rendered = MarkdownParser.parse(odd).single() as MdBlock.Paragraph
        assertEquals("Path C:\\\\<pdf title=\"Notes\">x</pdf>", plain(rendered.spans))
    }

    @Test
    fun escapedBacktickDoesNotOpenCodeSpanSoFollowingDocumentTagsAreReal() {
        val content = "Tick \\`<pdf>Body</pdf>` end"
        assertTrue(PdfMarkdown.hasDocument(content))
        val parts = PdfMarkdown.splitReply(content)
        assertEquals(
            listOf(
                ReplyPart.Text("Tick \\`"),
                ReplyPart.Document("Body", "Body", complete = true),
                ReplyPart.Text("` end")
            ),
            parts
        )
        assertEquals(listOf(MdSpan("Tick `")), MarkdownParser.parseInline((parts[0] as ReplyPart.Text).markdown))
        assertEquals(listOf(MdSpan("` end")), MarkdownParser.parseInline((parts[2] as ReplyPart.Text).markdown))

        val unescaped = "Tick `<pdf>Body</pdf>` end"
        assertFalse(PdfMarkdown.hasDocument(unescaped))
        assertEquals(listOf(ReplyPart.Text(unescaped)), PdfMarkdown.splitReply(unescaped))
    }

    @Test
    fun codeSpanEndingInBackslashClosesAtNextBacktickInRenderingSpeechAndTagDetection() {
        val content = "Run `C:\\tmp\\` then `<pdf>`"
        assertEquals(
            listOf(
                MdSpan("Run "),
                MdSpan("C:\\tmp\\", code = true),
                MdSpan(" then "),
                MdSpan("<pdf>", code = true)
            ),
            MarkdownParser.parseInline(content)
        )
        assertEquals("Run C:\\tmp\\ then <pdf>", SpeakableText.fromMarkdown(content))
        assertFalse(PdfMarkdown.hasDocument(content))
        assertEquals(listOf(ReplyPart.Text(content)), PdfMarkdown.splitReply(content))
        assertEquals(content, PdfMarkdown.plainText(content))
    }

    @Test
    fun fourBacktickDocumentFenceProtectsNestedFenceAndClosingTagWhileStreamingAndAfterClose() {
        val content = "<pdf title=\"Guide\">\n# Guide\n\n````markdown\n```html\n</pdf>\n```\n````\n\nDone.\n</pdf>"

        val streamed = content.substring(0, content.indexOf("</pdf>") + "</pdf>".length)
        val partial = PdfMarkdown.splitReply(streamed).single() as ReplyPart.Document
        assertFalse(partial.complete)
        assertEquals("# Guide\n\n````markdown\n```html\n</pdf>", partial.markdown)
        val openBlocks = MarkdownParser.parse(partial.markdown)
        assertEquals(MdBlock.CodeBlock("markdown", "```html\n</pdf>", closed = false), openBlocks.last())

        val doc = PdfMarkdown.splitReply(content).single() as ReplyPart.Document
        assertTrue(doc.complete)
        assertEquals("Guide", doc.title)
        val expected = "# Guide\n\n````markdown\n```html\n</pdf>\n```\n````\n\nDone."
        assertEquals(expected, doc.markdown)
        assertEquals(expected, PdfMarkdown.plainText(content))

        assertEquals(
            listOf(
                MdBlock.Heading(1, listOf(MdSpan("Guide"))),
                MdBlock.CodeBlock("markdown", "```html\n</pdf>\n```", closed = true),
                MdBlock.Paragraph(listOf(MdSpan("Done.")))
            ),
            MarkdownParser.parse(doc.markdown)
        )
        assertEquals(
            "Guide\n\n${SpeakableText.CODE_BLOCK_NOTE}\n\nDone.",
            SpeakableText.fromMarkdown(doc.markdown)
        )
    }

    @Test
    fun fenceCloserBeyondParserCapLeavesBlockOpenAndHighlightingStopsAtItsOwnCap() {
        val opener = "```kotlin\n"
        val unit = "val x = 1\n"
        val small = codeBlock(opener + unit.repeat(3) + "```")
        assertTrue(small.closed)

        val huge = opener + unit.repeat(MarkdownParser.MAX_INPUT_CHARS / unit.length) + "```"
        assertTrue(huge.length > MarkdownParser.MAX_INPUT_CHARS)
        val block = codeBlock(huge)
        assertFalse(block.closed)
        assertEquals("kotlin", block.language)
        assertEquals(MarkdownParser.MAX_INPUT_CHARS - opener.length, block.code.length)
        assertFalse(block.code.contains("```"))

        val tokens = CodeHighlighter.tokenize(block.code, block.language)
        assertEquals(CodeHighlighter.MAX_INPUT_CHARS, tokens.last().end)
        val units = CodeHighlighter.MAX_INPUT_CHARS / unit.length
        assertEquals(units, tokens.count { it.kind == CodeTokenKind.KEYWORD })
        assertEquals(units, tokens.count { it.kind == CodeTokenKind.NUMBER })
    }

    @Test
    fun streamingUnicodeTableStaysParagraphUntilDelimiterRowMatchesHeaderColumns() {
        val header = "| \u540D | \u503C |"

        val onlyHeader = MarkdownParser.parse(header).single() as MdBlock.Paragraph
        assertEquals(header, plain(onlyHeader.spans))

        val shortDelimiter = "$header\n| --- |"
        val mismatched = MarkdownParser.parse(shortDelimiter).single() as MdBlock.Paragraph
        assertEquals(shortDelimiter, plain(mismatched.spans))

        val emptyTable = MarkdownParser.parse("$header\n| --- | --- |").single() as MdBlock.Table
        assertEquals(listOf(listOf(MdSpan("\u540D")), listOf(MdSpan("\u503C"))), emptyTable.header)
        assertEquals(listOf(MdAlign.START, MdAlign.START), emptyTable.align)
        assertTrue(emptyTable.rows.isEmpty())

        val withRow = MarkdownParser.parse("$header\n| --- | --- |\n| \uD83D\uDE00 | a \\| b |").single() as MdBlock.Table
        assertEquals(emptyTable.header, withRow.header)
        assertEquals(
            listOf(listOf(listOf(MdSpan("\uD83D\uDE00")), listOf(MdSpan("a | b")))),
            withRow.rows
        )
    }
}
