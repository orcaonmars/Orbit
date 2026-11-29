package com.hydrogen.ai.model

/**
 * Turns a parsed Markdown table into spreadsheet text: RFC 4180 CSV, or tab-separated values that paste straight
 * into Sheets/Excel cells. Cells are plain text (formatting and link targets dropped). A cell that a spreadsheet would
 * run as a formula (=, +, @, tab, or '-' that is not a plain number) gets a leading apostrophe, so pasting a model's
 * table can never execute anything.
 */
object TableCsv {
    private val PLAIN_NUMBER = Regex("""^-\d+(?:[.,]\d+)*$""")

    fun toCsv(table: MdBlock.Table): String =
        lines(table).joinToString("\n") { row -> row.joinToString(",") { csvField(it) } }

    fun toTsv(table: MdBlock.Table): String =
        lines(table).joinToString("\n") { row -> row.joinToString("\t") { tsvField(it) } }

    fun cellText(spans: List<MdSpan>): String = spans.joinToString("") { it.text }.trim()

    /** Prefixes an apostrophe when a spreadsheet would treat the text as a formula. */
    fun guardFormula(text: String): String {
        // Look past invisible format characters (U+200B, U+FEFF, ...) that trim() keeps, so they can't hide a formula.
        val start = text.indexOfFirst { !isInvisibleFormat(it) }
        if (start < 0) return text
        val meaningful = text.substring(start)
        val risky = when (meaningful[0]) {
            '=', '+', '@', '\t', '\r' -> true
            '-' -> !PLAIN_NUMBER.matches(meaningful)
            else -> false
        }
        return if (risky) "'$text" else text
    }

    private fun isInvisibleFormat(ch: Char): Boolean =
        ch == '\uFEFF' || Character.getType(ch) == Character.FORMAT.toInt()

    /** Every row padded with empty cells to the widest row, so spreadsheet columns line up; no cell is dropped. */
    private fun lines(table: MdBlock.Table): List<List<String>> {
        val raw = (listOf(table.header) + table.rows).map { row -> row.map { cellText(it) } }
        val width = raw.maxOf { it.size }
        return raw.map { row -> if (row.size < width) row + List(width - row.size) { "" } else row }
    }

    private fun csvField(text: String): String {
        val safe = guardFormula(text)
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else {
            safe
        }
    }

    /**
     * Excel and Sheets read a pasted cell that starts with '"' as a quoted field, which can swallow the following
     * cells and rows; such a cell is quoted with its quotes doubled. Guarded cells start with an apostrophe instead.
     */
    private fun tsvField(text: String): String {
        val safe = guardFormula(text.replace(Regex("[\\t\\r\\n]+"), " ").trim())
        return if (safe.startsWith('"')) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
