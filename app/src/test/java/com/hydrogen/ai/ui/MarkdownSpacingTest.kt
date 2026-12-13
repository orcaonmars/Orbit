package com.hydrogen.ai.ui

import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Block spacing in replies follows docs/ORBIT_DESIGN.md ("Markdown"). */
class MarkdownSpacingTest {
    private val paragraph = MdBlock.Paragraph(listOf(MdSpan("Text")))
    private val item = MdBlock.ListItem("•", 0, listOf(MdSpan("Item")))
    private val heading = MdBlock.Heading(2, listOf(MdSpan("Title")))
    private val code = MdBlock.CodeBlock("kotlin", "val x = 1", closed = true)
    private val table = MdBlock.Table(
        header = listOf(listOf(MdSpan("Col"))),
        align = listOf(MdAlign.START),
        rows = listOf(listOf(listOf(MdSpan("Val"))))
    )

    @Test
    fun paragraphsAreTwelveApart() {
        assertEquals(12, markdownBlockGap(paragraph, paragraph))
        assertEquals(12, markdownBlockGap(paragraph, item))
        assertEquals(12, markdownBlockGap(item, paragraph))
    }

    @Test
    fun itemsOfOneListAreSixApart() {
        assertEquals(6, markdownBlockGap(item, item))
    }

    @Test
    fun headingsGetMoreRoomAboveThanBelow() {
        assertEquals(16, markdownBlockGap(paragraph, heading))
        assertEquals(16, markdownBlockGap(item, heading))
        assertEquals(12, markdownBlockGap(heading, paragraph))
    }

    @Test
    fun aRuleHasTwentyFourOnEachSide() {
        assertEquals(24, markdownBlockGap(paragraph, MdBlock.Rule))
        assertEquals(24, markdownBlockGap(MdBlock.Rule, heading))
    }

    @Test
    fun aParsedReplyUsesTheseGaps() {
        val blocks = MarkdownParser.parse("Intro\n\n- one\n- two\n\n## Next\n\nMore")
        val gaps = blocks.zipWithNext { a, b -> markdownBlockGap(a, b) }
        assertEquals(listOf(12, 6, 16, 12), gaps)
    }

    @Test
    fun framedBlocksGetSixteenFromProseAndTwelveUnderHeadings() {
        assertEquals(16, markdownBlockGap(paragraph, code))
        assertEquals(16, markdownBlockGap(code, paragraph))
        assertEquals(12, markdownBlockGap(heading, code))
        assertEquals(16, markdownBlockGap(paragraph, table))
        assertEquals(16, markdownBlockGap(table, paragraph))
        assertEquals(12, markdownBlockGap(heading, table))
        assertEquals(24, markdownBlockGap(MdBlock.Rule, code))
        assertEquals(24, markdownBlockGap(table, MdBlock.Rule))
    }

    @Test
    fun listIndentLevelIsClampedForDeepNesting() {
        assertEquals(0, listIndentLevel(-2))
        assertEquals(0, listIndentLevel(0))
        assertEquals(3, listIndentLevel(3))
        assertEquals(4, listIndentLevel(4))
        assertEquals(4, listIndentLevel(9))
    }

    @Test
    fun tableColumnWidthScalesForLargeFontsWithoutClipping() {
        assertEquals(48f, tableColumnWidthDp(10f, 1.0f), 0.01f)
        assertEquals(124f, tableColumnWidthDp(100f, 1.0f), 0.01f)
        assertEquals(244f, tableColumnWidthDp(400f, 1.0f), 0.01f)

        assertEquals(60f, tableColumnWidthDp(10f, 1.5f), 0.01f)
        assertEquals(354f, tableColumnWidthDp(400f, 1.5f), 0.01f)
        assertEquals(354f, tableColumnWidthDp(400f, 2.0f), 0.01f)
    }

    @Test
    fun markdownBlockKeyIsStableAcrossStreamingUpdatesAndDistinctAcrossTypes() {
        val growing = MdBlock.CodeBlock("kotlin", "val x = 1\nval y = 2", closed = false)
        assertEquals(markdownBlockKey(2, code), markdownBlockKey(2, growing))
        assertNotEquals(markdownBlockKey(2, paragraph), markdownBlockKey(2, code))
        assertNotEquals(markdownBlockKey(1, code), markdownBlockKey(2, code))
    }

    @Test
    fun codeHighlightingDefersStreamingAndCapsOversizedBlocks() {
        assertFalse(shouldHighlightCode("val x = 1", closed = false))
        assertFalse(shouldHighlightCode("", closed = true))
        assertTrue(shouldHighlightCode("val x = 1", closed = true))
        assertTrue(shouldHighlightCode("a".repeat(MAX_HIGHLIGHT_CHARS), closed = true))
        assertFalse(shouldHighlightCode("a".repeat(MAX_HIGHLIGHT_CHARS + 1), closed = true))
    }

    @Test
    fun linkSafetyAllowsOnlyWebAndMailtoUrls() {
        assertTrue(isSafeLinkUrl("https://example.com/docs"))
        assertTrue(isSafeLinkUrl("  HTTP://example.com  "))
        assertTrue(isSafeLinkUrl("mailto:orcaonmars@users.noreply.github.com"))

        assertFalse(isSafeLinkUrl(null))
        assertFalse(isSafeLinkUrl(""))
        assertFalse(isSafeLinkUrl("   "))
        assertFalse(isSafeLinkUrl("https://"))
        assertFalse(isSafeLinkUrl("javascript:alert(1)"))
        assertFalse(isSafeLinkUrl("file:///etc/passwd"))
        assertFalse(isSafeLinkUrl("intent://scan/#Intent;end"))
        assertFalse(isSafeLinkUrl("https://example.com/a b"))
        assertFalse(isSafeLinkUrl("https://example.com/\nfoo"))
    }
}
