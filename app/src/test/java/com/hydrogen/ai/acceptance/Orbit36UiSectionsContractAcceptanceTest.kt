package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.ui.listIndentLevel
import com.hydrogen.ai.ui.markdownBlockGap
import com.hydrogen.ai.ui.markdownBlockKey
import com.hydrogen.ai.ui.tableColumnWidthDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Acceptance contract for section headers and Markdown block layout in replies (docs/ORBIT_DESIGN.md, "Markdown").
 * Builds blocks directly from synthetic data; no parser, Compose runtime, link handling or I/O.
 */
class Orbit36UiSectionsContractAcceptanceTest {

    private fun spans(text: String) = listOf(MdSpan(text))
    private fun paragraph(text: String = "Body") = MdBlock.Paragraph(spans(text))
    private fun heading(level: Int, text: String = "Section") = MdBlock.Heading(level, spans(text))
    private fun item(marker: String = "•", indent: Int = 0, text: String = "Item") =
        MdBlock.ListItem(marker, indent, spans(text))
    private fun code(text: String = "val a = 1", closed: Boolean = true) =
        MdBlock.CodeBlock("kotlin", text, closed = closed)
    private fun table() = MdBlock.Table(
        header = listOf(listOf(MdSpan("Name")), listOf(MdSpan("Count"))),
        align = listOf(MdAlign.START, MdAlign.END),
        rows = listOf(listOf(listOf(MdSpan("alpha")), listOf(MdSpan("3"))))
    )

    private fun gaps(blocks: List<MdBlock>): List<Int> = blocks.zipWithNext { a, b -> markdownBlockGap(a, b) }

    @Test
    fun documentOutlineGapsFollowSectionStructure() {
        val outline = listOf(
            heading(1, "Release notes"),
            heading(2, "Highlights"),
            paragraph("Three changes ship today."),
            item(text = "Faster sync"),
            item(text = "New theme"),
            item(text = "Bug fixes"),
            heading(2, "Known issues"),
            paragraph("None reported.")
        )
        assertEquals(listOf(16, 12, 12, 6, 6, 16, 12), gaps(outline))
        assertEquals(80, gaps(outline).sum())
    }

    @Test
    fun ruleDirectlyUnderHeadingKeepsTwentyFour() {
        assertEquals(24, markdownBlockGap(heading(1), MdBlock.Rule))
        assertEquals(24, markdownBlockGap(heading(2), MdBlock.Rule))
        assertEquals(24, markdownBlockGap(MdBlock.Rule, MdBlock.Rule))
    }

    @Test
    fun headingGapsDoNotDependOnLevelOrLabel() {
        for (level in 1..6) {
            val h = heading(level, "Level $level label")
            assertEquals("above level $level", 16, markdownBlockGap(paragraph(), h))
            assertEquals("below level $level", 12, markdownBlockGap(h, paragraph()))
            assertEquals("under a level-1 title", 16, markdownBlockGap(heading(1), h))
        }
    }

    @Test
    fun framedBlocksStaySixteenFromEachOtherAndFromFollowingHeading() {
        assertEquals(16, markdownBlockGap(code(), heading(2)))
        assertEquals(16, markdownBlockGap(table(), heading(3)))
        assertEquals(16, markdownBlockGap(code(), code()))
        assertEquals(16, markdownBlockGap(code(), table()))
        assertEquals(16, markdownBlockGap(table(), table()))
        assertEquals(16, markdownBlockGap(paragraph(), code(closed = false)))
    }

    @Test
    fun nestedListItemsStaySixApartWhileIndentIsClamped() {
        val nested = listOf(
            item(marker = "1.", indent = 0),
            item(marker = "•", indent = 2),
            item(marker = "◦", indent = 5),
            item(marker = "2.", indent = -1)
        )
        assertEquals(listOf(6, 6, 6), gaps(nested))
        assertEquals(listOf(0, 2, 4, 0), nested.map { listIndentLevel(it.indent) })
    }

    @Test
    fun listInterruptedByOtherBlocksLosesTightSpacing() {
        val reply = listOf(
            heading(2, "Steps"),
            item(text = "Install"),
            code("gradle build"),
            item(text = "Run"),
            heading(3, "Then"),
            item(text = "Verify"),
            MdBlock.Rule
        )
        assertEquals(listOf(12, 16, 16, 16, 12, 24), gaps(reply))
    }

    @Test
    fun streamingReplyKeepsKeysAndGapsStableAsCodeGrows() {
        val first = listOf(heading(2, "Example"), code("val a", closed = false))
        val second = listOf(heading(2, "Example"), code("val a = 1\nval b", closed = false))
        val done = listOf(heading(2, "Example"), code("val a = 1\nval b = 2", closed = true), paragraph("Done."))

        val firstKeys = first.mapIndexed { i, b -> markdownBlockKey(i, b) }
        val secondKeys = second.mapIndexed { i, b -> markdownBlockKey(i, b) }
        val doneKeys = done.mapIndexed { i, b -> markdownBlockKey(i, b) }

        assertEquals(listOf("0:Heading", "1:CodeBlock"), firstKeys)
        assertEquals(firstKeys, secondKeys)
        assertEquals(firstKeys, doneKeys.take(2))
        assertEquals("2:Paragraph", doneKeys[2])

        assertEquals(listOf(12), gaps(first))
        assertEquals(gaps(first), gaps(second))
        assertEquals(listOf(12, 16), gaps(done))
    }

    @Test
    fun blockKeysEncodeIndexAndTypeAcrossMixedDocument() {
        val doc = listOf(heading(1), paragraph(), item(), code(), table(), MdBlock.Rule)
        val keys = doc.mapIndexed { i, b -> markdownBlockKey(i, b) }
        assertEquals(
            listOf("0:Heading", "1:Paragraph", "2:ListItem", "3:CodeBlock", "4:Table", "5:Rule"),
            keys
        )
        assertEquals(keys.size, keys.toSet().size)

        assertEquals(markdownBlockKey(1, paragraph("A")), markdownBlockKey(1, paragraph("B")))
        assertNotEquals(markdownBlockKey(1, paragraph("A")), markdownBlockKey(1, heading(2, "A")))
    }

    @Test
    fun tableColumnWidthHandlesSmallAndExtremeFontScales() {
        assertEquals(48f, tableColumnWidthDp(10f, 0.8f), 0.01f)
        assertEquals(52.8f, tableColumnWidthDp(10f, 1.2f), 0.01f)
        assertEquals(254f, tableColumnWidthDp(230f, 1.2f), 0.01f)
        assertEquals(288f, tableColumnWidthDp(300f, 1.2f), 0.01f)
        assertEquals(244f, tableColumnWidthDp(0f, 10f), 0.01f)
        assertEquals(354f, tableColumnWidthDp(500f, 10f), 0.01f)

        val widths = listOf(0f, 20f, 60f, 150f, 260f, 400f).map { tableColumnWidthDp(it, 1.2f) }
        assertTrue(widths.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test
    fun multiSectionReplySeparatedByRulesSumsExpectedSpacing() {
        val reply = listOf(
            heading(1, "Summary"),
            paragraph("Overview text."),
            MdBlock.Rule,
            heading(2, "Code"),
            code("println(1)"),
            paragraph("Output follows."),
            MdBlock.Rule,
            table()
        )
        assertEquals(listOf(12, 24, 24, 12, 16, 24, 24), gaps(reply))
        assertEquals(136, gaps(reply).sum())
    }
}
