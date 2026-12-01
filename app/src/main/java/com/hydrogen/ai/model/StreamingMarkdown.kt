package com.hydrogen.ai.model

/**
 * A reply that is still arriving can end in bare markdown syntax: a heading's "##" before its words, a list
 * marker, a quote mark or an opening fence. Rendered as is, those flash on screen as raw symbols for a moment.
 * [settled] hides such a trailing line until the words after it arrive. Finished replies are shown untouched.
 */
object StreamingMarkdown {
    private const val MAX_DANGLING_TAIL = 64
    private val DANGLING = Regex("""^(#{1,6}|[-*+]|\d{1,3}[.)]|>|\*{1,2}|_{1,2}|(`{1,3}|~{3,})[^\s`~]*)$""").toPattern()

    fun settled(content: String): String {
        val cut = content.lastIndexOf('\n') + 1
        var start = cut
        var end = content.length
        while (start < end && (content[start] == ' ' || content[start] == '\t')) start++
        while (end > start && (content[end - 1] == ' ' || content[end - 1] == '\t')) end--
        val trimmedLen = end - start
        if (trimmedLen == 0 || trimmedLen > MAX_DANGLING_TAIL) return content
        if (!DANGLING.matcher(content).region(start, end).matches() || hasOpenFence(content, cut)) return content
        return content.substring(0, cut).trimEnd('\n')
    }

    /**
     * Check preceding complete lines only when a short dangling tail would otherwise be hidden.
     * Match the forgiving renderer's trimmed fence lines, marker lengths and inline fence rule.
     * Scan indices rather than allocating a second copy of the response or a list of its lines.
     */
    private fun hasOpenFence(content: String, cut: Int): Boolean {
        var marker: Char? = null
        var fenceLength = 0
        var lineStart = 0
        while (lineStart < cut) {
            val lineEnd = content.indexOf('\n', lineStart)
            var start = lineStart
            var end = lineEnd
            while (start < end && content[start].isWhitespace()) start++
            while (end > start && content[end - 1].isWhitespace()) end--
            if (end - start >= 3) {
                val c = content[start]
                if (c == '`' || c == '~') {
                    var markerEnd = start + 1
                    while (markerEnd < end && content[markerEnd] == c) markerEnd++
                    val length = markerEnd - start
                    if (marker == null && length >= 3 && !containsMarkerRun(content, markerEnd, end, c, length)) {
                        marker = c
                        fenceLength = length
                    } else if (marker == c && length >= fenceLength && markerEnd == end) {
                        marker = null
                    }
                }
            }
            lineStart = lineEnd + 1
        }
        return marker != null
    }

    private fun containsMarkerRun(content: String, start: Int, end: Int, marker: Char, length: Int): Boolean {
        var count = 0
        for (i in start until end) {
            count = if (content[i] == marker) count + 1 else 0
            if (count >= length) return true
        }
        return false
    }
}
