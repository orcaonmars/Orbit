package com.hydrogen.ai.ui.math

import com.hydrogen.ai.model.SpeakableText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MathSpeechTest {
    private fun says(words: String, latex: String) = assertEquals(latex, words, mathSpeech(latex, chinese = false))

    @Test fun readsCommonFormulas() {
        says("a over b", "\\frac{a}{b}")
        says("x equals fraction minus b plus or minus square root of b squared minus 4 a c end root over 2 a end fraction",
            "x = \\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}")
        says("12 squared plus 3.5 equals 147.5", "12^2 + 3.5 = 147.5")
        says("e to the power of n plus 1 end power", "e^{n+1}")
        says("x sub i cubed", "x_i^3")
        says("the sum from i equals 1 to n i", "\\sum_{i=1}^{n} i")
        says("3 root of 27", "\\sqrt[3]{27}")
        says("n choose k", "\\binom{n}{k}")
        says("90 degrees", "90^\\circ")
        says("the limit from x to 0 x", "\\lim_{x \\to 0} x")
        says("x not in A", "x \\notin A")
        says("f prime ( x ) is at most 2", "f'(x) \\le 2")
    }

    @Test fun readsInChineseToo() {
        assertEquals("x 的平方 加 y 的平方 等于 1", mathSpeech("x^2+y^2=1", chinese = true))
    }

    @Test fun whatItCannotReadStaysAsItsSource() {
        assertNull(mathSpeech("\\unknown{x}", chinese = false))
        val text = "Use \$\\frac{a}{b}\$ or \$\\unknown{x}\$."
        assertEquals("Use a over b or \\unknown{x}.", SpeakableText.fromMarkdown(text, formula = ::mathSpeech))
        assertEquals("Without words for it, nothing changes", "Use \\frac{a}{b} or \\unknown{x}.", SpeakableText.fromMarkdown(text))
    }
}
