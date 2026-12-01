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

class Orbit04MarkdownCodeWorkflowAcceptanceTest {

    private val emoji = "\uD83D\uDE00"

    private fun texts(code: String, tokens: List<CodeToken>, kind: CodeTokenKind): List<String> =
        tokens.filter { it.kind == kind }.map { code.substring(it.start, it.end) }

    @Test
    fun documentCodeBlockHighlightsSameTokensWhileStreamingAndAfterClose() {
        val full = "Intro.\n<pdf title=\"Build notes\">\n# Build\n```kotlin\nval x = 1\n```\n</pdf>"
        val partial = full.substring(0, full.indexOf("val x = 1") + "val x = 1\n".length)

        val streamingParts = PdfMarkdown.splitReply(partial)
        assertEquals(ReplyPart.Text("Intro."), streamingParts.first())
        val streamingDoc = streamingParts.last() as ReplyPart.Document
        assertEquals("Build notes", streamingDoc.title)
        assertFalse(streamingDoc.complete)
        val streamingBlocks = MarkdownParser.parse(streamingDoc.markdown)
        assertEquals(MdBlock.Heading(1, listOf(MdSpan("Build"))), streamingBlocks[0])
        val streamingCode = streamingBlocks[1] as MdBlock.CodeBlock
        assertEquals(MdBlock.CodeBlock("kotlin", "val x = 1", false), streamingCode)

        val finalDoc = PdfMarkdown.splitReply(full).last() as ReplyPart.Document
        assertTrue(finalDoc.complete)
        val finalCode = MarkdownParser.parse(finalDoc.markdown)[1] as MdBlock.CodeBlock
        assertEquals(MdBlock.CodeBlock("kotlin", "val x = 1", true), finalCode)

        val expected = listOf(
            CodeToken(0, 3, CodeTokenKind.KEYWORD),
            CodeToken(3, 8, CodeTokenKind.PLAIN),
            CodeToken(8, 9, CodeTokenKind.NUMBER)
        )
        assertEquals(expected, CodeHighlighter.tokenize(streamingCode.code, streamingCode.language))
        assertEquals(expected, CodeHighlighter.tokenize(finalCode.code, finalCode.language))
    }

    @Test
    fun untitledDocumentHeadingUnescapesDelimitersAndFileNameStripsThem() {
        val reply = "<pdf>\n# Price \\*not bold\\* \\_x\\_\nBody\n</pdf>"
        val doc = PdfMarkdown.splitReply(reply).single() as ReplyPart.Document
        assertTrue(doc.complete)
        assertEquals("Price *not bold* _x_", doc.title)

        assertEquals(
            listOf(
                MdBlock.Heading(1, listOf(MdSpan("Price *not bold* _x_"))),
                MdBlock.Paragraph(listOf(MdSpan("Body")))
            ),
            MarkdownParser.parse(doc.markdown)
        )
        assertEquals("Price not bold _x_.pdf", PdfMarkdown.fileName(doc.title))
    }

    @Test
    fun unicodeTableWithEscapedPipeRendersAndSpeaksTheSameCellText() {
        val md = "| 名前 | 値 |\n| :-- | --: |\n| 東京 \\| 大阪 | はい |"

        val table = MarkdownParser.parse(md).single() as MdBlock.Table
        assertEquals(listOf(MdAlign.START, MdAlign.END), table.align)
        assertEquals(listOf(listOf(MdSpan("名前")), listOf(MdSpan("値"))), table.header)
        assertEquals(
            listOf(listOf(listOf(MdSpan("東京 | 大阪")), listOf(MdSpan("はい")))),
            table.rows
        )

        assertEquals("名前, 値\n\n東京 | 大阪, はい", SpeakableText.fromMarkdown(md))
    }

    @Test
    fun tildeFencedBashKeepsInnerBacktickLineForHighlightingButIsOneSpokenNote() {
        val md = "Run:\n~~~bash\necho 'C:\\dir\\' # note\n```\nexit 0\n~~~\nDone."
        val code = "echo 'C:\\dir\\' # note\n```\nexit 0"

        val blocks = MarkdownParser.parse(md)
        assertEquals(
            listOf(
                MdBlock.Paragraph(listOf(MdSpan("Run:"))),
                MdBlock.CodeBlock("bash", code, true),
                MdBlock.Paragraph(listOf(MdSpan("Done.")))
            ),
            blocks
        )

        val tokens = CodeHighlighter.tokenize(code, "bash")
        assertEquals(listOf("'C:\\dir\\'"), texts(code, tokens, CodeTokenKind.STRING))
        assertEquals(listOf("# note"), texts(code, tokens, CodeTokenKind.COMMENT))
        assertEquals(listOf("exit"), texts(code, tokens, CodeTokenKind.KEYWORD))
        assertEquals(listOf("0"), texts(code, tokens, CodeTokenKind.NUMBER))

        val spoken = SpeakableText.fromMarkdown(md)
        assertEquals("Run:\n${SpeakableText.CODE_BLOCK_NOTE}\nDone.", spoken)
        assertFalse(spoken.contains("exit"))
    }

    @Test
    fun unicodeDocumentReplyBecomesCardAtOpenTagAndCompletesOnlyAtLastChar() {
        val content = "前文 $emoji\n<pdf title=\"報告\">\n## 概要 $emoji\n```kotlin\nval s = \"東京\"\n```\n</pdf>"
        val openEnd = content.indexOf('>') + 1

        for (n in 0..content.length) {
            val prefix = content.substring(0, n)
            val parts = PdfMarkdown.splitReply(prefix)
            if (n < openEnd) {
                assertFalse("prefix $n", PdfMarkdown.hasDocument(prefix))
                assertEquals(listOf(ReplyPart.Text(prefix)), parts)
            } else {
                assertTrue("prefix $n", PdfMarkdown.hasDocument(prefix))
                assertEquals(ReplyPart.Text("前文 $emoji"), parts.first())
                val doc = parts.last() as ReplyPart.Document
                assertEquals("報告", doc.title)
                assertEquals("prefix $n", n == content.length, doc.complete)
                MarkdownParser.parse(doc.markdown)
            }
        }

        val doc = PdfMarkdown.splitReply(content).last() as ReplyPart.Document
        val blocks = MarkdownParser.parse(doc.markdown)
        assertEquals(MdBlock.Heading(2, listOf(MdSpan("概要 $emoji"))), blocks[0])
        val code = blocks[1] as MdBlock.CodeBlock
        assertEquals(MdBlock.CodeBlock("kotlin", "val s = \"東京\"", true), code)
        assertEquals(
            listOf(
                CodeToken(0, 3, CodeTokenKind.KEYWORD),
                CodeToken(3, 8, CodeTokenKind.PLAIN),
                CodeToken(8, 12, CodeTokenKind.STRING)
            ),
            CodeHighlighter.tokenize(code.code, code.language)
        )
    }

    @Test
    fun unicodeLinkWithParenthesisedUrlRendersAndSpeaksTheSameLabel() {
        val safe = "見る [ドキュメント](https://example.com/a_(b)) 今"
        val spans = (MarkdownParser.parse(safe).single() as MdBlock.Paragraph).spans
        assertEquals(
            listOf(
                MdSpan("見る "),
                MdSpan("ドキュメント", url = "https://example.com/a_(b)"),
                MdSpan(" 今")
            ),
            spans
        )
        assertEquals(spans.joinToString("") { it.text }, SpeakableText.fromMarkdown(safe))

        val unsafe = "[開く](javascript:alert(1))"
        assertEquals(listOf(MdSpan("開く", url = null)), MarkdownParser.parseInline(unsafe))
        assertEquals("開く", SpeakableText.fromMarkdown(unsafe))
    }

    @Test
    fun streamingPythonFenceSpeaksOneStableNoteWhileStringTokenGrowsToItsCloser() {
        val partial = "Try:\n```python\nprint(\"日本"
        val full = "Try:\n```python\nprint(\"日本\")\n```"

        val partialCode = MarkdownParser.parse(partial)[1] as MdBlock.CodeBlock
        assertEquals(MdBlock.CodeBlock("python", "print(\"日本", false), partialCode)
        assertEquals(
            listOf(CodeToken(0, 6, CodeTokenKind.PLAIN), CodeToken(6, 9, CodeTokenKind.STRING)),
            CodeHighlighter.tokenize(partialCode.code, partialCode.language)
        )

        val fullCode = MarkdownParser.parse(full)[1] as MdBlock.CodeBlock
        assertEquals(MdBlock.CodeBlock("python", "print(\"日本\")", true), fullCode)
        assertEquals(
            listOf(
                CodeToken(0, 6, CodeTokenKind.PLAIN),
                CodeToken(6, 10, CodeTokenKind.STRING),
                CodeToken(10, 11, CodeTokenKind.PLAIN)
            ),
            CodeHighlighter.tokenize(fullCode.code, fullCode.language)
        )

        val expectedSpeech = "Try:\n${SpeakableText.CODE_BLOCK_NOTE}"
        assertEquals(expectedSpeech, SpeakableText.fromMarkdown(partial))
        assertEquals(expectedSpeech, SpeakableText.fromMarkdown(full))
    }
}
