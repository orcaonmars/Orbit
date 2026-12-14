package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTableUnclosedBacktickTest {

    @Test
    fun loneBacktickDoesNotSwallowLaterCells() {
        assertEquals(listOf("press `", "b", "c"), MarkdownParser.splitRow("| press ` | b | c |"))
    }

    @Test
    fun closedCodeSpanBeforeALoneBacktickStillKeepsItsPipe() {
        assertEquals(listOf("`a|b`", "x `", "y"), MarkdownParser.splitRow("| `a|b` | x ` | y |"))
    }

    @Test
    fun escapedPipeAfterALoneBacktickStaysEscaped() {
        assertEquals(listOf("a `", "b\\|c"), MarkdownParser.splitRow("| a ` | b\\|c |"))
    }

    @Test
    fun tableWithALoneBacktickInTheHeaderIsStillATable() {
        val blocks = MarkdownParser.parse("| Key ` | Use |\n|---|---|\n| a | b |")
        assertEquals(1, blocks.size)
        val table = blocks.single()
        assertTrue(table is MdBlock.Table)
        table as MdBlock.Table
        assertEquals(2, table.header.size)
        assertEquals(1, table.rows.size)
        assertEquals("b", table.rows[0][1].joinToString("") { it.text })
    }
}
