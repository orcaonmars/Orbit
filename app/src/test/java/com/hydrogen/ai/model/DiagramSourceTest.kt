package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DiagramSourceTest {
    private fun kind(code: String, language: String = "mermaid", closed: Boolean = true) =
        DiagramSource.kind(MdBlock.CodeBlock(language, code, closed))

    @Test fun theFirstWordNamesTheDiagram() {
        assertEquals(DiagramKind.FLOWCHART, kind("graph TD\n  A --> B"))
        assertEquals(DiagramKind.FLOWCHART, kind("flowchart LR; A-->B", language = " Mermaid"))
        assertEquals(DiagramKind.SEQUENCE, kind("sequenceDiagram\n  A->>B: hi"))
        assertEquals(DiagramKind.STATE, kind("%% a note\n%%{init: {}}%%\nstateDiagram-v2"))
        assertEquals(DiagramKind.PIE, kind("---\ntitle: Pets\n---\npie title Pets"))
        assertEquals(DiagramKind.OTHER, kind("mindmap\n  root"))
        assertEquals(DiagramKind.OTHER, kind("---\n"))
        assertEquals(DiagramKind.OTHER, kind("%% only a note"))
    }

    @Test fun otherCodeUnfinishedBlocksAndHugeOnesStayCode() {
        assertNull(kind("graph TD", language = "kotlin"))
        assertNull(kind("graph TD", language = ""))
        assertNull(kind("graph TD\n  A --", closed = false))
        assertNull(kind("  \n "))
        assertNull(kind("graph TD\n" + "x".repeat(DiagramSource.MAX_CHARS)))
    }
}
