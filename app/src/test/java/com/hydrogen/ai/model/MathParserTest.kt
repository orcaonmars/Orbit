package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathParserTest {
    private fun reads(vararg formulas: String) = formulas.forEach { assertNotNull(it, MathParser.parse(it)) }
    private fun refuses(vararg formulas: String) = formulas.forEach { assertNull(it, MathParser.parse(it)) }

    @Test fun readsWhatRepliesUse() = reads(
        "x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}", "\\int_0^\\infty e^{-x^2}\\,dx = \\frac{\\sqrt{\\pi}}{2}",
        "\\begin{aligned} a &= b + c \\\\[4pt] d &= e \\end{aligned}", "f(x)=\\begin{cases} x, & x \\ge 0 \\\\ -x, & x < 0 \\end{cases}",
        "\\begin{pmatrix} 1 & 2 \\\\ 3 & 4 \\end{pmatrix}", "\\begin{array}{c|c} a & b \\\\ \\hline c & d \\end{array}",
        "\\mathbb{R} \\subseteq \\mathcal{L}", "\\operatorname*{arg\\,max}_x f", "\\text{速度} = \\frac{距离}{时间}",
        "\\lim_{x \\to 0} \\frac{\\sin x}{x} = 1", "\\sqrt[3]{27}", "\\left( \\frac{a}{b} \\middle| c \\right.", "\\hat{x} \\vec{v}",
        "\\underbrace{a+b}_{n}", "A \\xrightarrow[b]{a} B", "\\binom{n}{k}", "50\\% × 3 ≤ π", "x'' \\not= y", "a \\\\ b", "90^\\circ",
        "\\textcolor{red}{x} \\color{#00aaff} y", "\\boxed{x = 5}", "\\bigl( x \\bigr)", "\\large x"
    )

    @Test fun anythingElseIsLeftAsItsSource() = refuses(
        "", " ", "\\frac{a}{", "}", "{", "a & ^", "x^x^x", "x_1_2", "\\left( x", "\\right)", "\\begin{matrix} a", "\\begin{a} b \\end{c}",
        "\\unknown x", "\\ce{H2O}", "\\frac", "x^", "\\", "\\sqrt[3", "a $ b", "\\text{a \\input b}", "\u0000", "a\u202Eb"
    )

    /** Commands that would define something, load something, or take any size are simply not in the list. */
    @Test fun nothingCanDefineLoadOrStretch() = refuses(
        "\\def\\a{\\a\\a}\\a", "\\newcommand{\\x}{y}", "\\let\\a\\b", "\\input{/etc/hosts}", "\\include{x}", "\\includegraphics{http://a.example/x.png}",
        "\\href{https://a.example}{x}", "\\url{https://a.example}", "\\html{<img>}", "\\htmlClass{a}{b}", "\\rule{9999em}{9999em}",
        "\\hspace{9999em}", "\\kern9999em", "\\raisebox{99em}{x}", "\\scalebox{99}{x}", "\\char\"41", "\\csname a\\endcsname", "\\write18{ls}"
    )

    @Test fun deepAndLongFormulasStop() {
        reads("{".repeat(30) + "x" + "}".repeat(30))
        refuses("{".repeat(900) + "x" + "}".repeat(900), "\\sqrt".repeat(300) + "x", "\\not".repeat(300) + "=", "x^{".repeat(300) + "1" + "}".repeat(300),
            "\\left(".repeat(200) + "\\right)".repeat(200), "x".repeat(MathText.MAX_SOURCE_CHARS + 1), "x".repeat(MathParser.MAX_PARTS + 1),
            "\\begin{matrix}" + "a&".repeat(40) + "\\end{matrix}")
    }

    @Test(timeout = 5_000) fun noInputThrowsOrHangs() {
        val parts = listOf("\\frac", "{", "}", "x", "^", "_", "\\\\", "&", "\\left", "(", "\\right", ")", "\\begin{matrix}", "\\end{matrix}",
            "\\sqrt", "[", "]", "\\text{a}", "'", "\\limits", "\\sum", " ", "\\not", "\\", "\uD83D", "é", "\\hline", "\\big", "|", "\\color{red}")
        val random = java.util.Random(7)
        repeat(20_000) { MathParser.parse(List(1 + random.nextInt(14)) { parts[random.nextInt(parts.size)] }.joinToString("")) }
    }

    @Test fun rowGapsAreSmall() {
        val grid = MathParser.parse("\\begin{matrix} a \\\\[999em] b \\end{matrix}") as MathNode.Grid
        assertEquals(listOf(1.2f), grid.gaps)
        assertTrue(grid.rows.size == 2)
    }
}
