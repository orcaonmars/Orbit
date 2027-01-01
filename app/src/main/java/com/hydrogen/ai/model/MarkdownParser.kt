package com.hydrogen.ai.model

/**
 * One run of inline text with its formatting. [url] is only ever an http(s) link. For a formula, [text] is the source
 * as written, `$` signs included, so everything that reads text keeps it; [math] is the LaTeX inside.
 */
data class MdSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val url: String? = null,
    val math: String? = null,
    val displayMath: Boolean = false
)

/** Block-level structure of a chat reply, kept free of Compose so it can be unit tested. */
sealed interface MdBlock {
    data class Paragraph(val spans: List<MdSpan>) : MdBlock
    data class Heading(val level: Int, val spans: List<MdSpan>) : MdBlock
    data class ListItem(val marker: String, val indent: Int, val spans: List<MdSpan>) : MdBlock
    data class Quote(val spans: List<MdSpan>) : MdBlock

    /** [closed] is false while a streaming reply has opened a fence but not yet closed it. [meta] is what follows the language. */
    data class CodeBlock(val language: String, val code: String, val closed: Boolean, val meta: String = "") : MdBlock
    data object Rule : MdBlock

    /**
     * A formula on its own line. [source] is the text as written. [latex] is null while a streaming reply has opened
     * the formula but not yet closed it, and then the source is shown.
     */
    data class Math(val source: String, val latex: String?) : MdBlock

    /** GitHub-style table. Every row has exactly [align].size cells. */
    data class Table(
        val header: List<List<MdSpan>>,
        val align: List<MdAlign>,
        val rows: List<List<List<MdSpan>>>
    ) : MdBlock
}

enum class MdAlign { START, CENTER, END }

/**
 * Small, forgiving Markdown subset used by chat models: fenced code, headings, bullet/numbered
 * lists, block quotes, rules, LaTeX formulas and inline bold/italic/code/links. Never throws; unknown syntax
 * falls through as plain text so no reply content is ever lost.
 */
object MarkdownParser {
    const val MAX_INPUT_CHARS = 200_000

    private val FENCE = Regex("""^(`{3,}|~{3,})\s*([^\s`]*)(.*)$""")
    private val HEADING = Regex("""^(#{1,6})\s+(.*)$""")
    private val LIST_ITEM = Regex("""^(\s*)([-*+]|\d{1,9}[.)])\s+(.*)$""")
    private const val ESCAPABLE = "\\`*_[]()#+-.!>~|$"
    private val DELIMITER_CELL = Regex("""^:?-+:?$""")
    const val MAX_TABLE_COLUMNS = 20
    const val MAX_TABLE_ROWS = 500

    fun parse(markdown: String): List<MdBlock> = parseLines(readable(markdown)) { _, _ -> }

    /** The part of [markdown] that is shown. */
    internal fun readable(markdown: String): String {
        var limit = minOf(markdown.length, MAX_INPUT_CHARS)
        if (
            limit > 0 && limit < markdown.length &&
            markdown[limit - 1] in '\uD800'..'\uDBFF' && markdown[limit] in '\uDC00'..'\uDFFF'
        ) limit--
        return markdown.take(limit)
    }

    /**
     * [onSettled] gets a line number and how many blocks come before it, whenever no later text can change those
     * blocks and the lines from there on read the same on their own.
     */
    internal fun parseLines(markdown: String, onSettled: (line: Int, blocks: Int) -> Unit): List<MdBlock> {
        val lines = markdown.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<MdBlock>()
        val paragraph = mutableListOf<String>()
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += MdBlock.Paragraph(parseInline(paragraph.joinToString("\n")))
                paragraph.clear()
            }
        }

        // Raw text of the last list item, so the lines under it ("   **Answer:** 3/4") stay part of that item
        // instead of starting a paragraph at the left edge. Null once anything else comes between.
        var itemMarker: String? = null
        var itemIndent = 0
        val itemText = StringBuilder()
        var blankSinceItem = false
        fun flushItem() {
            val marker = itemMarker ?: return
            blocks += MdBlock.ListItem(marker, itemIndent, parseInline(itemText.toString()))
            itemMarker = null
            itemText.clear()
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            val formula = if (MathText.opensBlock(trimmed)) formulaAt(lines, i) else null
            if (itemMarker != null && trimmed.isNotEmpty()) {
                val indented = line.takeWhile { it == ' ' || it == '\t' }.replace("\t", "    ").length >= 2
                if (formula != null && (indented || !blankSinceItem)) {
                    // Several lines can look like list items of their own ("- x"), so the formula goes in whole.
                    itemText.append(if (blankSinceItem) "\n\n" else "\n").append(formula.block.source)
                    blankSinceItem = false
                    i = formula.nextLine
                    formula.rest?.let { itemText.append(' ').append(it) }
                    continue
                }
                val plainLine = LIST_ITEM.matchEntire(line) == null && HEADING.matchEntire(trimmed) == null &&
                    !isRule(trimmed) && !trimmed.startsWith(">") && !trimmed.startsWith("|") &&
                    FENCE.matchEntire(trimmed) == null &&
                    !('|' in trimmed && i + 1 < lines.size && startTable(trimmed, lines[i + 1].trim()) != null)
                if (plainLine && (indented || !blankSinceItem)) {
                    itemText.append(if (blankSinceItem) "\n\n" else "\n").append(trimmed)
                    blankSinceItem = false
                    i++
                    continue
                }
                flushItem()
            }
            if (formula != null) {
                flushParagraph()
                blocks += formula.block
                i = formula.nextLine
                formula.rest?.let { paragraph += it }
                continue
            }
            val fence = FENCE.matchEntire(trimmed)?.takeUnless {
                // "```inline```" on one line is not an opening fence.
                trimmed.substring(it.groupValues[1].length).contains(it.groupValues[1])
            }
            if (fence != null) {
                flushParagraph()
                val marker = fence.groupValues[1]
                // A fence indented under a list item ("1. Run:\n   ```") is indented with the item; that indentation
                // belongs to the list, not the code, so it is removed from each code line (as CommonMark does).
                val fenceIndent = line.takeWhile { it == ' ' || it == '\t' }.length
                val codeLines = mutableListOf<String>()
                var closed = false
                i++
                while (i < lines.size) {
                    val candidate = lines[i].trim()
                    if (candidate.length >= marker.length && candidate.all { it == marker[0] }) {
                        closed = true
                        i++
                        break
                    }
                    codeLines += stripIndent(lines[i], fenceIndent)
                    i++
                }
                blocks += MdBlock.CodeBlock(fence.groupValues[2], codeLines.joinToString("\n"), closed, fence.groupValues[3].trim())
                if (closed && i < lines.size) onSettled(i, blocks.size)
                continue
            }

            val table = if ('|' in trimmed && i + 1 < lines.size) startTable(trimmed, lines[i + 1].trim()) else null
            if (table != null) {
                flushParagraph()
                val (header, align) = table
                val rows = mutableListOf<List<List<MdSpan>>>()
                i += 2
                while (i < lines.size && rows.size < MAX_TABLE_ROWS) {
                    val row = lines[i].trim()
                    if (row.isEmpty() || '|' !in row) break
                    val cells = splitRow(row)
                    rows += List(align.size) { c -> parseInline(cells.getOrElse(c) { "" }) }
                    i++
                }
                blocks += MdBlock.Table(header.map(::parseInline), align, rows)
                continue
            }

            val heading = HEADING.matchEntire(trimmed)
            val listItem = LIST_ITEM.matchEntire(line)
            when {
                trimmed.isEmpty() -> {
                    flushParagraph()
                    blankSinceItem = true
                    // Indented lines after a blank one can still belong to the list item above.
                    if (itemMarker == null && i + 1 < lines.size) onSettled(i + 1, blocks.size)
                }
                heading != null -> {
                    flushParagraph()
                    blocks += MdBlock.Heading(heading.groupValues[1].length, parseInline(headingText(heading.groupValues[2])))
                }
                isRule(trimmed) -> {
                    flushParagraph()
                    blocks += MdBlock.Rule
                }
                listItem != null -> {
                    flushParagraph()
                    flushItem()
                    if (i + 1 < lines.size) onSettled(i, blocks.size)
                    val rawMarker = listItem.groupValues[2]
                    itemMarker = if (rawMarker[0].isDigit()) rawMarker.dropLast(1) + "." else "•"
                    itemIndent = (listItem.groupValues[1].replace("\t", "    ").length / 2).coerceAtMost(4)
                    itemText.clear()
                    itemText.append(listItem.groupValues[3])
                    blankSinceItem = false
                }
                trimmed.startsWith(">") -> {
                    flushParagraph()
                    blocks += MdBlock.Quote(parseInline(trimmed.removePrefix(">").trimStart()))
                }
                else -> paragraph += trimmed
            }
            i++
        }
        flushItem()
        flushParagraph()
        return blocks
    }

    private class Formula(val block: MdBlock.Math, val rest: String?, val nextLine: Int)

    /** The displayed formula that opens on line [start], with any words after its end, or null for ordinary text. */
    private fun formulaAt(lines: List<String>, start: Int): Formula? {
        val text = StringBuilder()
        val close = if (lines[start].trim().startsWith("$$")) "$$" else "\\]"
        var next = start
        while (next < lines.size && text.length <= MathText.MAX_SOURCE_CHARS) {
            val line = lines[next].trim()
            if (line.isEmpty()) break
            if (next > start) text.append('\n')
            text.append(line)
            next++
            if (line.indexOf(close, if (next == start + 1) 2 else 0) < 0) continue
            // Closed, but not math: ordinary text after all.
            val found = MathText.at(text.toString(), 0) ?: return null
            val rest = text.substring(found.end).trim().ifEmpty { null }
            return Formula(MdBlock.Math(found.source, found.latex), rest, next)
        }
        // No end before the next blank line. Keep the source as it is rather than reading it as Markdown.
        return if (MathText.opensUnfinished(lines[start].trim())) Formula(MdBlock.Math(text.toString(), null), null, next) else null
    }

    /** Three or more of `*`, `-` or `_` alone on a line. Counted by hand: a pattern overflows the stack on a very long line. */
    private fun isRule(trimmed: String): Boolean {
        val mark = trimmed.firstOrNull()
        return (mark == '*' || mark == '-' || mark == '_') && trimmed.all { it == mark || it.isWhitespace() } && trimmed.count { it == mark } >= 3
    }

    /**
     * Drops an optional closing run of `#` (`## Title ##`). It only counts when a space comes before it, so the
     * hash that ends a word stays: `## Learning C#` keeps its "C#".
     */
    private fun headingText(raw: String): String {
        val text = raw.trimEnd()
        var hashStart = text.length
        while (hashStart > 0 && text[hashStart - 1] == '#') hashStart--
        if (hashStart == text.length || (hashStart > 0 && !text[hashStart - 1].isWhitespace())) return text
        return text.substring(0, hashStart).trimEnd()
    }

    /** Removes at most [count] leading spaces or tabs from [line]. */
    private fun stripIndent(line: String, count: Int): String {
        var n = 0
        while (n < count && n < line.length && (line[n] == ' ' || line[n] == '\t')) n++
        return line.substring(n)
    }

    /** Header line + delimiter line (`|---|:--:|`) with the same column count, or null. */
    private fun startTable(headerLine: String, delimiterLine: String): Pair<List<String>, List<MdAlign>>? {
        if ('-' !in delimiterLine || '|' !in delimiterLine) return null
        val specs = splitRow(delimiterLine)
        if (specs.isEmpty() || specs.size > MAX_TABLE_COLUMNS || specs.any { !DELIMITER_CELL.matches(it) }) return null
        val header = splitRow(headerLine)
        if (header.size != specs.size) return null
        val align = specs.map {
            when {
                it.startsWith(':') && it.endsWith(':') -> MdAlign.CENTER
                it.endsWith(':') -> MdAlign.END
                else -> MdAlign.START
            }
        }
        return header to align
    }

    /** Splits `| a | b |` into trimmed cells; `\|` and pipes inside `code` stay in the cell. */
    internal fun splitRow(row: String): List<String> {
        var body = row.trim()
        if (body.startsWith('|')) body = body.substring(1)
        if (body.endsWith('|')) {
            val backslashes = body.dropLast(1).takeLastWhile { it == '\\' }.length
            if (backslashes % 2 == 0) body = body.dropLast(1)
        }
        val first = splitCells(body, literalBacktick = -1)
        // A backtick that never closes is plain text (CommonMark), so it must not swallow the following cells.
        return if (first.unclosedAt < 0) first.cells else splitCells(body, literalBacktick = first.unclosedAt).cells
    }

    private class SplitCells(val cells: List<String>, val unclosedAt: Int)

    private fun splitCells(body: String, literalBacktick: Int): SplitCells {
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var inCode = false
        var openedAt = -1
        var i = 0
        while (i < body.length) {
            val c = body[i]
            when {
                c == '\\' && !inCode && i + 1 < body.length &&
                    (body[i + 1] == '\\' || body[i + 1] == '`') -> {
                    // Preserve escape pairs for parseInline without toggling code state.
                    cell.append(c).append(body[i + 1])
                    i += 2
                    continue
                }
                c == '\\' && i + 1 < body.length && body[i + 1] == '|' -> {
                    // parseInline unescapes \| outside code; inside a code span keep a bare pipe.
                    cell.append(if (inCode) "|" else "\\|")
                    i += 2
                    continue
                }
                c == '`' && i != literalBacktick -> {
                    inCode = !inCode
                    if (inCode) openedAt = i
                }
                c == '|' && !inCode -> {
                    cells += cell.toString().trim()
                    cell.clear()
                    i++
                    continue
                }
            }
            cell.append(c)
            i++
        }
        cells += cell.toString().trim()
        return SplitCells(cells, if (inCode) openedAt else -1)
    }

    fun parseInline(text: String): List<MdSpan> {
        val out = mutableListOf<MdSpan>()
        val buf = StringBuilder()
        var bold = false
        var italic = false
        fun emit() {
            if (buf.isNotEmpty()) {
                out += MdSpan(buf.toString(), bold = bold, italic = italic)
                buf.clear()
            }
        }

        var lastStarCloser = -2
        var lastUnderscoreCloser = -2
        fun hasCloser(from: Int, delimiter: Char): Boolean {
            val last = if (delimiter == '*') {
                if (lastStarCloser == -2) lastStarCloser = findLastCloser(text, delimiter)
                lastStarCloser
            } else {
                if (lastUnderscoreCloser == -2) lastUnderscoreCloser = findLastCloser(text, delimiter)
                lastUnderscoreCloser
            }
            return last > from
        }
        var lastBoldStarCloser = -2
        var lastBoldUnderscoreCloser = -2
        fun hasBoldCloser(from: Int, delimiter: Char): Boolean {
            val last = if (delimiter == '*') {
                if (lastBoldStarCloser == -2) lastBoldStarCloser = findLastBoldCloser(text, delimiter)
                lastBoldStarCloser
            } else {
                if (lastBoldUnderscoreCloser == -2) lastBoldUnderscoreCloser = findLastBoldCloser(text, delimiter)
                lastBoldUnderscoreCloser
            }
            return last > from
        }

        var nextLabelEnd = -1
        var i = 0
        while (i < text.length) {
            val c = text[i]
            val prev = if (i > 0) text[i - 1] else ' '
            val formula = if (c == '$' || c == '\\') MathText.at(text, i) else null
            when {
                formula != null -> {
                    emit()
                    out += MdSpan(formula.source, bold = bold, italic = italic, math = formula.latex, displayMath = formula.display)
                    i = formula.end
                }
                c == '\\' && i + 1 < text.length && text[i + 1] in ESCAPABLE -> {
                    buf.append(text[i + 1])
                    i += 2
                }
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        emit()
                        out += MdSpan(text.substring(i + 1, end), bold = bold, italic = italic, code = true)
                        i = end + 1
                    } else {
                        buf.append(c)
                        i++
                    }
                }
                c == '[' -> {
                    if (nextLabelEnd <= i) {
                        nextLabelEnd = closingBracket(text, i + 1) ?: text.length
                    }
                    val link = parseLink(text, i, nextLabelEnd)
                    if (link != null) {
                        emit()
                        val (label, url, next) = link
                        out += MdSpan(label, bold = bold, italic = italic, url = url.takeIf(::isSafeUrl))
                        i = next
                    } else {
                        buf.append(c)
                        i++
                    }
                }
                (c == '*' || c == '_') && i + 1 < text.length && text[i + 1] == c -> {
                    val delimiter = "$c$c"
                    val opens = !bold && canOpen(text, i + 2, prev, c) && text.indexOf(delimiter, i + 2) > i + 2 && hasBoldCloser(i + 2, c)
                    if (bold || opens) {
                        emit()
                        bold = !bold
                    } else {
                        buf.append(delimiter)
                    }
                    i += 2
                }
                c == '*' || c == '_' -> {
                    val closes = italic && prev != ' ' &&
                        (c == '*' || i + 1 >= text.length || !text[i + 1].isLetterOrDigit())
                    val opens = !italic && canOpen(text, i + 1, prev, c) && hasCloser(i + 1, c)
                    if (closes || opens) {
                        emit()
                        italic = !italic
                    } else {
                        buf.append(c)
                    }
                    i++
                }
                else -> {
                    buf.append(c)
                    i++
                }
            }
        }
        emit()
        return out
    }

    /** Opening delimiter must be followed by non-space; `_` must not sit inside a word (snake_case). */
    private fun canOpen(text: String, after: Int, prev: Char, c: Char): Boolean =
        after < text.length && !text[after].isWhitespace() && !(c == '_' && prev.isLetterOrDigit())

    private fun findLastBoldCloser(text: String, c: Char): Int {
        var j = text.length - 2
        while (j >= 0) {
            if (text[j] == c && text[j + 1] == c) {
                var start = j
                while (start > 0 && text[start - 1] == '\\') start--
                if ((j - start) % 2 == 0) return j
            }
            j--
        }
        return -1
    }

    private fun findLastCloser(text: String, c: Char): Int {
        var j = text.lastIndexOf(c)
        while (j > 0) {
            val before = text[j - 1]
            val after = if (j + 1 < text.length) text[j + 1] else ' '
            if (!before.isWhitespace() && after != c && (c == '*' || !after.isLetterOrDigit())) {
                var start = j
                while (start > 0 && text[start - 1] == '\\') start--
                if ((j - start) % 2 == 0) return j
            }
            j = text.lastIndexOf(c, j - 1)
        }
        return -1
    }

    private fun parseLink(text: String, start: Int, labelEnd: Int): Triple<String, String, Int>? {
        if (labelEnd <= start + 1 || labelEnd + 1 >= text.length || text[labelEnd + 1] != '(') return null
        // Wikipedia-style URLs contain balanced parentheses: https://en.wikipedia.org/wiki/Foo_(bar).
        // Stop only at the ')' that closes the destination, so the link is not cut short mid-URL.
        val urlEnd = closingParen(text, labelEnd + 2) ?: return null
        if (urlEnd <= labelEnd + 2) return null
        val url = unescapeParens(text.substring(labelEnd + 2, urlEnd).trim())
        if (url.any { it.isWhitespace() }) return null
        return Triple(unescapeLabel(text.substring(start + 1, labelEnd)), url, urlEnd + 1)
    }

    /** Index of the unescaped `]` that closes a link label starting at [from]. */
    private fun closingBracket(text: String, from: Int): Int? {
        var i = from
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                ']' -> return i
                else -> i++
            }
        }
        return null
    }

    private fun unescapeLabel(label: String): String {
        if ('\\' !in label) return label
        val out = StringBuilder(label.length)
        var i = 0
        while (i < label.length) {
            val c = label[i]
            if (c == '\\' && i + 1 < label.length && label[i + 1] in ESCAPABLE) {
                out.append(label[i + 1])
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** `\(` / `\)` in a destination are Markdown escapes for the literal characters. */
    private fun unescapeParens(url: String): String {
        if ('\\' !in url) return url
        val out = StringBuilder(url.length)
        var i = 0
        while (i < url.length) {
            val c = url[i]
            if (c == '\\' && i + 1 < url.length && (url[i + 1] == '(' || url[i + 1] == ')')) {
                out.append(url[i + 1])
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** Index of the `)` that closes the destination opened at [from] - 1, honouring nesting and `\)`. */
    private fun closingParen(text: String, from: Int): Int? {
        var depth = 1
        var i = from
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '(' -> {
                    depth++
                    i++
                }
                ')' -> {
                    depth--
                    if (depth == 0) return i
                    i++
                }
                else -> i++
            }
        }
        return null
    }

    /** Only plain web links are made clickable; never javascript:, intent:, file: or content:. */
    fun isSafeUrl(url: String): Boolean {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true) && !uri.scheme.equals("http", ignoreCase = true)) return false
        // A clickable destination needs an actual host, not a bare scheme or misleading user-info prefix.
        return !uri.host.isNullOrBlank() && uri.rawUserInfo == null && (uri.port == -1 || uri.port in 1..65535)
    }
}

/**
 * Reads a reply again and again while it grows. Blocks that no later word can change are kept, so each frame only reads
 * the last few lines. The result is always what [MarkdownParser.parse] gives for the same text.
 */
class GrowingMarkdown {
    private var settled = ""
    private val kept = mutableListOf<MdBlock>()

    /** Characters read by the last call. */
    internal var read = 0
        private set

    fun parse(markdown: String): List<MdBlock> {
        val text = MarkdownParser.readable(markdown)
        if (!text.startsWith(settled)) {
            settled = ""
            kept.clear()
        }
        val tail = text.substring(settled.length)
        read = tail.length
        var line = 0
        var count = 0
        val blocks = MarkdownParser.parseLines(tail) { at, before -> line = at; count = before }
        val all = kept + blocks
        if (line > 0) {
            var end = 0
            repeat(line) { end = tail.indexOf('\n', end) + 1 }
            settled = text.substring(0, settled.length + end)
            kept += blocks.subList(0, count)
        }
        return all
    }
}
