package com.hydrogen.ai.ui.theme

import com.hydrogen.ai.model.AboutOrbit
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The app has one typeface for text and one for code. Titles differ by weight, so a second face can't creep back in unseen. Formulas have
 * their own letters in assets/math (BundledRendererFilesTest), which no screen can use as text.
 */
class BundledFontsTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    @Test fun theAppShipsOnlySchibstedGroteskAndCommitMonoWithTheirLicenses() {
        assertEquals(setOf("commit_mono_regular.ttf", "schibsted_grotesk_variable.ttf"), File(main, "res/font").list()!!.toSet())
        assertEquals(listOf("OFL-CommitMono.txt", "OFL-KaTeX.txt", "OFL-SchibstedGrotesk.txt"), File(main, "assets/licenses").list()!!.filter { it.startsWith("OFL-") }.sorted())
        assertEquals(listOf("Schibsted Grotesk", "Commit Mono", "KaTeX fonts, for formulas"), AboutOrbit.TYPEFACES.map { it.name })
    }

    @Test fun theLicenseScreenShowsEveryCopyrightAndTheWholeText() {
        assertEquals(AboutOrbit.TYPEFACES.size, AboutOrbit.FONT_LICENSES.size)
        val shown = AboutOrbit.fontLicense(AboutOrbit.FONT_LICENSES.map { File(main, "assets/$it").readText() })
        for ((line, owner) in shown.zip(listOf("Schibsted-Grotesk Project Authors", "Eigil Nikolajsen", "Khan Academy"))) {
            assertTrue(line, line.startsWith("Copyright") && owner in line)
        }
        assertTrue(shown.any { "PERMISSION & CONDITIONS" in it })
        assertTrue(shown.last().endsWith("OTHER DEALINGS IN THE FONT SOFTWARE."))
    }

    @Test fun noScreenAsksForASerif() {
        val serif = Regex("""FontFamily\.Serif|OrbitFonts\.Serif|"serif"|instrument_serif|geist""")
        val found = File(main, "java").walkTopDown().filter { it.extension == "kt" && serif.containsMatchIn(it.readText()) }
        assertEquals(emptyList<String>(), found.map { it.name }.toList())
    }
}
