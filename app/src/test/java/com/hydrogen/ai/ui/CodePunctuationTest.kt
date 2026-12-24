package com.hydrogen.ai.ui

import com.hydrogen.ai.model.CodeHighlighter
import com.hydrogen.ai.model.CodeToken
import com.hydrogen.ai.model.CodeTokenKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodePunctuationTest {
    private fun found(code: String, language: String) =
        punctuationRuns(code, CodeHighlighter.tokenize(code, language)).map { code.substring(it) }

    @Test fun bracketsAndOperatorsAreFoundButNotInsideStringsOrComments() {
        assertEquals(listOf("=", "(", ")."), found("val a = call(b).c // (x)", "kotlin"))
        assertEquals(listOf("(", ")"), found("print(\"a, b; (c)\")", "python"))
    }

    @Test fun neighboursShareOneRun() {
        assertEquals(listOf("({[", "]})"), found("({[ ]})", "kotlin"))
        assertEquals(emptyList<IntRange>(), punctuationRuns("", emptyList()))
    }

    @Test fun aTokenPastTheEndOfTheCodeIsHarmless() {
        val runs = punctuationRuns("a;", listOf(CodeToken(1, 9, CodeTokenKind.COMMENT)))
        assertTrue(runs.isEmpty())
    }
}
