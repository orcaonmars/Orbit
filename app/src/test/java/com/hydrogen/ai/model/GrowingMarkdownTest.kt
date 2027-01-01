package com.hydrogen.ai.model

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class GrowingMarkdownTest {
    /** Lines that open, continue, close or look like every kind of block. */
    private val lines = listOf(
        "", "", "", "   ", "Plain words.", "More **bold", "text** here", "# Title", "## C#", "- one", "- two | x", "* star", "1. first",
        "12) twelve", "  indented", "    deep", "\ttab", "```", "```kotlin", "  ```", "~~~", "val x = 1", "| a | b |", "|---|---|", "| 1 | 2 |",
        "a | b", "---|---", "---", "***", "- - -", "> quote", "$$", "$$ x = 1 $$", "\\[", "y^2", "\\]", "\\[ z \\] after", "cost $5", "[l](https://example.com)",
        "line\r", "\r", "-", "1.", "`code`"
    )

    private fun agrees(text: String, steps: Sequence<Int>) {
        val growing = GrowingMarkdown()
        for (end in steps) {
            val soFar = text.substring(0, end)
            assertEquals("After ${soFar.takeLast(60)}", MarkdownParser.parse(soFar), growing.parse(soFar))
        }
    }

    @Test fun everyWordGivesWhatReadingItAllGives() {
        val random = Random(20261231)
        repeat(400) {
            val text = List(random.nextInt(2, 30)) { lines.random(random) }.joinToString("\n")
            agrees(text, (0..text.length).asSequence())
        }
    }

    @Test fun piecesOfAnyLengthGiveTheSame() {
        val random = Random(7)
        repeat(300) {
            val text = List(120) { lines.random(random) }.joinToString("\n")
            agrees(text, generateSequence(0) { at -> if (at == text.length) null else minOf(text.length, at + random.nextInt(1, 90)) })
        }
    }

    @Test fun aReplyThatStartsOverIsReadFromTheStart() {
        val growing = GrowingMarkdown()
        growing.parse("# One\n\nTwo\n\nThree")
        for (text in listOf("# Other\n\nWords", "", "# Other")) assertEquals(MarkdownParser.parse(text), growing.parse(text))
    }

    @Test fun theLongestReplyIsCutAtTheSamePlace() {
        val text = "Some words in a line.\n\n".repeat(MarkdownParser.MAX_INPUT_CHARS / 23 + 500)
        agrees(text, sequenceOf(1_000, MarkdownParser.MAX_INPUT_CHARS - 1, MarkdownParser.MAX_INPUT_CHARS + 1, text.length))
    }

    @Test fun aLongReplyOnlyReadsItsLastLines() {
        val code = List(400) { "    val line$it = compute($it)" }.joinToString("\n")
        val prose = List(70) { "Paragraph $it says a few plain things.\n\n- a point\n- another point\n\n" }.joinToString("")
        val text = prose + "```kotlin\n$code\n```\n\n" + prose + prose
        assertTrue(text.length in 25_000..40_000)
        val codeAt = text.indexOf("```kotlin")
        val codeEnd = text.indexOf("```\n", codeAt + 5) + 4
        val growing = GrowingMarkdown()
        var all = 0L
        var frames = 0
        for (end in 1..text.length step 12) {
            growing.parse(text.substring(0, end))
            all += growing.read
            frames++
            val most = if (end in codeAt..codeEnd + 12) codeEnd - codeAt + 200 else 200
            assertTrue("$end read ${growing.read}", growing.read <= most)
        }
        // Reading everything each time would be about half the reply per frame.
        assertTrue("${all / frames} a frame", all / frames < text.length / 6)
    }

    @Test fun finishedBlocksStayTheSameObjects() {
        val growing = GrowingMarkdown()
        val before = growing.parse("# One\n\nTwo words.\n\nThr")
        val after = growing.parse("# One\n\nTwo words.\n\nThree and more")
        assertSame(before[0], after[0])
        assertSame(before[1], after[1])
    }
}
