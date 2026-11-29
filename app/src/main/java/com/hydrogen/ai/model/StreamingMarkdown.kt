package com.hydrogen.ai.model

/**
 * A reply that is still arriving can end in bare markdown syntax: a heading's "##" before its words, a list
 * marker, a quote mark or an opening fence. Rendered as is, those flash on screen as raw symbols for a moment.
 * [settled] hides such a trailing line until the words after it arrive. Finished replies are shown untouched.
 */
object StreamingMarkdown {
    private const val MAX_DANGLING_TAIL = 64
    private val DANGLING = Regex("""^(#{1,6}|[-*+]|\d{1,3}[.)]|>|\*{1,2}|_{1,2}|(`{1,3}|~{3,})[^\s`~]*)$""")

    fun settled(content: String): String {
        val cut = content.lastIndexOf('\n') + 1
        var start = cut
        var end = content.length
        while (start < end && (content[start] == ' ' || content[start] == '\t')) start++
        while (end > start && (content[end - 1] == ' ' || content[end - 1] == '\t')) end--
        val trimmedLen = end - start
        if (trimmedLen == 0 || trimmedLen > MAX_DANGLING_TAIL) return content
        val tail = content.substring(start, end)
        return if (DANGLING.matches(tail)) content.substring(0, cut).trimEnd('\n') else content
    }
}
