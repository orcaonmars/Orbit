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
        assertEquals(DiagramKind.MINDMAP, kind("mindmap\n  root"))
        assertEquals(DiagramKind.OTHER, kind("timeline\n  2024 : start"))
        assertEquals(DiagramKind.OTHER, kind("---\n"))
        assertEquals(DiagramKind.OTHER, kind("%% only a note"))
    }

    @Test fun aChartIsNamedByItsFenceAndMayHoldMoreRows() {
        for (language in listOf("chart", "Vega-Lite", "vegalite")) assertEquals(DiagramKind.CHART, kind("{\"mark\":\"bar\"}", language))
        assertEquals(DiagramKind.CHART, kind("x".repeat(DiagramSource.MAX_CHART_CHARS), "chart"))
        assertNull(kind("x".repeat(DiagramSource.MAX_CHART_CHARS + 1), "chart"))
        assertNull(kind("{\"mark\":", "chart", closed = false))
        assertNull(kind("{\"mark\":\"bar\"}", "json"))
    }

    @Test fun otherCodeUnfinishedBlocksAndHugeOnesStayCode() {
        assertNull(kind("graph TD", language = "kotlin"))
        assertNull(kind("graph TD", language = ""))
        assertNull(kind("graph TD\n  A --", closed = false))
        assertNull(kind("  \n "))
        assertNull(kind("graph TD\n" + "x".repeat(DiagramSource.MAX_CHARS)))
    }
}
