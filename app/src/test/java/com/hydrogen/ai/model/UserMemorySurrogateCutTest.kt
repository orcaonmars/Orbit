package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class UserMemorySurrogateCutTest {

    private fun hasLoneSurrogate(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate()) {
                if (i + 1 >= text.length || !text[i + 1].isLowSurrogate()) return true
                i += 2
                continue
            }
            if (c.isLowSurrogate()) return true
            i++
        }
        return false
    }

    @Test
    fun cleanDoesNotSplitAnEmojiAtTheLimit() {
        val text = "a".repeat(UserMemory.MAX_ITEM_CHARS - 1) + "😀" + " tail"
        val cleaned = UserMemory.clean(text)
        assertFalse(hasLoneSurrogate(cleaned))
        assertEquals("a".repeat(UserMemory.MAX_ITEM_CHARS - 1), cleaned)
    }

    @Test
    fun addedNoteAndPromptBlockKeepWholeCharacters() {
        val text = "b".repeat(UserMemory.MAX_ITEM_CHARS - 1) + "🍕"
        val items = UserMemory.add(emptyList(), text, "n1", 1L)
        assertFalse(hasLoneSurrogate(items.single().text))
        assertFalse(hasLoneSurrogate(UserMemory.systemBlock(items)!!))
    }

    @Test
    fun decodedNoteKeepsWholeCharacters() {
        val stored = listOf(MemoryItem("n1", "c".repeat(UserMemory.MAX_ITEM_CHARS - 1) + "👍", 1L))
        val decoded = UserMemory.decode(UserMemory.encode(stored))
        assertFalse(hasLoneSurrogate(decoded.single().text))
    }

    @Test
    fun emojiThatFitsIsKept() {
        val text = "d".repeat(UserMemory.MAX_ITEM_CHARS - 2) + "😀"
        assertEquals(text, UserMemory.clean(text))
    }
}
