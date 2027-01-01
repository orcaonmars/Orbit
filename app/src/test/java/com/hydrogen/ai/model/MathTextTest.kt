package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathTextTest {
    private fun spans(text: String) = (MarkdownParser.parse(text).single() as MdBlock.Paragraph).spans
    private fun formulas(text: String) = spans(text).mapNotNull { it.math }

    @Test fun moneyAndShellNamesStayText() {
        for (text in listOf(
            "It costs $5 and $10.", "$5 to $10, or 20$ in total", "Between $1,000 and $2,000 a month", "US$5 and A$7",
            "Set \$HOME and \$PATH first", "Pay \$5/month, or \$50/year", "a\$b\$c", "\$ x \$", "One \$ only", "\$\$\$",
            "We paid $20 for food and $30 for gas, so $50", "\\\$5 is not \\\$6", "Tickets are $12-$15", "\$5 = 4€ and \$6 = 5€"
        )) {
            assertEquals(text, emptyList<String>(), formulas(text))
            assertEquals(text.replace("\\\$", "\$"), spans(text).joinToString("") { it.text })
        }
    }

    @Test fun inlineFormulasAreFoundInAllFourWays() {
        assertEquals(listOf("x^2"), formulas("So \$x^2\$ grows"))
        assertEquals(listOf("x"), formulas("where \$x\$ is"))
        assertEquals(listOf("\\frac{1}{2}"), formulas("Half is \\(\\frac{1}{2}\\)."))
        assertEquals(listOf("a+b", "c"), formulas("(\$a+b\$, \$c\$)"))
        assertEquals(listOf("5 \\text{ apples}"), formulas("Take \$5 \\text{ apples}\$."))
        assertEquals(listOf("v = 速度"), formulas("其中\$v = 速度\$，"))
        val display = spans("Then \$\$E = mc^2\$\$ holds").single { it.math != null }
        assertTrue(display.displayMath)
        assertEquals("\$\$E = mc^2\$\$", display.text)
    }

    @Test fun codeStaysCode() {
        assertEquals(emptyList<String>(), formulas("Run `echo \$x\$y\$` and `\\(a\\)`"))
        val block = MarkdownParser.parse("```sh\necho \$x^2\$\n\$\$a\$\$\n```").single() as MdBlock.CodeBlock
        assertEquals("echo \$x^2\$\n\$\$a\$\$", block.code)
    }

    @Test fun escapedBracketsStayBrackets() {
        assertEquals("See [1] and [x]", spans("See \\[1\\] and \\[x\\]").joinToString("") { it.text })
    }

    @Test fun displayedFormulasAreBlocks() {
        assertEquals(MdBlock.Math("\$\$x = 1\$\$", "x = 1"), MarkdownParser.parse("\$\$x = 1\$\$").single())
        assertEquals("a &= b \\\\\n- c", (MarkdownParser.parse("\\[\na &= b \\\\\n- c\n\\]").single() as MdBlock.Math).latex)
        val blocks = MarkdownParser.parse("Before\n\$\$\nx\n\$\$\nafter")
        assertEquals(listOf("Paragraph", "Math", "Paragraph"), blocks.map { it::class.simpleName })
    }

    @Test fun anUnfinishedFormulaIsKeptAsItsSource() {
        assertEquals(MdBlock.Math("\$\$\n\\frac{1}{2", null), MarkdownParser.parse("\$\$\n\\frac{1}{2").single())
        // Every step of a streamed reply keeps all its characters.
        val reply = "Take \$x^2\$ and\n\n\$\$\n\\int_0^1 x\\,dx\n\$\$\n\n- a \\(b\\)\n\n\\[ y = \\frac{1}{2} \\]"
        for (end in 1..reply.length) {
            val shown = MarkdownParser.parse(reply.take(end)).joinToString("") { block ->
                when (block) {
                    is MdBlock.Math -> block.source
                    is MdBlock.Paragraph -> block.spans.joinToString("") { it.text }
                    is MdBlock.ListItem -> block.spans.joinToString("") { it.text }
                    else -> ""
                }
            }
            val words = Regex("int_0|frac\\{1}")
            assertEquals("at $end", words.findAll(reply.take(end)).count(), words.findAll(shown).count())
        }
    }

    @Test(timeout = 5_000) fun manyOpeningsStayQuick() {
        for (part in listOf("\$\$\n", "\\[\n", "\\[ ", "\$x ", "\\(", "\$\$ ", "\$", "\\\\[", "\$\$a\n")) {
            MarkdownParser.parse(part.repeat(60_000 / part.length))
        }
    }

    @Test fun speechAndLabelsReadTheSourceWithoutItsDollarSigns() {
        val spoken = SpeakableText.fromMarkdown("The area is \$\\pi r_1^2\$ for \$5.")
        assertTrue(spoken, spoken.contains("\\pi r_1^2"))
        assertTrue(spoken, spoken.contains("\$5"))
        assertFalse(spoken, spoken.contains("\$\\pi"))
        assertFalse(MessageA11y.hasStops("\$\$x\$\$"))
    }

    @Test fun aTableKeepsTheSourceForCopy() {
        val table = MarkdownParser.parse("| a | b |\n| --- | --- |\n| \$x^2\$ | \$5 |").single() as MdBlock.Table
        assertEquals("a\tb\n\$x^2\$\t\$5", TableCsv.toTsv(table).trim())
        assertNull(table.rows[0][1].single().math)
    }
}
