package com.hydrogen.ai.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Words on screen come from the string files, so they exist in every language. */
class ScreenTextTest {
    private val call = Regex("\\b(Text|DeskIntro|DeskHint|DeskHeading|OrbitProblem)\\(\\s*(?:\\w+\\s*=\\s*)?\"((?:[^\"\\\\]|\\\\.)*)\"")
    private val code = Regex("\\$\\{[^}]*}|\\$\\w+|\\\\u[0-9a-fA-F]{4}|\\\\.")
    private fun wordsIn(source: String) = call.findAll(source).map { it.groupValues[2] }.filter { text ->
        code.replace(text, " ").split(Regex("[^\\p{L}]+")).any { it.length > 1 }
    }.toList()

    @Test fun noScreenWritesItsOwnWords() {
        val folder = File("src/main/java/com/hydrogen/ai")
        val files = listOf("ui", "desktop").flatMap { File(folder, it).walk().filter { file -> file.extension == "kt" } }
        assertTrue("The sources were not found", files.size > 50)
        // A design preview is for the editor and never on a phone.
        val previews = setOf("OrbitDialog.kt: Behind the dialog")
        assertEquals(emptyList<String>(), files.flatMap { file -> wordsIn(file.readText()).map { "${file.name}: $it" } } - previews)
    }

    @Test fun theCheckSeesWordsButNotSignsOrValues() {
        assertEquals(listOf("Try again", "Saved \$count chats"),
            wordsIn("Text(\"Try again\") DeskIntro(\n  text = \"Saved \$count chats\") Text(\"\${a.name}\") Text(\"\\u2022\") Text(\"%\") optionalText(\"role\")"))
    }
}
