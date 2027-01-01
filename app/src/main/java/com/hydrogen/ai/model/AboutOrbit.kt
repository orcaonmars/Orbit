package com.hydrogen.ai.model

/**
 * Words for the About Orbit sheet and its Open source licenses page. Pure Kotlin so AboutOrbitTest can hold the copy
 * to the house rules (plain words, no exclamation marks, no em dashes) and check that every library the app ships is
 * credited here.
 */
object AboutOrbit {
    const val NAME = "Orbit"
    const val TAGLINE = "Open-source AI chat for your phone and your PC."

    fun versionLine(versionName: String): String =
        if (versionName.isBlank()) "Version unknown" else "Version $versionName"

    /** What Orbit promises. Each line must stay true: PrivacySummary has the detail behind it. */
    val PROMISES: List<String> = listOf(
        "Your chats stay on this phone.",
        "No account, no ads and no tracking.",
        "Messages go only to the model you pick, and to your PC once you pair it."
    )

    const val EARLY_NOTE = "Back up your chats from time to time."

    const val WHATS_NEW = "What's new"
    const val PRIVACY = "Privacy and data"
    const val LICENSES = "Open source licenses"

    /** The full privacy policy. Fixed here, so nothing in a chat can change where the button goes. */
    const val PRIVACY_POLICY_URL = "https://github.com/orcaonmars/Orbit/blob/main/PRIVACY.md"

    const val APACHE_2 = "Apache License 2.0"
    const val MIT = "MIT License"
    const val AGPL_3 = "GNU Affero General Public License 3.0 (AGPL-3.0)"
    const val ORBIT_LICENSE_LINE = "Orbit itself is free software under the $AGPL_3."

    const val LICENSES_INTRO =
        "Orbit is built on these open source libraries. Thank you to the people who make them."
    const val READ_LICENSE = "Read the $APACHE_2"
    const val BACK = "Back"

    /**
     * One credited library. [modules] are the version-catalog aliases from app/build.gradle.kts that it covers, so a
     * new dependency without a credit fails AboutOrbitTest.
     */
    data class Library(val name: String, val by: String, val modules: List<String>, val license: String = APACHE_2)

    val LIBRARIES: List<Library> = listOf(
        Library(
            name = "AndroidX libraries",
            by = "The Android Open Source Project",
            modules = listOf(
                "androidx.core.ktx",
                "androidx.core.splashscreen",
                "androidx.exifinterface",
                "androidx.activity.compose",
                "androidx.lifecycle.runtime.ktx",
                "androidx.lifecycle.runtime.compose",
                "androidx.lifecycle.viewmodel.compose",
                "androidx.work.runtime",
                "androidx.webkit"
            )
        ),
        Library(
            name = "Jetpack Compose and Material 3",
            by = "The Android Open Source Project",
            modules = listOf(
                "androidx.compose.bom",
                "androidx.compose.ui",
                "androidx.compose.ui.tooling.preview",
                "androidx.compose.material3"
            )
        ),
        Library(name = "llama.cpp", by = "The ggml authors", modules = emptyList(), license = MIT),
        Library(name = "whisper.cpp", by = "The ggml authors", modules = emptyList(), license = MIT),
        Library(name = "Whisper speech model", by = "OpenAI", modules = emptyList(), license = MIT),
        Library(name = "ZXing core", by = "ZXing contributors", modules = listOf("zxing")),
        Library(name = "Noise-Java", by = "Signal and Noise-Java contributors", modules = listOf("noise"), license = MIT),
        Library(name = "OkHttp and Okio", by = "Square", modules = listOf("okhttp")),
        Library(name = "Guava ListenableFuture", by = "Google and Guava contributors", modules = emptyList()),
        Library(name = "JetBrains annotations", by = "JetBrains", modules = emptyList()),
        Library(name = "Kotlin standard library", by = "JetBrains and Kotlin contributors", modules = emptyList()),
        Library(name = "kotlinx.coroutines", by = "JetBrains and Kotlin contributors", modules = emptyList()),
        Library(
            name = "kotlinx.serialization",
            by = "JetBrains and Kotlin contributors",
            modules = listOf("kotlinx.serialization.json")
        ),
        // Not Gradle dependencies: two files in assets/diagram. The full notices are in assets/licenses, mermaid.txt and charts.txt.
        Library(name = "Mermaid and the libraries inside it", by = "Knut Sveidqvist and Mermaid contributors",
            modules = emptyList(), license = MIT),
        Library(name = "Vega, Vega-Lite and the libraries inside them", by = "University of Washington Interactive Data Lab and Mike Bostock",
            modules = emptyList(), license = "BSD 3-Clause License and ISC License"),
        // In assets/visual, with the notices in visuals.txt.
        Library(name = "Chart.js, three.js and KaTeX", by = "Chart.js, three.js and KaTeX contributors", modules = emptyList(), license = MIT),
        // In assets/document, with the notices in word.txt.
        Library(name = "docx and the libraries inside it", by = "Dolan Miu and docx contributors", modules = emptyList(), license = MIT),
        // Also there, with the notices in office.txt.
        Library(name = "PptxGenJS, ExcelJS and fflate", by = "Brent Ely, Guyon Roche, Arjun Barrett and contributors", modules = emptyList(), license = MIT)
    )

    /**
     * Typefaces bundled in res/font, and in assets/math for formulas. Their OFL 1.1 texts ship in assets/licenses
     * (OFL-SchibstedGrotesk.txt, OFL-CommitMono.txt, OFL-KaTeX.txt).
     */
    const val OFL_1_1 = "SIL Open Font License 1.1"
    const val TYPEFACES_HEADING = "Typefaces"

    val TYPEFACES: List<Library> = listOf(
        Library(name = "Schibsted Grotesk", by = "The Schibsted-Grotesk Project Authors", modules = emptyList(), license = OFL_1_1),
        Library(name = "Commit Mono", by = "Eigil Nikolajsen", modules = emptyList(), license = OFL_1_1),
        Library(name = "KaTeX fonts, for formulas", by = "Design Science and Khan Academy", modules = emptyList(), license = OFL_1_1)
    )

    /** The license file of each of [TYPEFACES], in the same order. */
    val FONT_LICENSES: List<String> = listOf("licenses/OFL-SchibstedGrotesk.txt", "licenses/OFL-CommitMono.txt", "licenses/OFL-KaTeX.txt")

    /** One license text for several fonts: the copyright notice each file starts with, then the text they share. */
    fun fontLicense(files: List<String>): List<String> = files.map { reflow(it).first() } + reflow(files.first()).drop(1)

    /**
     * A plain-text license file as paragraphs for a phone screen: blank lines split paragraphs, the hard line breaks
     * and column indents inside one are joined with single spaces. No words are changed.
     */
    fun reflow(text: String): List<String> =
        text.replace("\r\n", "\n")
            .split(Regex("\n[ \t]*\n"))
            .map { paragraph -> paragraph.lines().joinToString(" ") { it.trim() }.replace(Regex(" {2,}"), " ").trim() }
            .filter { it.isNotEmpty() }
}
