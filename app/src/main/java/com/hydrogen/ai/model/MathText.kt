package com.hydrogen.ai.model

/**
 * Finds LaTeX in a reply: `$…$` and `\(…\)` in a line, `$$…$$` and `\[…\]` on their own. A dollar sign is far more
 * often money than math, so a pair only counts when its spacing and its content look like a formula; everything else
 * stays the text it was. Pure Kotlin, linear in the length of the text.
 */
object MathText {
    /** Longer than this is shown as source. A formula people read fits many times over. */
    const val MAX_SOURCE_CHARS = 2_000
    private const val MAX_INLINE_DOLLAR_CHARS = 400

    /** [source] is the text as written, delimiters included; [end] is the offset after it. */
    data class Found(val source: String, val latex: String, val display: Boolean, val end: Int)

    /** The formula that starts at [at] in [text], or null when what is there is ordinary text. */
    fun at(text: String, at: Int): Found? = when {
        text.startsWith("$$", at) -> delimited(text, at, "$$", "$$", display = true)
        text.startsWith("\\[", at) -> delimited(text, at, "\\[", "\\]", display = true)
        text.startsWith("\\(", at) -> delimited(text, at, "\\(", "\\)", display = false)
        text.startsWith("$", at) -> dollars(text, at)
        else -> null
    }

    private fun delimited(text: String, at: Int, open: String, close: String, display: Boolean): Found? {
        if (precededByBackslash(text, at)) return null
        val from = at + open.length
        val last = minOf(text.length, from + MAX_SOURCE_CHARS)
        var end = from
        while (true) {
            // Only this far, so a reply full of openings with no end stays quick to read.
            while (end < last && !text.startsWith(close, end)) end++
            if (end >= last) return null
            // `\\]` ends a row and then has a bracket; it does not close the formula.
            if (precededByBackslash(text, end)) end++ else break
        }
        val latex = text.substring(from, end)
        if (BLANK_LINE.containsMatchIn(latex) || !looksLikeMath(latex)) return null
        // "\\[1\\]" and "\\[x\\]" are escaped brackets in Markdown: a source number or a checkbox.
        if (open == "\\[" && !COMMAND.containsMatchIn(latex) && latex.none { it in "^_=<>+*/" }) return null
        return Found(text.substring(at, end + close.length), latex.trim(), display, end + close.length)
    }

    /** `$x$`: no space inside the signs, one line, and not next to a letter or digit, so prices and shell names stay text. */
    private fun dollars(text: String, at: Int): Found? {
        val before = text.getOrNull(at - 1)
        if (before == '$' || before == '\\' || before?.isLatinWord() == true) return null
        val first = text.getOrNull(at + 1) ?: return null
        if (first.isWhitespace() || first == '$') return null
        val last = minOf(text.length, at + 1 + MAX_INLINE_DOLLAR_CHARS)
        var i = at + 1
        while (i < last) {
            when (text[i]) {
                '\n', '`' -> return null
                '\\' -> i++
                '$' -> {
                    val after = text.getOrNull(i + 1)
                    if (text[i - 1].isWhitespace() || after == '$' || after?.isLatinWord() == true) return null
                    val latex = text.substring(at + 1, i)
                    return if (looksLikeMath(latex)) Found(text.substring(at, i + 1), latex, false, i + 1) else null
                }
            }
            i++
        }
        return null
    }

    /**
     * False for prose that happens to sit between two delimiters, such as "$5 and 10$" or "\[see below\]". A LaTeX
     * command, a script or an equation is enough to be math, unless it starts with an amount and reads like a sentence.
     */
    internal fun looksLikeMath(latex: String): Boolean {
        if (latex.isBlank()) return false
        val bare = COMMAND.replace(TEXT_GROUP.replace(latex, " "), " ")
        val words = WORD.containsMatchIn(bare)
        val spaced = latex.trim().any { it.isWhitespace() }
        val commands = COMMAND.containsMatchIn(latex)
        if (commands) return true
        // An amount and then words, as in "$10, or 20$".
        if (AMOUNT_AND_WORDS.containsMatchIn(latex) && latex.none { it in "^_=<>+-*/" }) return false
        val cjk = bare.any { Character.isIdeographic(it.code) }
        val marks = latex.any { it in "^_={}<>" }
        if (words && spaced || cjk) return marks && !latex.trimStart().first().isDigit()
        return true
    }

    /** A line that opens a displayed formula: `$$` or `\[`, alone or with the formula after it. */
    fun opensBlock(line: String): Boolean = line.startsWith("$$") || line.startsWith("\\[")

    /**
     * True when an opened formula with no end yet is worth showing as its source, as while a reply is arriving:
     * the delimiter stands alone, or LaTeX follows it.
     */
    fun opensUnfinished(line: String): Boolean {
        if (!opensBlock(line)) return false
        val rest = line.substring(2).trim()
        return rest.isEmpty() || COMMAND.containsMatchIn(rest)
    }

    private fun precededByBackslash(text: String, at: Int): Boolean {
        var start = at
        while (start > 0 && text[start - 1] == '\\') start--
        return (at - start) % 2 != 0
    }

    private fun Char.isLatinWord() = isDigit() || (isLetter() && !Character.isIdeographic(code))

    private val BLANK_LINE = Regex("\\n[ \\t]*\\n")
    private val COMMAND = Regex("\\\\[A-Za-z]+")
    private val TEXT_GROUP = Regex("\\\\(?:text|textbf|textit|textrm|mbox|mathrm|operatorname\\*?)\\s*\\{[^{}]*\\}")
    private val AMOUNT_AND_WORDS = Regex("^\\d[^A-Za-z]*\\s[A-Za-z]{2,}")
    private val WORD = Regex("[A-Za-z]{3,}")
}
