package com.hydrogen.ai.model

import kotlinx.serialization.Serializable

/** Actual search evidence, independent of whether a model was allowed to search. No raw queries or tool payloads. */
@Serializable
data class WebSearchResult(val sources: List<WebSource>, val failed: Boolean = false) {
    fun safeSources(): List<WebSource> = sources.take(GroundingSources.MAX_SOURCES)
        .mapNotNull { GroundingSources.source(it.url, it.title, it.ends) }
        .distinctBy { GroundingSources.urlKey(it.url) }

    /**
     * Display-only links. Keep the original reply, including its code, unchanged in storage and model context.
     * Use numbered links to the same destinations as the visible source list. Missing, conflicting or unsafe
     * positions fall back to the tappable source list.
     */
    fun inlineMarkdown(answer: String): String {
        if (answer.isBlank() || PdfMarkdown.hasDocument(answer)) return answer
        val links = sortedMapOf<Int, MutableList<String>>()
        for ((index, source) in safeSources().withIndex()) {
            val url = GroundingSources.encodeMarkdownUrl(source.url)
            val label = "\\[${index + 1}\\]"
            source.ends.distinct().forEach { end ->
                if (end !in 1..answer.length || answer[end - 1].isHighSurrogate()) return@forEach
                val from = (end - url.length - 4).coerceAtLeast(0)
                if (answer.substring(from, end).contains("]($url)")) return@forEach
                links.getOrPut(end) { mutableListOf() }.add(" [$label]($url)")
            }
        }
        if (links.isEmpty()) return answer
        // Avoid changing a runnable example or breaking links in the original Markdown.
        return buildString(answer.length) {
            var fence: Char? = null
            var cursor = 0
            val pending = links.entries.iterator()
            var next = pending.next()
            for (line in answer.lineSequence()) {
                val trimmed = line.trimStart()
                val delimiter = trimmed.startsWith("```") || trimmed.startsWith("~~~")
                val canInsert = fence == null && !delimiter && !line.startsWith("    ") &&
                    '`' !in line && "](" !in line && !line.startsWith('\t')
                if (delimiter) {
                    if (fence == null) fence = trimmed.first() else if (fence == trimmed.first()) fence = null
                }
                val end = cursor + line.length
                while (next.key <= end) {
                    if (canInsert && next.key > cursor) {
                        append(answer, cursor, next.key)
                        next.value.forEach { append(it) }
                        cursor = next.key
                    }
                    if (!pending.hasNext()) {
                        append(answer, cursor, answer.length)
                        return@buildString
                    }
                    next = pending.next()
                }
                var lineEnd = end
                if (answer.getOrNull(lineEnd) == '\r') lineEnd++
                if (answer.getOrNull(lineEnd) == '\n') lineEnd++
                append(answer, cursor, lineEnd)
                cursor = lineEnd
            }
        }
    }
}
