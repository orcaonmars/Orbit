package com.hydrogen.ai.model

/** A reply as someone would type it into a message: no Markdown signs, but every word, link and line of code. */
object PlainReply {

    fun of(markdown: String): String {
        // The parser stops at its limit. Half a copy is worse than one with signs in it.
        if (markdown.length > MarkdownParser.MAX_INPUT_CHARS) return markdown
        val out = StringBuilder()
        var before: MdBlock? = null
        for (block in MarkdownParser.parse(markdown)) {
            val text = text(block)
            if (text.isEmpty()) continue
            if (before != null) out.append(if (before is MdBlock.ListItem && block is MdBlock.ListItem) "\n" else "\n\n")
            out.append(text)
            before = block
        }
        return out.toString().trim()
    }

    private fun text(block: MdBlock): String = when (block) {
        is MdBlock.Paragraph -> words(block.spans)
        is MdBlock.Heading -> words(block.spans)
        is MdBlock.ListItem -> "  ".repeat(block.indent) + block.marker + " " + words(block.spans)
        is MdBlock.Quote -> words(block.spans)
        is MdBlock.CodeBlock -> block.code.trimEnd()
        is MdBlock.Math -> block.source.trim()
        is MdBlock.Table -> (listOf(block.header) + block.rows).joinToString("\n") { row -> row.joinToString("\t") { words(it) } }
        MdBlock.Rule -> ""
    }

    /** A link keeps its address, unless the words are the address. */
    private fun words(spans: List<MdSpan>): String = buildString {
        spans.forEachIndexed { i, span ->
            append(span.text)
            val url = span.url ?: return@forEachIndexed
            val label = spans.subList(0, i + 1).takeLastWhile { it.url == url }.joinToString("") { it.text }
            if (spans.getOrNull(i + 1)?.url != url && label != url) append(" (").append(url).append(")")
        }
    }
}
