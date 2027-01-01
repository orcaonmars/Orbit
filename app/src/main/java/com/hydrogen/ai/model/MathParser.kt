package com.hydrogen.ai.model

/** TeX's kinds of symbols. The space between two neighbours depends on them. */
enum class MathKind { ORD, OP, BIN, REL, OPEN, CLOSE, PUNCT, INNER }

enum class MathFont { MAIN, ITALIC, BOLD, BOLD_ITALIC, MAIN_ITALIC, AMS, CALLIGRAPHIC, FRAKTUR, SCRIPT, SANS, MONO }

enum class MathStyle(val scale: Float) { DISPLAY(1f), TEXT(1f), SCRIPT(0.7f), SCRIPT_SCRIPT(0.5f) }

/** A formula as a tree. Pure Kotlin; `ui/math` measures and draws it. */
sealed interface MathNode {
    data class Symbol(val text: String, val font: MathFont, val kind: MathKind, val struck: Boolean = false) : MathNode

    /** A large operator such as a sum, or a named one such as `sin`. Its limits go above and below when [limits]. */
    data class Operator(val text: String, val named: Boolean, val limits: Boolean) : MathNode
    data class Text(val text: String, val font: MathFont) : MathNode
    data class Row(val items: List<MathNode>) : MathNode
    data class Scripts(val base: MathNode, val sub: MathNode?, val sup: MathNode?) : MathNode
    data class Fraction(
        val top: MathNode, val bottom: MathNode, val line: Boolean = true, val style: MathStyle? = null,
        val open: String = "", val close: String = ""
    ) : MathNode
    data class Root(val body: MathNode, val index: MathNode?) : MathNode

    /** [parts] are split by `\middle` delimiters, so there is one more part than [middles]. */
    data class Fenced(val open: String, val parts: List<MathNode>, val middles: List<String>, val close: String) : MathNode
    data class Delimiter(val text: String, val size: Int, val kind: MathKind) : MathNode
    data class Accent(val body: MathNode, val mark: String) : MathNode
    data class Decorated(val body: MathNode, val decoration: Decoration) : MathNode

    /** Small things over or under a base; the result spaces like [kind]. */
    data class Stack(val base: MathNode, val over: MathNode?, val under: MathNode?, val kind: MathKind) : MathNode
    data class LongArrow(val head: ArrowHead, val over: MathNode?, val under: MathNode?) : MathNode
    data class Grid(
        val rows: List<List<MathNode>>, val align: List<MdAlign>, val gaps: List<Float>, val open: String, val close: String,
        val style: MathStyle, val bars: Set<Int> = emptySet(), val lines: Set<Int> = emptySet(), val loose: Boolean = false
    ) : MathNode
    data class Styled(val body: MathNode, val style: MathStyle) : MathNode
    data class Colored(val body: MathNode, val color: Int) : MathNode
    data class Kinded(val body: MathNode, val kind: MathKind) : MathNode
    data class Space(val em: Float) : MathNode

    enum class Decoration {
        OVERLINE, UNDERLINE, OVER_RIGHT_ARROW, OVER_LEFT_ARROW, OVER_BOTH_ARROW, OVER_BRACE, UNDER_BRACE, WIDE_HAT, WIDE_TILDE,
        BOX, STRIKE_UP, STRIKE_DOWN, STRIKE_BOTH, HIDDEN, HIDDEN_WIDTH, HIDDEN_HEIGHT
    }

    enum class ArrowHead { RIGHT, LEFT, BOTH, RIGHT_DOUBLE, LEFT_DOUBLE, BOTH_DOUBLE, MAPS_TO, NONE_DOUBLE }
}

/**
 * Reads LaTeX math into a [MathNode]. It knows a fixed list of commands and has no macros, files, links or free
 * sizes, so a reply can't define, load or stretch anything. Whatever it doesn't know gives null, and the reader sees
 * the source. Length, depth and the number of parts are bounded.
 */
class MathParser private constructor(private val source: String) {
    private class Unknown : RuntimeException(null, null, false, false)

    private var at = 0
    private var depth = 0
    private var parts = 0

    private fun fail(): Nothing = throw Unknown()

    private fun <T> nested(block: () -> T): T {
        if (++depth > MAX_DEPTH) fail()
        return block().also { depth-- }
    }

    private fun count() {
        if (++parts > MAX_PARTS) fail()
    }

    private fun skipSpace() {
        while (at < source.length && source[at].isWhitespace()) at++
    }

    /** The command name at [at], which must be a backslash; moves past it. A single sign counts as a name. */
    private fun command(): String {
        at++
        if (at >= source.length) fail()
        val start = at
        while (at < source.length && source[at].isAsciiLetter()) at++
        if (at == start) at++
        else if (source.getOrNull(at) == '*' && source.substring(start, at) == "operatorname") at++
        return source.substring(start, at)
    }

    private fun peekCommand(): String? {
        if (source.getOrNull(at) != '\\') return null
        val back = at
        return command().also { at = back }
    }

    /** Items up to (not past) a closing brace, `&`, `\\`, `\right`, `\middle` or `\end`. */
    private fun row(font: MathFont?, untilBracket: Boolean = false): MathNode = nested {
        val items = mutableListOf<MathNode>()
        while (true) {
            skipSpace()
            if (at >= source.length) break
            val c = source[at]
            if (c == '}' || c == '&' || (untilBracket && c == ']')) break
            if (c == '\\') {
                val name = peekCommand()
                if (name in ROW_ENDS) break
                // These change everything after them in the same group.
                val style = STYLES[name]
                val declared = DECLARED_FONTS[name]
                if (style != null || declared != null || name == "color") {
                    command()
                    items += when {
                        style != null -> MathNode.Styled(row(font, untilBracket), style)
                        declared != null -> row(declared, untilBracket)
                        else -> colorArgument().let { MathNode.Colored(row(font, untilBracket), it) }
                    }
                    break
                }
            }
            items += withScripts(font)
        }
        items.singleOrNull() ?: MathNode.Row(items)
    }

    private fun withScripts(font: MathFont?): MathNode {
        count()
        var base = if (source[at] == '^' || source[at] == '_' || source[at] == '\'') MathNode.Row(emptyList()) else atom(font)
        var sub: MathNode? = null
        var sup: MathNode? = null
        var primes = 0
        while (true) {
            skipSpace()
            val next = source.getOrNull(at)
            val name = peekCommand()
            when {
                next == '\'' -> { if (sup != null) fail(); primes++; at++; count() }
                next == '^' -> { if (sup != null) fail(); at++; sup = argument(font) }
                next == '_' -> { if (sub != null) fail(); at++; sub = argument(font) }
                name == "limits" || name == "nolimits" -> {
                    command()
                    base = (base as? MathNode.Operator ?: fail()).copy(limits = name == "limits")
                }
                else -> break
            }
        }
        if (primes > 0) {
            val marks = List(primes) { MathNode.Symbol("′", MathFont.MAIN, MathKind.ORD) }
            sup = MathNode.Row(marks + listOfNotNull(sup))
        }
        if (sub == null && sup == null) return base
        // A brace carries its note on its own side, not as a script.
        val brace = (base as? MathNode.Decorated)?.decoration
        val noted = (brace == MathNode.Decoration.OVER_BRACE && sup != null) ||
            (brace == MathNode.Decoration.UNDER_BRACE && sub != null)
        return if (noted) MathNode.Stack(base, sup, sub, MathKind.ORD) else MathNode.Scripts(base, sub, sup)
    }

    /** One brace group, or one sign or command when there are no braces, as in `\frac12`. */
    private fun argument(font: MathFont?): MathNode {
        skipSpace()
        return when (source.getOrNull(at) ?: fail()) {
            '{' -> group(font)
            '}', '&', '^', '_', '\'' -> fail()
            '\\' -> if (peekCommand() in ROW_ENDS) fail() else nested { atom(font) }
            else -> atom(font)
        }
    }

    private fun group(font: MathFont?): MathNode {
        expect('{')
        val body = row(font)
        expect('}')
        return body
    }

    private fun optional(font: MathFont?): MathNode? {
        skipSpace()
        if (source.getOrNull(at) != '[') return null
        at++
        val body = row(font, untilBracket = true)
        expect(']')
        return body
    }

    private fun expect(c: Char) {
        skipSpace()
        if (source.getOrNull(at) != c) fail()
        at++
    }

    /** The raw text of a brace group, for names, colours and `\text`. */
    private fun raw(): String {
        skipSpace()
        if (source.getOrNull(at) != '{') fail()
        var level = 0
        val start = at + 1
        while (at < source.length) {
            when (source[at]) {
                '\\' -> at++
                '{' -> level++
                '}' -> if (--level == 0) return source.substring(start, at++)
            }
            at++
        }
        fail()
    }

    private fun atom(font: MathFont?): MathNode {
        count()
        val c = source[at]
        if (c == '{') return MathNode.Kinded(group(font), MathKind.ORD)
        if (c == '\\') return known(command(), font)
        at++
        return when {
            c.isAsciiLetter() -> letter(c.toString(), font)
            c in '0'..'9' -> MathNode.Symbol(c.toString(), digitFont(font), MathKind.ORD)
            c == '~' -> MathNode.Space(0.25f)
            c == '-' -> symbol("−", MathKind.BIN)
            c == '*' -> symbol("∗", MathKind.BIN)
            c == '+' -> symbol("+", MathKind.BIN)
            c == '=' || c == '<' || c == '>' || c == ':' -> symbol(c.toString(), MathKind.REL)
            c == '(' || c == '[' -> symbol(c.toString(), MathKind.OPEN)
            c == ')' || c == ']' || c == '!' || c == '?' -> symbol(c.toString(), MathKind.CLOSE)
            c == ',' || c == ';' -> symbol(c.toString(), MathKind.PUNCT)
            c == '|' -> symbol("∣", MathKind.ORD)
            c in "/.\"%@" -> symbol(c.toString(), MathKind.ORD)
            c.code < 0xA0 || Character.getType(c) == Character.FORMAT.toInt() -> fail()
            else -> {
                val pair = c.isHighSurrogate() && source.getOrNull(at)?.isLowSurrogate() == true
                val whole = if (pair) "$c${source[at++]}" else c.toString()
                // Other scripts, such as the Chinese name of a quantity, are words rather than variables.
                BY_SIGN[whole] ?: MathNode.Text(whole, MathFont.MAIN)
            }
        }
    }

    private fun symbol(text: String, kind: MathKind) = MathNode.Symbol(text, MathFont.MAIN, kind)

    private fun letter(text: String, font: MathFont?): MathNode {
        val lower = text[0] in 'a'..'z'
        return MathNode.Symbol(text, when {
            font == MathFont.AMS && lower && text != "k" -> MathFont.MAIN
            (font == MathFont.CALLIGRAPHIC || font == MathFont.SCRIPT) && lower -> MathFont.ITALIC
            else -> font ?: MathFont.ITALIC
        }, MathKind.ORD)
    }

    private fun digitFont(font: MathFont?) = when (font) {
        null, MathFont.ITALIC, MathFont.AMS, MathFont.SCRIPT, MathFont.CALLIGRAPHIC -> MathFont.MAIN
        MathFont.BOLD_ITALIC -> MathFont.BOLD
        else -> font
    }

    private fun known(name: String, font: MathFont?): MathNode {
        SYMBOLS[name]?.let { found ->
            val bold = font == MathFont.BOLD_ITALIC || font == MathFont.BOLD
            return if (bold && found is MathNode.Symbol && found.font == MathFont.ITALIC) found.copy(font = MathFont.BOLD_ITALIC) else found
        }
        SPACES[name]?.let { return MathNode.Space(it) }
        NAMED[name]?.let { return MathNode.Operator(it, named = true, limits = name in NAMED_WITH_LIMITS) }
        FONTS[name]?.let { return MathNode.Kinded(argument(it), MathKind.ORD) }
        TEXT_FONTS[name]?.let { return MathNode.Text(plain(raw()), it) }
        ACCENTS[name]?.let { return MathNode.Accent(argument(font), it) }
        DECORATIONS[name]?.let { return MathNode.Decorated(argument(font), it) }
        ARROWS[name]?.let { head ->
            val under = optional(font)
            return MathNode.LongArrow(head, argument(font), under)
        }
        BIG[name]?.let { (size, kind) -> return MathNode.Delimiter(delimiter(), size, kind) }
        return when (name) {
            "frac" -> fraction(font, null)
            "dfrac", "cfrac" -> fraction(font, MathStyle.DISPLAY)
            "tfrac" -> fraction(font, MathStyle.TEXT)
            "binom" -> binomial(font, null)
            "dbinom" -> binomial(font, MathStyle.DISPLAY)
            "tbinom" -> binomial(font, MathStyle.TEXT)
            "sqrt" -> {
                val index = optional(font)
                MathNode.Root(argument(font), index)
            }
            "left" -> fenced(font)
            "begin" -> environment(font)
            "overset", "stackrel" -> {
                val over = argument(font)
                val base = argument(font)
                MathNode.Stack(base, over, null, if (name == "stackrel") MathKind.REL else kindOf(base))
            }
            "underset" -> {
                val under = argument(font)
                val base = argument(font)
                MathNode.Stack(base, null, under, kindOf(base))
            }
            "substack" -> {
                expect('{')
                val (rows, gaps) = rows(font)
                expect('}')
                MathNode.Grid(rows, listOf(MdAlign.CENTER), gaps, "", "", MathStyle.SCRIPT)
            }
            "operatorname", "operatorname*" -> MathNode.Operator(plain(raw()), named = true, limits = name.endsWith('*'))
            "textcolor" -> {
                val color = colorArgument()
                MathNode.Colored(argument(font), color)
            }
            "bmod" -> MathNode.Kinded(MathNode.Text("mod", MathFont.MAIN), MathKind.BIN)
            "pmod" -> MathNode.Row(listOf(MathNode.Space(0.6f), symbol("(", MathKind.OPEN), MathNode.Text("mod ", MathFont.MAIN),
                argument(font), symbol(")", MathKind.CLOSE)))
            "tag" -> MathNode.Row(listOf(MathNode.Space(2f), MathNode.Text("(" + plain(raw()) + ")", MathFont.MAIN)))
            "label" -> {
                raw()
                MathNode.Row(emptyList())
            }
            "nonumber", "notag", in TEXT_SIZES -> MathNode.Row(emptyList())
            "not" -> {
                skipSpace()
                if (at >= source.length) fail()
                (nested { atom(font) } as? MathNode.Symbol ?: fail()).copy(struck = true)
            }
            "smash" -> argument(font)
            "mathop" -> MathNode.Kinded(argument(font), MathKind.OP)
            "mathrel" -> MathNode.Kinded(argument(font), MathKind.REL)
            "mathbin" -> MathNode.Kinded(argument(font), MathKind.BIN)
            else -> fail()
        }
    }

    private fun kindOf(node: MathNode): MathKind = when (node) {
        is MathNode.Symbol -> node.kind
        is MathNode.Operator -> MathKind.OP
        else -> MathKind.ORD
    }

    private fun fraction(font: MathFont?, style: MathStyle?): MathNode {
        val top = argument(font)
        return MathNode.Fraction(top, argument(font), style = style)
    }

    private fun binomial(font: MathFont?, style: MathStyle?): MathNode {
        val top = argument(font)
        return MathNode.Fraction(top, argument(font), line = false, style = style, open = "(", close = ")")
    }

    /** One of the signs that may grow. `.` is an empty side. */
    private fun delimiter(): String {
        skipSpace()
        val c = source.getOrNull(at) ?: fail()
        if (c != '\\') {
            at++
            return when (c) {
                '.' -> ""
                '(', ')', '[', ']', '/', '|' -> c.toString()
                '<', '⟨' -> "⟨"
                '>', '⟩' -> "⟩"
                else -> fail()
            }
        }
        return when (val name = command()) {
            "{", "lbrace" -> "{"
            "}", "rbrace" -> "}"
            "|", "Vert", "lVert", "rVert" -> "‖"
            "vert", "lvert", "rvert" -> "|"
            "langle", "rangle", "lfloor", "rfloor", "lceil", "rceil", "lbrack", "rbrack", "backslash" ->
                (SYMBOLS.getValue(name) as MathNode.Symbol).text
            else -> fail()
        }
    }

    private fun fenced(font: MathFont?): MathNode = nested {
        val open = delimiter()
        val inside = mutableListOf(row(font))
        val middles = mutableListOf<String>()
        while (peekCommand() == "middle") {
            command()
            middles += delimiter()
            inside += row(font)
        }
        if (peekCommand() != "right") fail()
        command()
        MathNode.Fenced(open, inside, middles, delimiter())
    }

    /** Rows split by `\\` and cells split by `&`, up to a closing brace or `\end`. [onRowStart] sees each new row. */
    private fun rows(font: MathFont?, onRowStart: (Int) -> Unit = {}): Pair<List<List<MathNode>>, List<Float>> {
        val rows = mutableListOf<List<MathNode>>()
        val gaps = mutableListOf<Float>()
        var cells = mutableListOf<MathNode>()
        onRowStart(0)
        while (true) {
            count()
            cells += row(font)
            val name = peekCommand()
            when {
                source.getOrNull(at) == '&' -> {
                    at++
                    if (cells.size >= MAX_COLUMNS) fail()
                }
                name == "\\" || name == "cr" -> {
                    command()
                    gaps += rowGap()
                    rows += cells
                    cells = mutableListOf()
                    onRowStart(rows.size)
                }
                else -> break
            }
        }
        // A `\\` after the last row doesn't start another one.
        val empty = (cells.singleOrNull() as? MathNode.Row)?.items?.isEmpty() == true
        if (!empty || rows.isEmpty()) rows += cells
        return rows to gaps
    }

    /** `\\[4pt]`: extra room under a row, at most a little over one line. */
    private fun rowGap(): Float {
        val match = ROW_GAP.matchAt(source, at) ?: return 0f
        at = match.range.last + 1
        val amount = match.groupValues[1].toFloatOrNull() ?: return 0f
        return (if (match.groupValues[2] == "em") amount else amount / 10f).coerceIn(0f, 1.2f)
    }

    private fun environment(font: MathFont?): MathNode = nested {
        val name = raw()
        val kind = name.removeSuffix("*")
        var align = emptyList<MdAlign>()
        val bars = mutableSetOf<Int>()
        if (kind == "array") {
            optional(null)
            val columns = mutableListOf<MdAlign>()
            for (c in raw()) when (c) {
                'l' -> columns += MdAlign.START
                'c' -> columns += MdAlign.CENTER
                'r' -> columns += MdAlign.END
                '|' -> bars += columns.size
                ' ' -> Unit
                else -> fail()
            }
            if (columns.isEmpty() || columns.size > MAX_COLUMNS) fail()
            align = columns
        }
        val ruled = mutableSetOf<Int>()
        val (rows, gaps) = rows(font) { index ->
            skipSpace()
            while (peekCommand() == "hline") {
                command()
                ruled += index
                skipSpace()
            }
        }
        if (peekCommand() != "end") fail()
        command()
        if (raw() != name) fail()
        fun grid(open: String, close: String, columns: List<MdAlign>, style: MathStyle, loose: Boolean = false) =
            MathNode.Grid(rows, columns, gaps, open, close, style, bars, ruled, loose)
        val centered = listOf(MdAlign.CENTER)
        val start = listOf(MdAlign.START)
        when (kind) {
            "matrix" -> grid("", "", centered, MathStyle.TEXT)
            "pmatrix" -> grid("(", ")", centered, MathStyle.TEXT)
            "bmatrix" -> grid("[", "]", centered, MathStyle.TEXT)
            "Bmatrix" -> grid("{", "}", centered, MathStyle.TEXT)
            "vmatrix" -> grid("|", "|", centered, MathStyle.TEXT)
            "Vmatrix" -> grid("‖", "‖", centered, MathStyle.TEXT)
            "smallmatrix" -> grid("", "", centered, MathStyle.SCRIPT)
            "array" -> grid("", "", align, MathStyle.TEXT)
            "cases" -> grid("{", "", start, MathStyle.TEXT)
            "dcases" -> grid("{", "", start, MathStyle.DISPLAY)
            "rcases" -> grid("", "}", start, MathStyle.TEXT)
            "align", "aligned", "split", "eqnarray", "flalign" -> grid("", "", PAIRED, MathStyle.DISPLAY, loose = true)
            "gather", "gathered", "equation", "displaymath", "math" -> grid("", "", centered, MathStyle.DISPLAY, loose = true)
            else -> fail()
        }
    }

    private fun colorArgument(): Int {
        val name = raw().trim()
        COLORS[name.lowercase()]?.let { return it }
        val hex = name.removePrefix("#")
        if (hex.length != 6 || !hex.all { it in "0123456789abcdefABCDEF" }) fail()
        return (0xFF000000 or hex.toLong(16)).toInt()
    }

    /** Text inside `\text{…}`: escapes read as their sign; another command inside is more than this reader knows. */
    private fun plain(raw: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\\' -> {
                    val next = raw.getOrNull(i + 1) ?: fail()
                    if (next !in "%$#&_{} ,") fail()
                    out.append(if (next == ',') ' ' else next)
                    i++
                }
                c == '$' || c == '{' || c == '}' -> fail()
                c == '~' || c.isWhitespace() -> out.append(' ')
                c.isISOControl() -> fail()
                else -> out.append(c)
            }
            i++
        }
        return out.toString()
    }

    private fun whole(): MathNode {
        val (rows, gaps) = rows(null)
        skipSpace()
        if (at < source.length) fail()
        if (rows.size == 1 && rows[0].size == 1) return rows[0][0]
        // `a \\ b` with no environment around it is common in replies; the lines go under each other.
        val columns = if (rows.any { it.size > 1 }) PAIRED else listOf(MdAlign.CENTER)
        return MathNode.Grid(rows, columns, gaps, "", "", MathStyle.DISPLAY, loose = true)
    }

    companion object {
        const val MAX_DEPTH = 40
        const val MAX_PARTS = 1_500
        private const val MAX_COLUMNS = 16

        /** Columns pair up as the right and left side of the sign they line up on. */
        private val PAIRED = listOf(MdAlign.END, MdAlign.START)

        /** The formula, or null when it is too long, too deep, not finished or uses something this reader doesn't know. */
        fun parse(latex: String): MathNode? {
            if (latex.isBlank() || latex.length > MathText.MAX_SOURCE_CHARS) return null
            return try {
                MathParser(latex).whole()
            } catch (_: Unknown) {
                null
            }
        }

        private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

        private val ROW_GAP = Regex("""\s*\[\s*(\d{0,3}(?:\.\d{1,3})?)\s*(pt|em|ex|mm|cm|px)\s*]""")
        /** Formulas are set at the size of the text around them, so these change nothing. */
        private val TEXT_SIZES = setOf("tiny", "small", "normalsize", "large", "Large", "LARGE", "huge", "Huge")
        private val ROW_ENDS = setOf("\\", "cr", "right", "middle", "end")
        private val STYLES = mapOf("displaystyle" to MathStyle.DISPLAY, "textstyle" to MathStyle.TEXT,
            "scriptstyle" to MathStyle.SCRIPT, "scriptscriptstyle" to MathStyle.SCRIPT_SCRIPT)
        private val DECLARED_FONTS = mapOf("rm" to MathFont.MAIN, "bf" to MathFont.BOLD, "it" to MathFont.MAIN_ITALIC,
            "sf" to MathFont.SANS, "tt" to MathFont.MONO)
        private val FONTS = mapOf("mathrm" to MathFont.MAIN, "mathbf" to MathFont.BOLD, "mathit" to MathFont.MAIN_ITALIC,
            "mathnormal" to MathFont.ITALIC, "boldsymbol" to MathFont.BOLD_ITALIC, "bm" to MathFont.BOLD_ITALIC,
            "mathbb" to MathFont.AMS, "mathcal" to MathFont.CALLIGRAPHIC, "mathfrak" to MathFont.FRAKTUR,
            "mathscr" to MathFont.SCRIPT, "mathsf" to MathFont.SANS, "mathtt" to MathFont.MONO)
        private val TEXT_FONTS = mapOf("text" to MathFont.MAIN, "textrm" to MathFont.MAIN, "textnormal" to MathFont.MAIN,
            "mbox" to MathFont.MAIN, "textbf" to MathFont.BOLD, "textit" to MathFont.MAIN_ITALIC, "emph" to MathFont.MAIN_ITALIC,
            "textsf" to MathFont.SANS, "texttt" to MathFont.MONO)
        private val SPACES = mapOf("," to 0.1667f, "thinspace" to 0.1667f, ":" to 0.2222f, ">" to 0.2222f, "medspace" to 0.2222f,
            ";" to 0.2778f, "thickspace" to 0.2778f, "!" to -0.1667f, "negthinspace" to -0.1667f, " " to 0.25f,
            "enspace" to 0.5f, "quad" to 1f, "qquad" to 2f)
        private val NAMED = listOf("sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh",
            "coth", "log", "ln", "lg", "exp", "arg", "deg", "dim", "hom", "ker", "lim", "max", "min", "sup", "inf", "det", "gcd", "Pr")
            .associateWith { it } + mapOf("limsup" to "lim sup", "liminf" to "lim inf", "argmax" to "arg max", "argmin" to "arg min")
        private val NAMED_WITH_LIMITS =
            setOf("lim", "max", "min", "sup", "inf", "det", "gcd", "Pr", "limsup", "liminf", "argmax", "argmin")
        private val ACCENTS = mapOf("hat" to "^", "tilde" to "~", "bar" to "ˉ", "vec" to "\u2192", "dot" to "˙", "ddot" to "¨",
            "check" to "ˇ", "breve" to "˘", "acute" to "ˊ", "grave" to "ˋ", "mathring" to "˚")
        private val DECORATIONS = mapOf(
            "overline" to MathNode.Decoration.OVERLINE, "underline" to MathNode.Decoration.UNDERLINE,
            "overrightarrow" to MathNode.Decoration.OVER_RIGHT_ARROW, "overleftarrow" to MathNode.Decoration.OVER_LEFT_ARROW,
            "overleftrightarrow" to MathNode.Decoration.OVER_BOTH_ARROW, "overbrace" to MathNode.Decoration.OVER_BRACE,
            "underbrace" to MathNode.Decoration.UNDER_BRACE, "widehat" to MathNode.Decoration.WIDE_HAT,
            "widetilde" to MathNode.Decoration.WIDE_TILDE, "boxed" to MathNode.Decoration.BOX, "fbox" to MathNode.Decoration.BOX,
            "cancel" to MathNode.Decoration.STRIKE_UP, "bcancel" to MathNode.Decoration.STRIKE_DOWN,
            "xcancel" to MathNode.Decoration.STRIKE_BOTH, "phantom" to MathNode.Decoration.HIDDEN,
            "hphantom" to MathNode.Decoration.HIDDEN_WIDTH, "vphantom" to MathNode.Decoration.HIDDEN_HEIGHT)
        private val ARROWS = mapOf("xrightarrow" to MathNode.ArrowHead.RIGHT, "xleftarrow" to MathNode.ArrowHead.LEFT,
            "xleftrightarrow" to MathNode.ArrowHead.BOTH, "xRightarrow" to MathNode.ArrowHead.RIGHT_DOUBLE,
            "xLeftarrow" to MathNode.ArrowHead.LEFT_DOUBLE, "xLeftrightarrow" to MathNode.ArrowHead.BOTH_DOUBLE,
            "xmapsto" to MathNode.ArrowHead.MAPS_TO, "xlongequal" to MathNode.ArrowHead.NONE_DOUBLE)
        private val BIG = buildMap {
            listOf("big", "Big", "bigg", "Bigg").forEachIndexed { size, name ->
                put(name, size + 1 to MathKind.ORD)
                put(name + "l", size + 1 to MathKind.OPEN)
                put(name + "r", size + 1 to MathKind.CLOSE)
                put(name + "m", size + 1 to MathKind.REL)
            }
        }
        private val COLORS = mapOf("black" to 0xFF000000, "white" to 0xFFFFFFFF, "red" to 0xFFD64545, "blue" to 0xFF3B7DD8,
            "green" to 0xFF2E9E5B, "orange" to 0xFFD9822B, "purple" to 0xFF9159C1, "violet" to 0xFF9159C1, "brown" to 0xFF9A6B3F,
            "gray" to 0xFF8A8D94, "grey" to 0xFF8A8D94, "pink" to 0xFFD9689B, "teal" to 0xFF1F9A8E, "cyan" to 0xFF2BA3B8,
            "magenta" to 0xFFC24AA8, "yellow" to 0xFFC9A227).mapValues { it.value.toInt() }

        private const val ORDINARY =
            "infty ∞ partial ∂ nabla ∇ hbar ℏ ell ℓ Re ℜ Im ℑ aleph ℵ wp ℘ emptyset ∅ varnothing ∅ forall ∀ exists ∃ nexists ∄ " +
                "neg ¬ lnot ¬ top ⊤ bot ⊥ angle ∠ measuredangle ∡ triangle △ square □ blacksquare ■ Box □ Diamond ◊ " +
                "diamondsuit ♢ heartsuit ♡ clubsuit ♣ spadesuit ♠ flat ♭ natural ♮ sharp ♯ degree ° prime ′ checkmark ✓ " +
                "bigstar ★ dag † ddag ‡ pounds £ imath ı jmath ȷ complement ∁ mho ℧ surd √ S § P ¶ yen ¥ " +
                "Gamma Γ Delta Δ Theta Θ Lambda Λ Xi Ξ Pi Π Sigma Σ Upsilon Υ Phi Φ Psi Ψ Omega Ω vert ∣ Vert ∥ | ∥ " +
                "backslash \\ { { } } % % $ $ # # & & _ _"
        private const val GREEK =
            "alpha α beta β gamma γ delta δ epsilon ϵ varepsilon ε zeta ζ eta η theta θ vartheta ϑ iota ι kappa κ lambda λ mu μ " +
                "nu ν xi ξ omicron ο pi π varpi ϖ rho ρ varrho ϱ sigma σ varsigma ς tau τ upsilon υ phi ϕ varphi φ chi χ psi ψ omega ω"
        private const val INNER = "ldots … dots … dotsc … cdots ⋯ dotsb ⋯ dotsm ⋯ vdots ⋮ ddots ⋱"
        private const val BINARY =
            "pm ± mp ∓ times × div ÷ cdot ⋅ ast ∗ star ⋆ circ ∘ bullet ∙ cap ∩ cup ∪ uplus ⊎ sqcap ⊓ sqcup ⊔ vee ∨ lor ∨ wedge ∧ " +
                "land ∧ setminus ∖ smallsetminus ∖ oplus ⊕ ominus ⊖ otimes ⊗ oslash ⊘ odot ⊙ dagger † ddagger ‡ amalg ⨿ wr ≀ " +
                "diamond ⋄ bigcirc ◯ bigtriangleup △ bigtriangledown ▽ triangleleft ◃ triangleright ▹ boxplus ⊞ boxtimes ⊠ " +
                "ltimes ⋉ rtimes ⋊"
        private const val RELATION =
            "leq ≤ le ≤ geq ≥ ge ≥ leqslant ⩽ geqslant ⩾ ll ≪ gg ≫ equiv ≡ sim ∼ simeq ≃ approx ≈ cong ≅ asymp ≍ propto ∝ " +
                "varpropto ∝ in ∈ ni ∋ subset ⊂ supset ⊃ subseteq ⊆ supseteq ⊇ subsetneq ⊊ supsetneq ⊋ nsubseteq ⊈ sqsubseteq ⊑ " +
                "sqsupseteq ⊒ prec ≺ succ ≻ preceq ⪯ succeq ⪰ mid ∣ nmid ∤ parallel ∥ nparallel ∦ perp ⊥ vdash ⊢ dashv ⊣ models ⊨ " +
                "vDash ⊨ doteq ≐ triangleq ≜ therefore ∴ because ∵ lesssim ≲ gtrsim ≳ approxeq ≊ bowtie ⋈ smile ⌣ frown ⌢ to \u2192 " +
                "rightarrow \u2192 leftarrow ← gets ← leftrightarrow ↔ Rightarrow ⇒ Leftarrow ⇐ Leftrightarrow ⇔ uparrow ↑ downarrow ↓ " +
                "updownarrow ↕ Uparrow ⇑ Downarrow ⇓ mapsto ↦ longrightarrow ⟶ longleftarrow ⟵ longleftrightarrow ⟷ " +
                "Longrightarrow ⟹ Longleftarrow ⟸ Longleftrightarrow ⟺ implies ⟹ impliedby ⟸ iff ⟺ longmapsto ⟼ " +
                "hookrightarrow ↪ hookleftarrow ↩ nearrow ↗ searrow ↘ swarrow ↙ nwarrow ↖ rightharpoonup ⇀ rightharpoondown ⇁ " +
                "leftharpoonup ↼ leftharpoondown ↽ rightleftharpoons ⇌ leftrightarrows ⇆ rightleftarrows ⇄ rightrightarrows ⇉ " +
                "nRightarrow ⇏ nrightarrow ↛ leadsto ⇝ twoheadrightarrow ↠ lt < gt > colon :"
        private const val OPENING = "langle ⟨ lfloor ⌊ lceil ⌈ lbrace { lbrack [ lvert ∣ lVert ∥ lparen ("
        private const val CLOSING = "rangle ⟩ rfloor ⌋ rceil ⌉ rbrace } rbrack ] rvert ∣ rVert ∥ rparen )"
        private const val LARGE =
            "sum ∑ prod ∏ coprod ∐ bigcup ⋃ bigcap ⋂ bigvee ⋁ bigwedge ⋀ bigoplus ⨁ bigotimes ⨂ bigodot ⨀ biguplus ⨄ " +
                "bigsqcup ⨆ int ∫ oint ∮ iint ∬ iiint ∭"

        /** Signs that only the font of extra symbols has. */
        private const val AMS_SIGNS = "∄∡□■◊✓★∁℧¥⊞⊠⋉⋊⩽⩾⊊⊋⊈∤∦≜∴∵≲≳≊⇆⇄⇉⇏↛⇝↠"

        private fun pairs(list: String) = list.split(' ').chunked(2) { (name, sign) -> name to sign }

        private val SYMBOLS: Map<String, MathNode> = buildMap {
            fun add(list: String, kind: MathKind, font: MathFont = MathFont.MAIN) {
                for ((name, sign) in pairs(list)) put(name, MathNode.Symbol(sign, if (sign in AMS_SIGNS) MathFont.AMS else font, kind))
            }
            add(ORDINARY, MathKind.ORD)
            add(GREEK, MathKind.ORD, MathFont.ITALIC)
            add(INNER, MathKind.INNER)
            add(BINARY, MathKind.BIN)
            add(RELATION, MathKind.REL)
            add(OPENING, MathKind.OPEN)
            add(CLOSING, MathKind.CLOSE)
            for ((name, sign) in pairs(LARGE)) put(name, MathNode.Operator(sign, named = false, limits = !name.endsWith("int")))
            for (name in listOf("neq", "ne")) put(name, MathNode.Symbol("=", MathFont.MAIN, MathKind.REL, struck = true))
            for ((name, sign) in listOf("ncong" to "≅", "nsim" to "∼", "nleq" to "≤", "ngeq" to "≥", "nsubset" to "⊂")) {
                put(name, MathNode.Symbol(sign, MathFont.MAIN, MathKind.REL, struck = true))
            }
            put("notin", MathNode.Symbol("∈", MathFont.MAIN, MathKind.REL, struck = true))
        }

        /** The same signs written as Unicode, such as × or ≤ or π. */
        private val BY_SIGN: Map<String, MathNode> = buildMap {
            for (node in SYMBOLS.values) {
                val sign = when (node) {
                    is MathNode.Symbol -> node.text.takeIf { !node.struck && it[0].code >= 0x80 }
                    is MathNode.Operator -> node.text
                    else -> null
                }
                if (sign != null) putIfAbsent(sign, node)
            }
            put("≠", SYMBOLS.getValue("ne"))
            put("∉", SYMBOLS.getValue("notin"))
            put("−", MathNode.Symbol("−", MathFont.MAIN, MathKind.BIN))
            put("\u00B7", SYMBOLS.getValue("cdot"))
        }
    }
}
