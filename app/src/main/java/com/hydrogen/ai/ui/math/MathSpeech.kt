package com.hydrogen.ai.ui.math

import com.hydrogen.ai.model.MathNode
import com.hydrogen.ai.model.MathParser

/**
 * A formula in words, for reading aloud and for screen readers: `\frac{a}{b}` becomes "a over b". Null when the formula
 * can't be read, so the caller keeps its source. Groups that matter are named ("end fraction"), since a listener can't
 * see where they stop.
 */
internal fun mathSpeech(latex: String, chinese: Boolean): String? {
    val node = MathParser.parse(latex) ?: return null
    val words = MathSpeech(if (chinese) CHINESE else ENGLISH).apply { say(node) }.words
    return words.joinToString(" ").replace(SPACES, " ").trim().ifEmpty { null }
}

private val SPACES = Regex("\\s+")

private class MathWords(
    val over: String, val endFraction: String, val fraction: String, val root: String, val nthRoot: String, val endRoot: String,
    val squared: String, val cubed: String, val power: String, val endPower: String, val sub: String, val from: String, val to: String,
    val choose: String, val not: String, val signs: Map<String, String>
)

private val ENGLISH = MathWords(
    over = "over", endFraction = "end fraction", fraction = "fraction", root = "square root of", nthRoot = "root of", endRoot = "end root",
    squared = "squared", cubed = "cubed", power = "to the power of", endPower = "end power", sub = "sub", from = "from", to = "to",
    choose = "choose", not = "not",
    signs = mapOf(
        "=" to "equals", "+" to "plus", "−" to "minus", "-" to "minus", "±" to "plus or minus", "∓" to "minus or plus", "×" to "times",
        "⋅" to "times", "∗" to "times", "÷" to "divided by", "/" to "divided by", "<" to "is less than", ">" to "is greater than",
        "≤" to "is at most", "⩽" to "is at most", "≥" to "is at least", "⩾" to "is at least", "≈" to "is about", "≡" to "is equivalent to",
        "∼" to "is similar to", "∝" to "is proportional to", "∈" to "in", "⊂" to "is a subset of", "⊆" to "is a subset of",
        "∪" to "union", "∩" to "intersection", "∖" to "without", "∧" to "and", "∨" to "or", "¬" to "not", "∀" to "for all",
        "∃" to "there exists", "∅" to "the empty set", "∞" to "infinity", "∂" to "partial", "∇" to "nabla", "°" to "degrees", "%" to "percent",
        "′" to "prime", "!" to "factorial", "∣" to "given", "|" to "bar", "∥" to "parallel to", "⊥" to "perpendicular to",
        "\u2192" to "to", "⟶" to "to", "↦" to "maps to", "⇒" to "implies", "⟹" to "implies", "⇔" to "if and only if", "⟺" to "if and only if",
        "∴" to "therefore", "∵" to "because", "…" to "and so on", "⋯" to "and so on", "∑" to "the sum", "∏" to "the product",
        "∫" to "the integral", "∬" to "the double integral", "∭" to "the triple integral", "∮" to "the contour integral",
        "lim" to "the limit", "ln" to "natural log", "sin" to "sine", "cos" to "cosine", "tan" to "tangent"
    )
)

private val CHINESE = MathWords(
    over = "除以", endFraction = "分式结束", fraction = "分式", root = "根号", nthRoot = "次根号", endRoot = "根号结束",
    squared = "的平方", cubed = "的立方", power = "的次方", endPower = "次方结束", sub = "下标", from = "从", to = "到",
    choose = "选", not = "不",
    signs = mapOf(
        "=" to "等于", "+" to "加", "−" to "减", "-" to "减", "±" to "正负", "∓" to "负正", "×" to "乘以", "⋅" to "乘以", "∗" to "乘以",
        "÷" to "除以", "/" to "除以", "<" to "小于", ">" to "大于", "≤" to "小于等于", "⩽" to "小于等于", "≥" to "大于等于", "⩾" to "大于等于",
        "≈" to "约等于", "≡" to "恒等于", "∼" to "相似于", "∝" to "正比于", "∈" to "属于", "⊂" to "真包含于", "⊆" to "包含于",
        "∪" to "并", "∩" to "交", "∖" to "减去集合", "∧" to "且", "∨" to "或", "¬" to "非", "∀" to "对任意", "∃" to "存在", "∅" to "空集",
        "∞" to "无穷", "∂" to "偏", "∇" to "梯度", "°" to "度", "%" to "百分号", "′" to "撇", "!" to "的阶乘", "∣" to "竖线", "|" to "竖线",
        "∥" to "平行于", "⊥" to "垂直于", "\u2192" to "趋向", "⟶" to "趋向", "↦" to "映射到", "⇒" to "推出", "⟹" to "推出",
        "⇔" to "当且仅当", "⟺" to "当且仅当", "∴" to "所以", "∵" to "因为", "…" to "等等", "⋯" to "等等", "∑" to "求和", "∏" to "求积",
        "∫" to "积分", "∬" to "二重积分", "∭" to "三重积分", "∮" to "曲线积分", "lim" to "极限", "ln" to "自然对数",
        "sin" to "正弦", "cos" to "余弦", "tan" to "正切"
    )
)

private class MathSpeech(private val copy: MathWords) {
    val words = mutableListOf<String>()

    private fun sign(text: String) = copy.signs[text] ?: text

    private fun simple(node: MathNode): Boolean = when (node) {
        is MathNode.Symbol, is MathNode.Text -> true
        // A number such as 12 is several signs, and is still one word.
        is MathNode.Row -> node.items.size == 1 && simple(node.items[0]) || number(node) != null
        is MathNode.Styled -> simple(node.body)
        is MathNode.Colored -> simple(node.body)
        is MathNode.Kinded -> simple(node.body)
        else -> false
    }

    private fun number(node: MathNode): String? = (node as? MathNode.Row)?.items
        ?.map { (it as? MathNode.Symbol)?.text?.takeIf { text -> text.all { c -> c.isDigit() || c == '.' } } ?: return null }
        ?.joinToString("")?.takeIf { text -> text.any(Char::isDigit) }

    private fun row(items: List<MathNode>) {
        var digits = ""
        for (item in items) {
            val symbol = item as? MathNode.Symbol
            if (symbol != null && !symbol.struck && symbol.text.all { it.isDigit() || it == '.' }) {
                digits += symbol.text
                continue
            }
            // The last digit carries the script: 12² is "12 squared", not "1 2 squared".
            val base = (item as? MathNode.Scripts)?.base as? MathNode.Symbol
            if (digits.isNotEmpty() && base != null && base.text.all(Char::isDigit)) {
                say(item.copy(base = base.copy(text = digits + base.text)))
                digits = ""
                continue
            }
            if (digits.isNotEmpty()) words += digits
            digits = ""
            say(item)
        }
        if (digits.isNotEmpty()) words += digits
    }

    private fun scripts(node: MathNode.Scripts) {
        val large = node.base as? MathNode.Operator
        say(node.base)
        if (large != null && (!large.named || large.limits)) {
            node.sub?.let { words += copy.from; say(it) }
            node.sup?.let { words += copy.to; say(it) }
            return
        }
        node.sub?.let { words += copy.sub; say(it) }
        val sup = node.sup ?: return
        val one = (sup as? MathNode.Row)?.items?.singleOrNull() ?: sup
        val mark = (one as? MathNode.Symbol)?.text
        when {
            mark == "2" -> words += copy.squared
            mark == "3" -> words += copy.cubed
            mark == "′" || mark == "∘" || mark == "°" -> words += sign(if (mark == "∘") "°" else mark)
            sup is MathNode.Row && sup.items.all { (it as? MathNode.Symbol)?.text == "′" } -> repeat(sup.items.size) { words += sign("′") }
            else -> {
                words += copy.power
                say(sup)
                if (!simple(sup)) words += copy.endPower
            }
        }
    }

    fun say(node: MathNode) {
        when (node) {
            is MathNode.Symbol -> {
                if (node.struck) words += copy.not
                words += sign(node.text)
            }
            is MathNode.Operator -> words += sign(node.text)
            is MathNode.Text -> words += node.text
            is MathNode.Row -> row(node.items)
            is MathNode.Scripts -> scripts(node)
            is MathNode.Fraction -> {
                val plain = simple(node.top) && simple(node.bottom)
                if (!node.line) { say(node.top); words += copy.choose; say(node.bottom) } else {
                    if (!plain) words += copy.fraction
                    say(node.top)
                    words += copy.over
                    say(node.bottom)
                    if (!plain) words += copy.endFraction
                }
            }
            is MathNode.Root -> {
                if (node.index == null) words += copy.root else { say(node.index); words += copy.nthRoot }
                say(node.body)
                if (!simple(node.body)) words += copy.endRoot
            }
            is MathNode.Fenced -> {
                fence(node.open)
                node.parts.forEachIndexed { index, part ->
                    if (index > 0) fence(node.middles[index - 1])
                    say(part)
                }
                fence(node.close)
            }
            is MathNode.Delimiter -> fence(node.text)
            is MathNode.Accent -> say(node.body)
            is MathNode.Decorated -> if (node.decoration !in HIDDEN) say(node.body)
            is MathNode.Stack -> {
                say(node.base)
                node.under?.let(::say)
                node.over?.let(::say)
            }
            is MathNode.LongArrow -> {
                words += sign("\u2192")
                node.over?.let(::say)
                node.under?.let(::say)
            }
            is MathNode.Grid -> node.rows.forEach { cells ->
                cells.forEach(::say)
                // A comma makes the voice pause between rows.
                if (words.isNotEmpty()) words[words.lastIndex] = words.last() + ","
            }
            is MathNode.Styled -> say(node.body)
            is MathNode.Colored -> say(node.body)
            is MathNode.Kinded -> say(node.body)
            is MathNode.Space -> Unit
        }
    }

    private fun fence(text: String) { if (text.isNotEmpty() && text != ".") words += text }

    private companion object {
        val HIDDEN = setOf(MathNode.Decoration.HIDDEN, MathNode.Decoration.HIDDEN_WIDTH, MathNode.Decoration.HIDDEN_HEIGHT)
    }
}
