package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PastedTextTest {
    private val log = (1..25).joinToString("\n") { "line $it" }
    private val essay = "word ".repeat(300).trim()

    @Test fun onlyLongTextFolds() {
        assertTrue(PastedText.isLong(essay))
        assertTrue(PastedText.isLong(log))
        assertTrue(!PastedText.isLong("a".repeat(1_000)))
        assertTrue(!PastedText.isLong((1..20).joinToString("\n")))
        assertEquals(25, PastedText.lines("\n$log\n"))
    }

    @Test fun aPasteIsFoundWhereverItLands() {
        val paste = PastedText.pasted("Explain this please", "Explain $log this please")!!
        assertEquals("Explain  this please".replace("  ", " "), paste.typed.replace("  ", " "))
        assertEquals(log, paste.text.trim())
        assertNull(PastedText.pasted("Hello", "Hello world"))
        assertNull(PastedText.pasted(essay, essay + "!"))
        assertNull(PastedText.pasted(essay, ""))
    }

    @Test fun foldingAndJoiningLoseNothing() {
        val draft = PastedText.join("Compare these", listOf(log, essay))
        val folded = PastedText.fold(draft, listOf(essay, "never pasted here", log))
        assertEquals("Compare these", folded.typed)
        assertEquals(listOf(log, essay), folded.pastes)
        assertEquals(draft, PastedText.join(folded.typed, folded.pastes))
        val alone = PastedText.fold(log, listOf(log))
        assertEquals("", alone.typed)
        assertEquals(log, PastedText.join(alone.typed, alone.pastes))
    }

    @Test fun aDraftThatNoLongerEndsWithThePasteIsAllTyped() {
        val changed = "Compare\n\n$log and more"
        assertEquals(changed, PastedText.fold(changed, listOf(log)).typed)
        assertEquals(log, PastedText.fold(log, emptyList()).typed)
    }
}
