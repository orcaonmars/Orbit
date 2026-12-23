package com.hydrogen.ai.ui.theme

import com.hydrogen.ai.model.AboutOrbit
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The app has one typeface family. Titles differ by weight, so a second face can't creep back in unseen. Formulas have
 * their own letters in assets/math (BundledRendererFilesTest), which no screen can use as text.
 */
class BundledFontsTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    @Test fun theAppShipsOnlyGeistWithItsLicense() {
        assertEquals(setOf("geist_mono_variable.ttf", "geist_variable.ttf"), File(main, "res/font").list()!!.toSet())
        assertEquals(listOf("OFL-Geist.txt", "OFL-KaTeX.txt"), File(main, "assets/licenses").list()!!.filter { it.startsWith("OFL-") }.sorted())
        assertEquals(listOf("Geist and Geist Mono", "KaTeX fonts, for formulas"), AboutOrbit.TYPEFACES.map { it.name })
    }

    @Test fun noScreenAsksForASerif() {
        val serif = Regex("""FontFamily\.Serif|OrbitFonts\.Serif|"serif"|instrument_serif""")
        val found = File(main, "java").walkTopDown().filter { it.extension == "kt" && serif.containsMatchIn(it.readText()) }
        assertEquals(emptyList<String>(), found.map { it.name }.toList())
    }
}
