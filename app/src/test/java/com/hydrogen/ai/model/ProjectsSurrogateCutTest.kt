package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectsSurrogateCutTest {
    private val emoji = "😀"

    private fun file(id: String, text: String) = ProjectFile(id, "$id.txt", text)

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
    fun nameAndInstructionsCutAtLimitKeepWholeEmoji() {
        val name = Projects.normalizeName("n".repeat(Projects.MAX_NAME - 1) + emoji + "x")!!
        assertFalse(hasLoneSurrogate(name))
        assertEquals("n".repeat(Projects.MAX_NAME - 1), name)

        val instructions = Projects.cleanInstructions("i".repeat(Projects.MAX_INSTRUCTIONS - 1) + emoji + "x")
        assertFalse(hasLoneSurrogate(instructions))
        assertEquals(Projects.MAX_INSTRUCTIONS - 1, instructions.length)
    }

    @Test
    fun storedFileTextAndNameCutAtLimitKeepWholeEmoji() {
        val project = Project(
            "p",
            "Project",
            files = listOf(
                ProjectFile("a", "f".repeat(119) + emoji + ".txt", "t".repeat(Projects.MAX_FILE_CHARS - 1) + emoji + "rest")
            )
        )
        val cleaned = Projects.clean(project).files.single()
        assertFalse(hasLoneSurrogate(cleaned.name))
        assertFalse(hasLoneSurrogate(cleaned.text))
        assertTrue(cleaned.truncated)
    }

    @Test
    fun budgetCutKeepsWholeEmojiAndDoesNotStartTheNextFile() {
        val p = Project(
            "p",
            "Project",
            files = listOf(
                file("a", "a".repeat(Projects.FILES_BUDGET_CHARS - 1) + emoji + "more"),
                file("b", "next file")
            )
        )
        val entries = Projects.fileContext(p)
        assertFalse(hasLoneSurrogate(entries[0].includedText))
        assertEquals(Projects.FILES_BUDGET_CHARS - 1, entries[0].sentChars)
        assertTrue(entries[0].partial)
        assertTrue(entries[1].omitted)
        assertFalse(hasLoneSurrogate(Projects.systemBlock(p)!!))
    }

    @Test
    fun emojiThatFitsTheBudgetIsSentWhole() {
        val text = "a".repeat(Projects.FILES_BUDGET_CHARS - 2) + emoji
        val entries = Projects.fileContext(Project("p", "Project", files = listOf(file("a", text))))
        assertEquals(text, entries.single().includedText)
        assertFalse(entries.single().partial)
    }
}
