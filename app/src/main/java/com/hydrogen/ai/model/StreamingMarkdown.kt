package com.hydrogen.ai.model

/**
 * A reply that is still arriving can end in bare markdown syntax: a heading's "##" before its words, a list
 * marker, a quote mark or an opening fence. Rendered as is, those flash on screen as raw symbols for a moment.
 * [settled] hides such a trailing line until the words after it arrive. Finished replies are shown untouched.
 */
object StreamingMarkdown {
    private const val MAX_DANGLING_TAIL = 64
    private val DANGLING = Regex("""^(#{1,6}|[-*+]|\d{1,3}[.)]|>|\*{1,2}|_{1,2}|(`{1,3}|~{3,})[^\s`~]*)$""").toPattern()

    private val INLINE = Regex("""\\.|(\x60+|\*\*|__|~~)|(?<!\w)([*_])(?!\s)|(?<!\s)([*_])(?!\w)""")

    /** Buffer only unstable syntax and the unfinished word. This value never replaces stored content. */
    fun preview(content: String): String {
        val cut = content.lastIndexOf('\n') + 1
        if (("```" in content || "~~~" in content) && hasOpenFence(content, cut)) {
            val tail = content.substring(cut).trim()
            return if (tail == "`" || tail == "``" || tail == "~" || tail == "~~") {
                content.substring(0, cut).trimEnd('\n')
            } else content
        }
        val line = content.substring(cut).trimStart()
        // A table header is ambiguous until its separator is complete. Never paint partial cells.
        if (cut > 0 && line.all { it in "|-: \t\r" }) {
            val previous = content.lastIndexOf('\n', cut - 2) + 1
            val heading = content.substring(previous, cut - 1).trim()
            if ('|' in heading && heading.any { it !in "|-: \t" }) {
                val before = content.lastIndexOf('\n', previous - 2) + 1
                if (previous == 0 || '|' !in content.substring(before, previous)) {
                    return content.substring(0, previous).trimEnd('\n')
                }
            }
        }
        if (line.startsWith('|') || " |" in line) return content.substring(0, cut).trimEnd('\n')

        var end = content.length
        val bracket = content.lastIndexOf('[')
        if (bracket >= cut) {
            val close = content.indexOf(']', bracket)
            if (close < 0 || close == content.lastIndex ||
                (content[close + 1] == '(' && content.indexOf(')', close + 1) == -1)) {
                end = if (content.getOrNull(bracket - 1) == '!') bracket - 1 else bracket
            }
        }
        var delimiter: String? = null
        var opening = -1
        for (match in INLINE.findAll(content, cut)) {
            if (match.range.first >= end) break
            val token = match.value
            if (token.startsWith('\\')) continue
            if (token == delimiter) {
                delimiter = null
                opening = -1
            } else if (delimiter == null && match.groups[3] == null) {
                delimiter = token
                opening = match.range.first
            }
        }
        if (opening >= 0) end = opening
        var word = end
        while (word > cut && end - word <= MAX_DANGLING_TAIL) {
            val c = content[word - 1]
            if (c.isWhitespace() || c in '\u3040'..'\u30ff' || c in '\u3400'..'\u9fff' || c in '\uac00'..'\ud7af') break
            word--
        }
        if (end - word <= MAX_DANGLING_TAIL) end = word
        return settled(content.substring(0, end).trimEnd())
    }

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
