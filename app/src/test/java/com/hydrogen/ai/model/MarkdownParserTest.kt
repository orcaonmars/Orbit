package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {
    @Test
    fun boldClosersRespectBackslashParity() {
        for (delimiter in listOf("**", "__")) {
            for (count in 0..5) {
                val slashes = "\\".repeat(count)
                val literalSlashes = "\\".repeat(count / 2)
                val input = "Use ${delimiter}literal$slashes$delimiter markers."
                val expected = if (count % 2 == 1) {
                    listOf(MdSpan("Use ${delimiter}literal$literalSlashes$delimiter markers."))
                } else {
                    listOf(MdSpan("Use "), MdSpan("literal$literalSlashes", bold = true), MdSpan(" markers."))
                }
                assertEquals(expected, MarkdownParser.parseInline(input))
                if (count % 2 == 1) {
                    assertEquals(
                        listOf(
                            MdSpan("Use "),
                            MdSpan("literal$literalSlashes$delimiter inside", bold = true),
                            MdSpan(" after.")
                        ),
                        MarkdownParser.parseInline("Use ${delimiter}literal$slashes$delimiter inside$delimiter after.")
                    )
                }
            }
        }
    }

    @Test
    fun rendererInputCapDoesNotSplitAnEmojiInALongReply() {
        val cap = MarkdownParser.MAX_INPUT_CHARS
        val emoji = "\uD83D\uDE00"
        val crossingPrefix = "a".repeat(cap - 1)
        assertEquals(
            listOf(MdBlock.Paragraph(listOf(MdSpan(crossingPrefix)))),
            MarkdownParser.parse(crossingPrefix + emoji)
        )
        val exactFit = "a".repeat(cap - 2) + emoji
        for (input in listOf(exactFit, exactFit + "z")) {
            assertEquals(
                listOf(MdBlock.Paragraph(listOf(MdSpan(exactFit)))),
                MarkdownParser.parse(input)
            )
        }
    }

    @Test
    fun escapedItalicClosersStayLiteralInGrowingReplies() {
        for (delimiter in listOf("*", "_")) {
            for (size in listOf(16 * 1024, 64 * 1024)) {
                val intro = "Use ${delimiter}literal\\$delimiter markers. "
                val text = intro + "Ordinary prose. ".repeat(size / 16 + 1).take(size - intro.length)
                for (end in 4096..text.length step 4096) {
                    val prefix = text.substring(0, end)
                    assertEquals(
                        listOf(MdSpan(prefix.replace("\\$delimiter", delimiter))),
                        MarkdownParser.parseInline(prefix)
                    )
                }
            }
        }
    }

    @Test
    fun repeatedUnmatchedItalicOpenersStayLiteral() {
        val text = "*word ".repeat(10_923).take(64 * 1024)
        for (end in 4096..text.length step 4096) {
            val prefix = text.substring(0, end)
            assertEquals(listOf(MdSpan(prefix)), MarkdownParser.parseInline(prefix))
        }
    }

    @Test(timeout = 10_000)
    fun growingUnmatchedLabelsStayWithinParsingBudget() {
        val markdown = "[".repeat(MarkdownParser.MAX_INPUT_CHARS)
        for (end in 4096..markdown.length step 4096) {
            val prefix = markdown.substring(0, end)
            assertEquals(listOf(MdSpan(prefix)), MarkdownParser.parseInline(prefix))
        }
        assertEquals(listOf(MdSpan(markdown)), MarkdownParser.parseInline(markdown))
    }

    @Test
    fun tableEscapePairsRespectBackslashParity() {
        for (n in 0..5) {
            val slashes = "\\".repeat(n)
            if (n % 2 == 1) {
                assertEquals(listOf("${slashes}`", "kept"),
                    MarkdownParser.splitRow("| ${slashes}` | kept |"))
            } else {
                assertEquals(listOf("${slashes}`a|b`", "kept"),
                    MarkdownParser.splitRow("| ${slashes}`a|b` | kept |"))
            }
            val expected = if (n % 2 == 1) listOf("a${slashes}|b", "kept")
                else listOf("a$slashes", "b", "kept")
            assertEquals(expected, MarkdownParser.splitRow("| a${slashes}|b | kept |"))
        }
    }



    @Test
    fun escapedBacktickInTableCellDoesNotConsumeFollowingColumn() {
        val md = "| left | right |\n| --- | --- |\n| \\` | kept |"
        val table = MarkdownParser.parse(md).single() as MdBlock.Table
        assertEquals(listOf(MdAlign.START, MdAlign.START), table.align)
        assertEquals(
            listOf(listOf(MdSpan("`")), listOf(MdSpan("kept"))),
            table.rows.single()
        )
    }


    private fun plain(spans: List<MdSpan>) = spans.joinToString("") { it.text }

    @Test
    fun fencedCodeKeepsContentVerbatimAndLanguage() {
        val md = "Here:\n```kotlin\nval x = **not bold**\n\n  indented()\n```\nDone."
        val blocks = MarkdownParser.parse(md)
        assertEquals(3, blocks.size)
        val code = blocks[1] as MdBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val x = **not bold**\n\n  indented()", code.code)
        assertTrue(code.closed)
        assertEquals("Done.", plain((blocks[2] as MdBlock.Paragraph).spans))
    }

    @Test
    fun unclosedFenceWhileStreamingStillShowsCode() {
        val blocks = MarkdownParser.parse("```python\nprint('hi')")
        val code = blocks.single() as MdBlock.CodeBlock
        assertEquals("python", code.language)
        assertEquals("print('hi')", code.code)
        assertFalse(code.closed)
    }

    @Test
    fun oneLineTripleBackticksDoNotSwallowTheReply() {
        val blocks = MarkdownParser.parse("```inline``` text\nnext line")
        assertTrue(blocks.single() is MdBlock.Paragraph)
    }

    @Test
    fun blockStructuresAreRecognised() {
        val md = "# Title\n- one\n  - nested\n2. two\n> quoted\n---\nplain line\nsecond line"
        val blocks = MarkdownParser.parse(md)
        assertEquals(1, (blocks[0] as MdBlock.Heading).level)
        val bullet = blocks[1] as MdBlock.ListItem
        assertEquals("•", bullet.marker)
        assertEquals(0, bullet.indent)
        assertEquals(1, (blocks[2] as MdBlock.ListItem).indent)
        assertEquals("2.", (blocks[3] as MdBlock.ListItem).marker)
        assertEquals("quoted", plain((blocks[4] as MdBlock.Quote).spans))
        assertEquals(MdBlock.Rule, blocks[5])
        assertEquals("plain line\nsecond line", plain((blocks[6] as MdBlock.Paragraph).spans))
    }

    @Test
    fun linesUnderAListItemStayInThatItem() {
        val md = "1. 1/2 + 1/4\n   **Answer:** 3/4\n2. 2/3 + 1/6\n\n   **Answer:** 5/6\n\nAfter the list\n- a\nlazy line\n- b\n| x | y |\n|---|---|\n| 1 | 2 |"
        val blocks = MarkdownParser.parse(md)
        val first = blocks[0] as MdBlock.ListItem
        assertEquals("1/2 + 1/4\nAnswer: 3/4", plain(first.spans))
        assertTrue(first.spans.first { it.text == "Answer:" }.bold)
        assertEquals("2/3 + 1/6\n\nAnswer: 5/6", plain((blocks[1] as MdBlock.ListItem).spans))
        assertEquals("After the list", plain((blocks[2] as MdBlock.Paragraph).spans))
        assertEquals("a\nlazy line", plain((blocks[3] as MdBlock.ListItem).spans))
        assertEquals("b", plain((blocks[4] as MdBlock.ListItem).spans))
        assertTrue(blocks[5] is MdBlock.Table)
        assertEquals(6, blocks.size)
    }

    @Test
    fun inlineFormattingIsParsed() {
        val spans = MarkdownParser.parseInline("a **bold** and *it* and `code()` end")
        assertEquals("a bold and it and code() end", plain(spans))
        assertTrue(spans.first { it.text == "bold" }.bold)
        assertTrue(spans.first { it.text == "it" }.italic)
        assertTrue(spans.first { it.text == "code()" }.code)
        assertFalse(spans.first { it.text == "a " }.bold)
    }

    @Test
    fun ordinaryTextIsNotMangled() {
        for (text in listOf("my_file_name.txt", "2 * 3 * 4 = 24", "a ** b", "price_usd and x_y", "unclosed **bold")) {
            val spans = MarkdownParser.parseInline(text)
            assertEquals(text, plain(spans))
            assertTrue(text, spans.none { it.bold || it.italic })
        }
    }

    @Test
    fun escapedDelimitersAndUnicodeTextRenderStably() {
        val escaped = MarkdownParser.parseInline("\\*\\*not bold\\*\\* and \\`not code\\` and \\_x\\_")
        assertEquals(listOf(MdSpan("**not bold** and `not code` and _x_")), escaped)
        val unicode = MarkdownParser.parseInline("**日本語** \uD83D\uDE00 *ok*")
        assertEquals(
            listOf(MdSpan("日本語", bold = true), MdSpan(" \uD83D\uDE00 "), MdSpan("ok", italic = true)),
            unicode
        )
        assertEquals(listOf(MdSpan("变量_名_称")), MarkdownParser.parseInline("变量_名_称"))
    }

    @Test
    fun onlyWebLinksAreClickable() {
        val ok = MarkdownParser.parseInline("see [docs](https://example.com/a) now")
        assertEquals("see docs now", plain(ok))
        assertEquals("https://example.com/a", ok.first { it.text == "docs" }.url)
        val bad = MarkdownParser.parseInline("[click](javascript:alert(1))")
        assertNull(bad.first { it.text == "click" }.url)
        assertFalse(MarkdownParser.isSafeUrl("intent://scan#Intent;end"))
    }

    @Test
    fun linksKeepBalancedParenthesesInTheUrl() {
        val md = "Read [the wiki](https://en.wikipedia.org/wiki/Foo_(bar)) first."
        val blocks = MarkdownParser.parse(md)
        val spans = (blocks.single() as MdBlock.Paragraph).spans
        assertEquals("Read the wiki first.", plain(spans))
        assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)", spans.first { it.text == "the wiki" }.url)
    }

    @Test
    fun linksKeepNestedAndEscapedParentheses() {
        val nested = MarkdownParser.parseInline("[a](https://example.com/x_(y_(z)))")
        assertEquals("https://example.com/x_(y_(z))", nested.single().url)
        val escaped = MarkdownParser.parseInline("[b](https://example.com/a\\)b)")
        assertEquals("https://example.com/a)b", escaped.single().url)
    }

    @Test
    fun unbalancedLinkParenthesesStayPlainText() {
        val text = "see [x](https://example.com/(a now"
        val spans = MarkdownParser.parseInline(text)
        assertEquals(text, plain(spans))
        assertTrue(spans.none { it.url != null })
    }

    @Test
    fun plainReplyRoundTripsAsOneParagraph() {
        val blocks = MarkdownParser.parse("Hello there.\nHow can I help?")
        assertEquals("Hello there.\nHow can I help?", plain((blocks.single() as MdBlock.Paragraph).spans))
        assertTrue(MarkdownParser.parse("").isEmpty())
    }

    @Test
    fun longMultiLineListItemPreservesFormatting() {
        val md = "- start\n" + (1..1000).joinToString("\n") { "  line $it **bold**" }
        val blocks = MarkdownParser.parse(md)
        val item = blocks.single() as MdBlock.ListItem
        val text = plain(item.spans)
        assertTrue(text.startsWith("start\nline 1 bold"))
        assertTrue(text.endsWith("line 1000 bold"))
        assertEquals(1000, item.spans.count { it.bold && it.text == "bold" })
    }
    @Test fun listContinuationsFlushBeforeFollowingBlocks() {
        val blocks = MarkdownParser.parse("- first\n  continued\n\n# Heading\n- second\n> quote\n- third\n```kt\ncode\n```\n- fourth\n\nparagraph")
        assertEquals(listOf("ListItem", "Heading", "ListItem", "Quote", "ListItem", "CodeBlock", "ListItem", "Paragraph"), blocks.map { it.javaClass.simpleName })
        assertEquals("first\ncontinued", plain((blocks.first() as MdBlock.ListItem).spans))
    }

}
