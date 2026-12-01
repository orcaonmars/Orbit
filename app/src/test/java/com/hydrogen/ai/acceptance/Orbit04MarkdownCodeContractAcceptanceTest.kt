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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit04MarkdownCodeContractAcceptanceTest {

    private fun highlight(code: String, language: String): List<CodeToken> {
        val tokens = CodeHighlighter.tokenize(code, language)
        assertEquals("tokens must cover the code exactly", code, tokens.joinToString("") { code.substring(it.start, it.end) })
        return tokens
    }

    private fun texts(code: String, tokens: List<CodeToken>, kind: CodeTokenKind): List<String> =
        tokens.filter { it.kind == kind }.map { code.substring(it.start, it.end) }

    @Test
    fun streamingFenceMovesFromOpenToClosedAndCrlfRendersTheSame() {
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(MdSpan("Intro"))), MdBlock.CodeBlock("", "", closed = false)),
            MarkdownParser.parse("Intro\n```")
        )
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(MdSpan("Intro"))), MdBlock.CodeBlock("kotlin", "val a = 1", closed = false)),
            MarkdownParser.parse("Intro\n```kotlin\nval a = 1")
        )
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(MdSpan("Intro"))), MdBlock.CodeBlock("kotlin", "val a = 1", closed = true)),
            MarkdownParser.parse("Intro\n```kotlin\nval a = 1\n```")
        )
        val finalLf = "Intro\n```kotlin\nval a = 1\n```\nAfter"
        val expected = listOf(
            MdBlock.Paragraph(listOf(MdSpan("Intro"))),
            MdBlock.CodeBlock("kotlin", "val a = 1", closed = true),
            MdBlock.Paragraph(listOf(MdSpan("After")))
        )
        assertEquals(expected, MarkdownParser.parse(finalLf))
        assertEquals(expected, MarkdownParser.parse(finalLf.replace("\n", "\r\n")))
        assertEquals(MarkdownParser.parse(finalLf), MarkdownParser.parse(finalLf))
    }

    @Test
    fun tildeFenceIsClosedOnlyByAnEqualOrLongerTildeRun() {
        val md = "~~~~md\n```\ninner\n```\n~~~\n~~~~\nTail"
        assertEquals(
            listOf(
                MdBlock.CodeBlock("md", "```\ninner\n```\n~~~", closed = true),
                MdBlock.Paragraph(listOf(MdSpan("Tail")))
            ),
            MarkdownParser.parse(md)
        )
    }

    @Test
    fun unicodeCodeBlockIsKeptVerbatimAndHighlightedByItsLanguage() {
        val line = "    s = \"h\u00e9llo \uD83D\uDE00\"  # \u6ce8\u91ca"
        val block = MarkdownParser.parse("```python\n$line\n```").single() as MdBlock.CodeBlock
        assertEquals(line, block.code)
        assertTrue(block.closed)

        val tokens = highlight(block.code, block.language)
        assertEquals(
            listOf(
                CodeTokenKind.PLAIN to "    s = ",
                CodeTokenKind.STRING to "\"h\u00e9llo \uD83D\uDE00\"",
                CodeTokenKind.PLAIN to "  ",
                CodeTokenKind.COMMENT to "# \u6ce8\u91ca"
            ),
            tokens.map { it.kind to block.code.substring(it.start, it.end) }
        )
    }

    @Test
    fun escapedBlockMarkersAndLinkBracketsRenderAsLiteralText() {
        val md = "\\# not heading\n\\- not a list\n1\\. not numbered\n\\> not quote\n\\[label\\](https://example.com)"
        assertEquals(
            listOf(
                MdBlock.Paragraph(
                    listOf(MdSpan("# not heading\n- not a list\n1. not numbered\n> not quote\n[label](https://example.com)"))
                )
            ),
            MarkdownParser.parse(md)
        )
        assertEquals(
            listOf(MdSpan("a ] b", url = "https://example.com/x")),
            MarkdownParser.parseInline("[a \\] b](https://example.com/x)")
        )
    }

    @Test
    fun unicodeListItemKeepsBoldContinuationAndLinkSpans() {
        val md = "- **\u91cd\u8981** \u2014 caf\u00e9\n  [\u6587\u66f8](https://example.com/doc)\n- second"
        assertEquals(
            listOf(
                MdBlock.ListItem(
                    "\u2022", 0,
                    listOf(
                        MdSpan("\u91cd\u8981", bold = true),
                        MdSpan(" \u2014 caf\u00e9\n"),
                        MdSpan("\u6587\u66f8", url = "https://example.com/doc")
                    )
                ),
                MdBlock.ListItem("\u2022", 0, listOf(MdSpan("second")))
            ),
            MarkdownParser.parse(md)
        )
    }

    @Test
    fun streamingInlineDelimitersStayLiteralUntilTheirCloserArrives() {
        assertEquals(listOf(MdSpan("Total **42")), MarkdownParser.parseInline("Total **42"))
        assertEquals(
            listOf(MdSpan("Total "), MdSpan("42", bold = true), MdSpan(" items")),
            MarkdownParser.parseInline("Total **42** items")
        )

        assertEquals(listOf(MdSpan("an *emph")), MarkdownParser.parseInline("an *emph"))
        assertEquals(
            listOf(MdSpan("an "), MdSpan("emph", italic = true), MdSpan(" word")),
            MarkdownParser.parseInline("an *emph* word")
        )

        assertEquals(listOf(MdSpan("call `fn(")), MarkdownParser.parseInline("call `fn("))
        assertEquals(
            listOf(MdSpan("call "), MdSpan("fn()", code = true), MdSpan(" now")),
            MarkdownParser.parseInline("call `fn()` now")
        )
    }

    @Test
    fun unicodeTableKeepsAlignmentPadsShortRowsAndUnescapesPipes() {
        val md = "| \u540d\u524d | \u5024 | \u5099\u8003 |\n|:---:|---:|:--|\n| `a|b` | 1 |\n| \uD83D\uDE00 | \\| | x |"
        val expected = MdBlock.Table(
            header = listOf(listOf(MdSpan("\u540d\u524d")), listOf(MdSpan("\u5024")), listOf(MdSpan("\u5099\u8003"))),
            align = listOf(MdAlign.CENTER, MdAlign.END, MdAlign.START),
            rows = listOf(
                listOf(listOf(MdSpan("a|b", code = true)), listOf(MdSpan("1")), emptyList()),
                listOf(listOf(MdSpan("\uD83D\uDE00")), listOf(MdSpan("|")), listOf(MdSpan("x")))
            )
        )
        assertEquals(listOf(expected), MarkdownParser.parse(md))
    }

    @Test
    fun escapedQuotesKeepCommentMarkersInsideStrings() {
        val java = "var s = \"a // not \\\" end\"; // real"
        val javaTokens = highlight(java, "java")
        assertEquals(listOf("var"), texts(java, javaTokens, CodeTokenKind.KEYWORD))
        assertEquals(listOf("\"a // not \\\" end\""), texts(java, javaTokens, CodeTokenKind.STRING))
        assertEquals(listOf("// real"), texts(java, javaTokens, CodeTokenKind.COMMENT))

        val json = """{"k": "a\\", "n": 2}"""
        val jsonTokens = highlight(json, "json")
        assertEquals(listOf("\"k\"", "\"a\\\\\"", "\"n\""), texts(json, jsonTokens, CodeTokenKind.STRING))
        assertEquals(listOf("2"), texts(json, jsonTokens, CodeTokenKind.NUMBER))
        assertTrue(texts(json, jsonTokens, CodeTokenKind.COMMENT).isEmpty())

        val py = "x = 'it\\'s # not' # yes"
        val pyTokens = highlight(py, "python")
        assertEquals(listOf("'it\\'s # not'"), texts(py, pyTokens, CodeTokenKind.STRING))
        assertEquals(listOf("# yes"), texts(py, pyTokens, CodeTokenKind.COMMENT))
    }

    @Test
    fun rustUnicodeAndEscapedCharLiteralsAreStringsWhileLifetimesStayPlain() {
        val rust = "let c = '\u00e9'; let e = '\\u{1F600}'; fn f<'a>(s: &'a str) {}"
        val tokens = highlight(rust, "rs")
        assertEquals(listOf("'\u00e9'", "'\\u{1F600}'"), texts(rust, tokens, CodeTokenKind.STRING))
        assertEquals(listOf("let", "let", "fn"), texts(rust, tokens, CodeTokenKind.KEYWORD))
        assertTrue(texts(rust, tokens, CodeTokenKind.NUMBER).isEmpty())
    }

    @Test
    fun streamingDocumentGoesFromPartialTagToIncompleteToCompleteCard() {
        val partialTag = "Draft:\n<pdf tit"
        assertFalse(PdfMarkdown.hasDocument(partialTag))
        assertEquals(listOf(ReplyPart.Text(partialTag)), PdfMarkdown.splitReply(partialTag))

        val title = "Caf\u00e9 \u8a08\u753b"
        val opened = "Draft:\n<pdf title=\"$title\">\n# Plan"
        assertTrue(PdfMarkdown.hasDocument(opened))
        assertEquals(
            listOf(ReplyPart.Text("Draft:"), ReplyPart.Document(title, "# Plan", complete = false)),
            PdfMarkdown.splitReply(opened)
        )

        val finished = "$opened\n- \u2460 step\n</pdf>\nDone."
        val parts = PdfMarkdown.splitReply(finished)
        assertEquals(
            listOf(
                ReplyPart.Text("Draft:"),
                ReplyPart.Document(title, "# Plan\n- \u2460 step", complete = true),
                ReplyPart.Text("Done.")
            ),
            parts
        )
        assertEquals("Draft:\n\n# Plan\n- \u2460 step\n\nDone.", PdfMarkdown.plainText(finished))
        assertEquals(
            listOf(
                MdBlock.Heading(1, listOf(MdSpan("Plan"))),
                MdBlock.ListItem("\u2022", 0, listOf(MdSpan("\u2460 step")))
            ),
            MarkdownParser.parse((parts[1] as ReplyPart.Document).markdown)
        )
    }

    @Test
    fun doubleBacktickCodeSpanContainingSingleBacktickProtectsExampleTags() {
        val content = "Use ``a ` <pdf>x</pdf>`` then\n<pdf title='Real'>Body</pdf>"
        assertTrue(PdfMarkdown.hasDocument(content))
        assertEquals(
            listOf(
                ReplyPart.Text("Use ``a ` <pdf>x</pdf>`` then"),
                ReplyPart.Document("Real", "Body", complete = true)
            ),
            PdfMarkdown.splitReply(content)
        )
        assertEquals("Use ``a ` <pdf>x</pdf>`` then\nBody", PdfMarkdown.plainText(content))
    }

    @Test
    fun longUnicodeHeadingTitleIsTruncatedAndBecomesSafeFileName() {
        val heading = "\u5b57".repeat(70)
        val doc = PdfMarkdown.splitReply("<pdf>\n## $heading\nbody\n</pdf>").single() as ReplyPart.Document
        val expectedTitle = "\u5b57".repeat(59) + "\u2026"
        assertEquals(expectedTitle, doc.title)
        assertEquals("## $heading\nbody", doc.markdown)
        assertTrue(doc.complete)
        assertEquals("\u5b57".repeat(59) + ".pdf", PdfMarkdown.fileName(doc.title))
        assertEquals("\u8ba1\u5212 A B.pdf", PdfMarkdown.fileName("\u8ba1\u5212: A/B"))
    }
}
