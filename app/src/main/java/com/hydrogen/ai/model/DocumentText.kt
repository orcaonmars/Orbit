package com.hydrogen.ai.model

/** What a saved document says. The PDF and the Word file are both made from it. */
object DocumentText {
    private val BREAK = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val TASK = Regex("^\\[([ xX])] ")

    /** The blocks of [markdown], under [title] unless the document starts with a title of its own. */
    fun read(title: String, markdown: String): List<MdBlock> {
        val blocks = MarkdownParser.parse(markdown).map(::tidy)
        val first = blocks.firstOrNull()
        return if (first is MdBlock.Heading && first.level == 1) blocks
        else listOf(MdBlock.Heading(1, listOf(MdSpan(title)))) + blocks
    }

    /** Models write `<br>` for a new line in a table, and `[x]` for a ticked box. */
    private fun tidy(block: MdBlock): MdBlock = when (block) {
        is MdBlock.Paragraph -> block.copy(spans = tidy(block.spans))
        is MdBlock.Heading -> block.copy(spans = tidy(block.spans))
        is MdBlock.Quote -> block.copy(spans = tidy(block.spans))
        is MdBlock.ListItem -> block.copy(spans = boxed(tidy(block.spans)))
        is MdBlock.Table -> block.copy(header = block.header.map(::tidy), rows = block.rows.map { row -> row.map(::tidy) })
        is MdBlock.CodeBlock, is MdBlock.Math, MdBlock.Rule -> block
    }

    private fun tidy(spans: List<MdSpan>): List<MdSpan> =
        spans.map { if (it.code || it.math != null) it else it.copy(text = BREAK.replace(it.text, "\n")) }

    private fun boxed(spans: List<MdSpan>): List<MdSpan> {
        val first = spans.firstOrNull() ?: return spans
        val box = TASK.find(first.text)?.takeIf { !first.code && first.math == null } ?: return spans
        val mark = if (box.groupValues[1].isBlank()) "☐ " else "☑ "
        return listOf(first.copy(text = mark + first.text.substring(box.range.last + 1))) + spans.drop(1)
    }

    /** The language that decides which shapes Chinese, Japanese and Korean characters get, and Word's font for them. */
    fun asianFont(text: String): Pair<String, String> = when {
        text.any { it in '぀'..'ヿ' } -> "ja" to "Yu Gothic"
        text.any { it in '가'..'힯' } -> "ko" to "Malgun Gothic"
        else -> "zh-CN" to "Microsoft YaHei"
    }
}
