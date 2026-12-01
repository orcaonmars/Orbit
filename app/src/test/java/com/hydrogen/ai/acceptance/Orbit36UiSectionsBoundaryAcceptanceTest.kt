package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.ui.listIndentLevel
import com.hydrogen.ai.ui.markdownBlockGap
import com.hydrogen.ai.ui.markdownBlockKey
import com.hydrogen.ai.ui.tableColumnWidthDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Boundary and invariant acceptance tests for Markdown section layout at
 * de806471cddd699270c68b3c1d8cdc3b6336d5d0. Pure functions only: no Compose runtime, no I/O.
 */
class Orbit36UiSectionsBoundaryAcceptanceTest {

    private val documentedGaps = setOf(6, 12, 16, 24)

    private val table = MdBlock.Table(
        header = listOf(listOf(MdSpan("Col"))),
        align = listOf(MdAlign.START),
        rows = listOf(listOf(listOf(MdSpan("Val"))))
    )
    private val emptyTable = MdBlock.Table(header = emptyList(), align = emptyList(), rows = emptyList())

    private val samples: List<MdBlock> = listOf(
        MdBlock.Paragraph(listOf(MdSpan("Text"))),
        MdBlock.Paragraph(emptyList()),
        MdBlock.ListItem("•", 0, listOf(MdSpan("Item"))),
        MdBlock.ListItem("1.", 9, listOf(MdSpan("深い項目"))),
        MdBlock.Heading(1, listOf(MdSpan("Title"))),
        MdBlock.Heading(6, listOf(MdSpan("Small"))),
        MdBlock.CodeBlock("kotlin", "val x = 1", closed = true),
        MdBlock.CodeBlock("", "", closed = false),
        table,
        emptyTable,
        MdBlock.Rule
    )

    @Test
    fun everyBlockPairProducesOnlyDocumentedGaps() {
        for (a in samples) for (b in samples) {
            val gap = markdownBlockGap(a, b)
            assertTrue("gap $gap for $a -> $b", gap in documentedGaps)
        }
    }

    @Test
    fun ruleForcesTwentyFourOnBothSidesOfEveryBlock() {
        for (b in samples) {
            assertEquals("Rule above $b", 24, markdownBlockGap(MdBlock.Rule, b))
            assertEquals("Rule below $b", 24, markdownBlockGap(b, MdBlock.Rule))
        }
    }

    @Test
    fun headingNeverSitsCloserToContentAboveThanToContentBelow() {
        val headings = samples.filterIsInstance<MdBlock.Heading>()
        for (h in headings) for (x in samples) {
            if (x is MdBlock.Rule) continue
            assertTrue(
                "above=${markdownBlockGap(x, h)} below=${markdownBlockGap(h, x)} for $x / $h",
                markdownBlockGap(x, h) >= markdownBlockGap(h, x)
            )
        }
    }

    @Test
    fun sixIsReservedForTwoConsecutiveListItems() {
        for (a in samples) for (b in samples) {
            val bothItems = a is MdBlock.ListItem && b is MdBlock.ListItem
            assertEquals("$a -> $b", bothItems, markdownBlockGap(a, b) == 6)
        }
    }

    @Test
    fun gapsAreSymmetricWhenNoHeadingIsInvolved() {
        val nonHeadings = samples.filter { it !is MdBlock.Heading }
        for (a in nonHeadings) for (b in nonHeadings) {
            assertEquals("$a <-> $b", markdownBlockGap(a, b), markdownBlockGap(b, a))
        }
    }

    @Test
    fun emptyAndUnicodeBlocksAreSpacedByTypeAlone() {
        val variants: List<Pair<MdBlock, MdBlock>> = listOf(
            MdBlock.Paragraph(listOf(MdSpan("Text"))) to MdBlock.Paragraph(emptyList()),
            MdBlock.Paragraph(listOf(MdSpan("Text"))) to MdBlock.Paragraph(listOf(MdSpan("👨‍👩‍👧 עברית ẞ"))),
            MdBlock.ListItem("•", 0, listOf(MdSpan("Item"))) to MdBlock.ListItem("١.", 4, emptyList()),
            MdBlock.CodeBlock("kotlin", "val x = 1", closed = true) to MdBlock.CodeBlock("", "", closed = false),
            table to emptyTable,
            MdBlock.Heading(2, listOf(MdSpan("Title"))) to MdBlock.Heading(Int.MAX_VALUE, emptyList())
        )
        for ((base, variant) in variants) for (x in samples) {
            assertEquals("$base vs $variant before $x", markdownBlockGap(base, x), markdownBlockGap(variant, x))
            assertEquals("$base vs $variant after $x", markdownBlockGap(x, base), markdownBlockGap(x, variant))
        }
    }

    @Test
    fun listIndentLevelIsBoundedMonotoneAndIdempotent() {
        val inputs = listOf(Int.MIN_VALUE) + (-1000..1000).toList() + listOf(Int.MAX_VALUE)
        var previous = Int.MIN_VALUE
        for (i in inputs) {
            val level = listIndentLevel(i)
            assertTrue("level $level for $i", level in 0..4)
            assertTrue("not monotone at $i", level >= previous)
            assertEquals("not idempotent at $i", level, listIndentLevel(level))
            previous = level
        }
        assertEquals(0, listIndentLevel(Int.MIN_VALUE))
        assertEquals(4, listIndentLevel(Int.MAX_VALUE))
    }

    @Test
    fun tableColumnWidthIsMonotoneInMeasuredWidthAndFontScale() {
        val scales = listOf(1f, 1.1f, 1.25f, 1.5f, 2f, 3f, 10f, 1000f, Float.MAX_VALUE)
        val measured = (-100..1000 step 5).map { it.toFloat() } + Float.MAX_VALUE
        for (s in scales) {
            var prev = Float.NEGATIVE_INFINITY
            for (m in measured) {
                val w = tableColumnWidthDp(m, s)
                assertTrue("width $w at m=$m s=$s decreased", w >= prev)
                prev = w
            }
        }
        for (m in measured) {
            var prev = Float.NEGATIVE_INFINITY
            for (s in scales) {
                val w = tableColumnWidthDp(m, s)
                assertTrue("width $w at m=$m s=$s decreased", w >= prev)
                prev = w
            }
        }
    }

    @Test
    fun tableColumnWidthTreatsSubunitScaleAsOneAndStaysWithinGlobalBounds() {
        val measured = listOf(-1e6f, -1f, 0f, 23.9f, 24f, 100f, 220f, 220.1f, 1e6f, Float.MAX_VALUE)
        for (m in measured) {
            val atOne = tableColumnWidthDp(m, 1f)
            for (s in listOf(-5f, 0f, 0.5f, 0.99f)) {
                assertEquals("m=$m s=$s", atOne, tableColumnWidthDp(m, s), 0f)
            }
            for (s in listOf(1f, 1.5f, 2f, 1000f, Float.MAX_VALUE)) {
                val w = tableColumnWidthDp(m, s)
                assertTrue("width $w at m=$m s=$s", w in 48f..354f)
            }
        }
    }

    @Test
    fun parsedUnicodeReplyKeepsGapAndKeyInvariants() {
        val reply = "# 概要 🚀\n\nПривет, мир.\n\n- 一\n- 二\n  - 三\n\n---\n\n" +
            "```kotlin\nval s = \"ü\"\n```\n\n| 名 | 値 |\n|---|---|\n| α | β |\n\n## العربية\n\n> 引用"
        val blocks = MarkdownParser.parse(reply)
        assertTrue(blocks.isNotEmpty())
        assertParsedInvariants(blocks)
    }

    @Test
    fun parsedBlankAndLargeRepliesKeepGapAndKeyInvariants() {
        val inputs = listOf(
            "",
            "   ",
            "\n\n\n",
            "\u200B",
            "- x\n".repeat(2_000),
            "## h\n\npara\n\n".repeat(500)
        )
        for (input in inputs) {
            assertParsedInvariants(MarkdownParser.parse(input))
        }
    }

    private fun assertParsedInvariants(blocks: List<MdBlock>) {
        val gaps = blocks.zipWithNext { a, b -> markdownBlockGap(a, b) }
        assertEquals(maxOf(blocks.size - 1, 0), gaps.size)
        assertTrue("unexpected gaps ${gaps.toSet()}", documentedGaps.containsAll(gaps.toSet()))
        val keys = blocks.mapIndexed { i, b -> markdownBlockKey(i, b) }
        assertEquals("duplicate keys", keys.size, keys.toSet().size)
        keys.forEachIndexed { i, k -> assertTrue(k, k.startsWith("$i:")) }
        for (i in 1 until blocks.size) {
            if (blocks[i] is MdBlock.Heading && blocks[i - 1] !is MdBlock.Rule) {
                assertEquals("heading at $i", 16, gaps[i - 1])
            }
        }
    }
}
