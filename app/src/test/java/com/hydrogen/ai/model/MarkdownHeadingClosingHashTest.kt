package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownHeadingClosingHashTest {
    private fun headingText(md: String): String =
        (MarkdownParser.parse(md).single() as MdBlock.Heading).spans.joinToString("") { it.text }

    @Test
    fun aHashThatEndsTheLastWordStaysInTheHeading() {
        assertEquals("Learning C#", headingText("## Learning C#"))
        assertEquals("Why F# and C#", headingText("### Why F# and C#"))
    }

    @Test
    fun aSpacedClosingHashRunIsStillDropped() {
        assertEquals("Title", headingText("# Title #"))
        assertEquals("Learning C#", headingText("## Learning C# ##"))
        assertEquals("", headingText("# ###"))
    }
}
