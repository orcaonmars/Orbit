package com.hydrogen.ai.model

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Random Markdown and LaTeX. The seeds are fixed, so a failure can be run again. */
class MarkdownPropertiesTest {
    private val marks = listOf("*", "**", "***", "_", "__", "~~", "`", "``", "```", "~~~", "# ", "## ", "> ", "- ", "1. ", "| ", " | ", "|", "|---|---|",
        "[", "]", "(", ")", "](", "![", "https://example.com/a_(b)", "javascript:alert(1)", "http://a@b.example", "\\", "\\(", "\\)", "\\[", "\\]", "$", "$$",
        "\\frac{1}{2}", "x^2", "{", "}", "---", "***", "\n", "\n", "\n\n", "  ", "\t", "    ", "\r\n", "<", ">", "&amp;", "中文", "🙂", "\uD83D", ":", "=")

    private val address = Regex("""\]\([^)]*""")

    /** Marks with a numbered word between them, so a word that goes missing can be named. */
    private fun text(random: Random, words: Int): String = buildString {
        repeat(words) { index ->
            repeat(random.nextInt(4)) { append(marks[random.nextInt(marks.size)]) }
            append("word").append(index).append('q')
            if (random.nextBoolean()) append(' ')
        }
    }

    private fun spans(block: MdBlock): List<MdSpan> = when (block) {
        is MdBlock.Paragraph -> block.spans
        is MdBlock.Heading -> block.spans
        is MdBlock.ListItem -> block.spans
        is MdBlock.Quote -> block.spans
        is MdBlock.Table -> (listOf(block.header) + block.rows).flatten().flatten()
        else -> emptyList()
    }

    private fun shown(blocks: List<MdBlock>) = blocks.joinToString("\n") { block ->
        when (block) {
            is MdBlock.CodeBlock -> listOf(block.language, block.meta, block.code).joinToString("\n")
            is MdBlock.Math -> block.source
            else -> spans(block).joinToString("") { it.text + " " + it.url.orEmpty() + " " }
        }
    }

    @Test(timeout = 60_000) fun noWordOfAReplyGoesMissing() {
        val random = Random(4)
        repeat(20_000) { round ->
            val words = 1 + random.nextInt(8)
            val text = text(random, words)
            val blocks = MarkdownParser.parse(text)
            // Like GitHub, a table has as many cells in a row as in its header.
            if (blocks.any { it is MdBlock.Table }) return@repeat
            val shown = shown(blocks)
            // A link that can't be opened keeps its words and drops its address.
            val addresses = address.findAll(text).joinToString("") { it.value }
            for (index in 0 until words) if ("word${index}q" !in addresses) assertTrue("round $round lost word$index in <$text>", "word${index}q" in shown)
        }
    }

    @Test(timeout = 60_000) fun onlyWebLinksCanBeOpened() {
        val random = Random(5)
        repeat(20_000) {
            val text = text(random, 4)
            for (span in MarkdownParser.parse(text).flatMap(::spans)) {
                val url = span.url ?: continue
                assertTrue("<$url> in <$text>", MarkdownParser.isSafeUrl(url))
            }
        }
    }

    /** What is drawn while a reply arrives is always the start of that reply. */
    @Test(timeout = 60_000) fun aPreviewOnlyEverHoldsTextBack() {
        val random = Random(6)
        repeat(3_000) {
            val text = text(random, 5)
            for (end in 0..text.length) {
                val part = text.substring(0, end)
                assertTrue("preview of <$part>", part.startsWith(StreamingMarkdown.preview(part)))
                assertTrue("settled <$part>", part.startsWith(StreamingMarkdown.settled(part)))
            }
        }
    }

    @Test(timeout = 60_000) fun readingAloudNeverFailsAndKeepsPiecesShort() {
        val random = Random(7)
        repeat(10_000) {
            val text = text(random, 6)
            for (chinese in listOf(true, false)) {
                val spoken = SpeakableText.fromMarkdown(text, chinesePhone = chinese)
                val max = 2 + random.nextInt(40)
                val pieces = SpeakableText.chunk(spoken, max)
                assertTrue("<$text>", pieces.all { it.length in 1..max })
                assertEquals("<$text>", spoken.filterNot { it.isWhitespace() }, pieces.joinToString("").filterNot { it.isWhitespace() })
            }
            PlainReply.of(text)
        }
    }

    /** A reply made of one repeated piece must neither hang the screen nor run out of stack. */
    @Test(timeout = 60_000) fun longRunsOfOnePieceStayFast() {
        val whole = listOf("[a](" + "()".repeat(10_000) + ")", "![a](" + "()".repeat(10_000) + ")",
            "a|b\n--" + "|--".repeat(7_000) + "\nc|d", "a.".repeat(10_000) + "a. B", "- ".repeat(10_000))
        for (text in marks.map { it.repeat(20_000 / it.length) } + whole) {
            val mark = text.take(12)
            val began = System.nanoTime()
            MarkdownParser.parse(text)
            StreamingMarkdown.preview(text)
            SpeakableText.chunk(SpeakableText.fromMarkdown(text, chinesePhone = false))
            val ms = (System.nanoTime() - began) / 1_000_000
            assertTrue("<$mark> took $ms ms", ms < 5_000)
        }
    }
}
