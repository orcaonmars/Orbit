package com.hydrogen.ai.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeColoursTest {
    private var now = 1_000L
    private val coloured = mutableListOf<String>()
    private val colours = OpenCodeColours({ now }) { code ->
        coloured += code
        AnnotatedString(code, listOf(AnnotatedString.Range(SpanStyle(Color.Red), 0, code.length)))
    }

    @Test fun codeBeingWrittenIsColouredAtMostEvery150Milliseconds() {
        val code = "val x = 1\n".repeat(400)
        for (end in 10..code.length step 10) {
            val shown = colours.show(code.take(end))
            assertEquals(code.take(end), shown.text)
            // What was coloured keeps its colours while newer words wait.
            assertEquals(coloured.last().length, shown.spanStyles.single().end)
            now += 16
        }
        val time = 400 * 16L
        assertTrue("${coloured.size} times", coloured.size in 2..(time / OPEN_CODE_COLOURS_MS + 1).toInt())
    }

    @Test fun changedCodeNeverGetsTheOldColours() {
        colours.show("val x")
        now += 10
        assertTrue(colours.show("fun y").spanStyles.isEmpty())
        now += OPEN_CODE_COLOURS_MS
        assertEquals(1, colours.show("fun y").spanStyles.size)
    }

    @Test fun veryLongCodeStaysPlain() {
        assertTrue(colours.show("a".repeat(MAX_HIGHLIGHT_CHARS + 1)).spanStyles.isEmpty())
        assertTrue(coloured.isEmpty())
    }
}
