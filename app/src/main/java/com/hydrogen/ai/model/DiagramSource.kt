package com.hydrogen.ai.model

/** What a block in a reply draws: a Vega-Lite chart, or a Mermaid diagram named by its first word. */
enum class DiagramKind { FLOWCHART, SEQUENCE, CLASS, STATE, ENTITY, GANTT, PIE, MINDMAP, CHART, OTHER }

object DiagramSource {
    /** Longer than this stays source. */
    const val MAX_CHARS = 10_000
    const val MAX_EDGES = 200
    /** A chart carries its rows with it, so it may be longer. */
    const val MAX_CHART_CHARS = 50_000

    /** The kind of diagram in [block], or null when it is ordinary code, too long or still arriving. */
    fun kind(block: MdBlock.CodeBlock): DiagramKind? {
        if (!block.closed || block.code.isBlank()) return null
        val language = block.language.trim().lowercase()
        if (language == "chart" || language == "vega-lite" || language == "vegalite") {
            return DiagramKind.CHART.takeIf { block.code.length <= MAX_CHART_CHARS }
        }
        if (language != "mermaid" && language != "mmd" || block.code.length > MAX_CHARS) return null
        return when (firstWord(block.code)) {
            "graph", "flowchart", "flowchart-elk" -> DiagramKind.FLOWCHART
            "sequencediagram" -> DiagramKind.SEQUENCE
            "classdiagram", "classdiagram-v2" -> DiagramKind.CLASS
            "statediagram", "statediagram-v2" -> DiagramKind.STATE
            "erdiagram" -> DiagramKind.ENTITY
            "gantt" -> DiagramKind.GANTT
            "pie" -> DiagramKind.PIE
            "mindmap" -> DiagramKind.MINDMAP
            else -> DiagramKind.OTHER
        }
    }

    /** Skips a `---` settings block and `%%` comments at the top. */
    private fun firstWord(code: String): String {
        val lines = code.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        var i = 0
        if (lines[0] == "---") {
            val end = lines.drop(1).indexOf("---")
            if (end >= 0) i = end + 2
        }
        while (i < lines.size && lines[i].startsWith("%%")) i++
        return lines.getOrNull(i).orEmpty().takeWhile { it.isLetterOrDigit() || it == '-' }.lowercase()
    }
}
