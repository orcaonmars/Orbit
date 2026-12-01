package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ContextWindowPolicy
import com.hydrogen.ai.model.ContextWindowTrimmer
import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdAlign
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.ui.listIndentLevel
import com.hydrogen.ai.ui.markdownBlockGap
import com.hydrogen.ai.ui.markdownBlockKey
import com.hydrogen.ai.ui.tableColumnWidthDp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release acceptance flows for section headings and Markdown layout: a chat history is trimmed by
 * ContextWindowTrimmer, the retained assistant reply is parsed by MarkdownParser, and the block layout
 * (gaps, keys, list indent, table column widths) is checked against docs/ORBIT_DESIGN.md ("Markdown").
 * All data is synthetic.
 */
class Orbit36UiSectionsWorkflowAcceptanceTest {

    /** Paragraph, two list items, a level-2 heading and a paragraph. 33 ASCII characters. */
    private val sectionedReply = "Intro\n\n- one\n- two\n\n## Next\n\nMore"
    private val sectionedReplyGaps = listOf(12, 6, 16, 12)

    private fun msg(id: String, role: MessageRole, content: String) = ChatMessage(
        id = id,
        correlationId = id,
        role = role,
        content = content,
        createdAtEpochMs = 1L
    )

    private fun gapsOf(blocks: List<MdBlock>): List<Int> = blocks.zipWithNext { a, b -> markdownBlockGap(a, b) }

    private fun keysOf(blocks: List<MdBlock>): List<String> = blocks.mapIndexed { i, b -> markdownBlockKey(i, b) }

    private fun spans(text: String) = listOf(MdSpan(text))

    @Test
    fun trimmedChatKeepsLatestMarkdownReplyAndItsSectionGaps() {
        val history = listOf(
            msg("u1", MessageRole.USER, "x".repeat(1_000)),
            msg("a1", MessageRole.ASSISTANT, "x".repeat(1_000)),
            msg("u2", MessageRole.USER, "x".repeat(40)),
            msg("a2", MessageRole.ASSISTANT, sectionedReply)
        )
        // a2 (33) + u2 (40) = 73 fits in 200; a1 (1000) does not.
        val trimmed = ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 200)
        assertEquals(listOf("u2", "a2"), trimmed.map { it.id })

        val blocks = MarkdownParser.parse(trimmed.last().content)
        assertEquals(sectionedReplyGaps, gapsOf(blocks))
    }

    @Test
    fun systemNoteKeptDuringTrimDoesNotAlterReplyBlockKeys() {
        val history = listOf(
            msg("s", MessageRole.SYSTEM, "x".repeat(50)),
            msg("old", MessageRole.USER, "x".repeat(2_000)),
            msg("oldReply", MessageRole.ASSISTANT, "x".repeat(2_000)),
            msg("q", MessageRole.USER, "x".repeat(40)),
            msg("a", MessageRole.ASSISTANT, sectionedReply)
        )
        // 50 reserved for the system note; 33 + 40 fits in 300, the 2000-char turns do not.
        val trimmed = ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 300)
        assertEquals(listOf("s", "q", "a"), trimmed.map { it.id })

        val retainedKeys = keysOf(MarkdownParser.parse(trimmed.last().content))
        val sourceKeys = keysOf(MarkdownParser.parse(sectionedReply))
        assertEquals(sourceKeys, retainedKeys)
        assertEquals(sectionedReplyGaps.size + 1, retainedKeys.size)
        assertEquals(retainedKeys.size, retainedKeys.toSet().size)
        retainedKeys.forEachIndexed { i, key -> assertTrue(key.startsWith("$i:")) }
    }

    @Test
    fun cjkHistoryIsTrimmedByWeightBeforeReplyLayout() {
        val cjkTurn = "中".repeat(100)
        assertEquals(100 * ContextWindowPolicy.CJK_CHAR_WEIGHT, ContextWindowPolicy.estimatedChars(cjkTurn))

        val history = listOf(
            msg("u1", MessageRole.USER, cjkTurn),
            msg("a1", MessageRole.ASSISTANT, cjkTurn),
            msg("u2", MessageRole.USER, "x".repeat(20)),
            msg("a2", MessageRole.ASSISTANT, sectionedReply)
        )
        // Raw length would keep all four turns in 300; the weighted cost (400 per CJK turn) keeps only the last two.
        val trimmed = ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 300)
        assertEquals(listOf("u2", "a2"), trimmed.map { it.id })
        assertEquals(sectionedReplyGaps, gapsOf(MarkdownParser.parse(trimmed.last().content)))
    }

    @Test
    fun largeContextRouteKeepsWholeSectionedConversation() {
        val history = listOf(
            msg("u1", MessageRole.USER, "x".repeat(15_000)),
            msg("a1", MessageRole.ASSISTANT, "x".repeat(10_000)),
            msg("u2", MessageRole.USER, "x".repeat(3_000)),
            msg("a2", MessageRole.ASSISTANT, sectionedReply)
        )
        val large = ContextWindowTrimmer.budgetFor(ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)
        assertEquals(ContextWindowTrimmer.LARGE_CONTEXT_BUDGET_CHARS, large)
        assertSame(history, ContextWindowTrimmer.trim(history, "", emptySet(), large))

        // 28,033 chars exceed the 24,000 default; the leading assistant turn is skipped after u1 is dropped.
        val small = ContextWindowTrimmer.trim(history, "", emptySet(), ContextWindowPolicy.DEFAULT_BUDGET_CHARS)
        assertEquals(listOf("u2", "a2"), small.map { it.id })

        assertEquals(
            gapsOf(MarkdownParser.parse(history.last().content)),
            gapsOf(MarkdownParser.parse(small.last().content))
        )
    }

    @Test
    fun shortChatReturnsSameHistoryAndReplyLayoutIsDeterministic() {
        val history = listOf(
            msg("u", MessageRole.USER, "x".repeat(10)),
            msg("a", MessageRole.ASSISTANT, sectionedReply)
        )
        val trimmed = ContextWindowTrimmer.trim(history, "", emptySet(), budgetChars = 1_000)
        assertSame(history, trimmed)

        val first = MarkdownParser.parse(trimmed.last().content)
        val second = MarkdownParser.parse(trimmed.last().content)
        assertEquals(gapsOf(first), gapsOf(second))
        assertEquals(keysOf(first), keysOf(second))
        assertEquals(sectionedReplyGaps, gapsOf(first))
    }

    @Test
    fun releaseNotesOutlineSpacingTotalsAcrossSections() {
        val doc = listOf(
            MdBlock.Heading(1, spans("Release 1.0")),
            MdBlock.Heading(2, spans("Highlights")),
            MdBlock.Paragraph(spans("Faster replies.")),
            MdBlock.ListItem("•", 0, spans("Tables")),
            MdBlock.ListItem("•", 0, spans("Code export")),
            MdBlock.Rule,
            MdBlock.Heading(2, spans("Upgrade")),
            MdBlock.CodeBlock("bash", "orbit upgrade", closed = true),
            MdBlock.Table(
                header = listOf(spans("Step")),
                align = listOf(MdAlign.START),
                rows = listOf(listOf(spans("Restart")))
            ),
            MdBlock.Paragraph(spans("Done."))
        )
        val gaps = gapsOf(doc)
        assertEquals(listOf(16, 12, 12, 6, 24, 24, 12, 16, 16), gaps)
        assertEquals(138, gaps.sum())

        val keys = keysOf(doc)
        assertEquals(doc.size, keys.toSet().size)
        assertEquals("5:Rule", keys[5])
    }

    @Test
    fun sectionTableWidthsGrowWithFontScaleWhileGapUnderHeadingStaysTwelve() {
        val heading = MdBlock.Heading(2, spans("Pricing"))
        val table = MdBlock.Table(
            header = listOf(spans("Plan"), spans("Notes")),
            align = listOf(MdAlign.START, MdAlign.END),
            rows = listOf(listOf(spans("Free"), spans("Limited")))
        )
        val after = MdBlock.Paragraph(spans("Prices may change."))
        assertEquals(12, markdownBlockGap(heading, table))
        assertEquals(16, markdownBlockGap(table, after))

        val measured = listOf(10f, 300f)
        val normal = measured.map { tableColumnWidthDp(it, 1.0f) }
        val large = measured.map { tableColumnWidthDp(it, 2.0f) }
        assertEquals(listOf(48f, 244f), normal)
        assertEquals(listOf(72f, 324f), large)
        assertEquals(292f, normal.sum(), 0.01f)
        assertEquals(396f, large.sum(), 0.01f)
        assertEquals(table.align.size, normal.size)
    }

    @Test
    fun checklistUnderSubheadingThenRuleThenNextSection() {
        val doc = listOf(
            MdBlock.Heading(3, spans("Checklist")),
            MdBlock.ListItem("1.", 0, spans("Back up")),
            MdBlock.ListItem("•", 1, spans("Export chats")),
            MdBlock.ListItem("•", 6, spans("Deeply nested")),
            MdBlock.Rule,
            MdBlock.Heading(2, spans("Next steps"))
        )
        assertEquals(listOf(12, 6, 6, 24, 24), gapsOf(doc))
        val levels = doc.filterIsInstance<MdBlock.ListItem>().map { listIndentLevel(it.indent) }
        assertEquals(listOf(0, 1, 4), levels)
    }
}
