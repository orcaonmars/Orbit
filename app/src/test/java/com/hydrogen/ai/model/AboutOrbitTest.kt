package com.hydrogen.ai.model

import com.hydrogen.ai.BuildConfig
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutOrbitTest {

    private val licenseFile = File("src/main/res/raw/apache_license_2_0.txt")

    @Test fun copyFollowsTheHouseRules() {
        val all = listOf(
            AboutOrbit.NAME, AboutOrbit.TAGLINE, AboutOrbit.EARLY_NOTE, AboutOrbit.WHATS_NEW, AboutOrbit.PRIVACY,
            AboutOrbit.LICENSES, AboutOrbit.ORBIT_LICENSE_LINE, AboutOrbit.LICENSES_INTRO, AboutOrbit.READ_LICENSE,
            AboutOrbit.BACK, AboutOrbit.versionLine(BuildConfig.VERSION_NAME)
        ) + AboutOrbit.PROMISES + AboutOrbit.LIBRARIES.flatMap { listOf(it.name, it.by, it.license) }
        all.forEach { line ->
            assertFalse(line, line.contains('!'))
            assertFalse(line, line.contains('—'))
            assertFalse(line, line.contains('–'))
            assertFalse(line, line.contains("ChatGPT", ignoreCase = true))
            assertFalse(line, line.contains("Claude", ignoreCase = true))
            assertFalse(line, line.contains("telemetry", ignoreCase = true))
            assertEquals(line, line.trim(), line)
            assertTrue(line, line.isNotEmpty())
        }
        (AboutOrbit.PROMISES + AboutOrbit.TAGLINE + AboutOrbit.EARLY_NOTE).forEach { assertTrue(it, it.endsWith(".")) }
    }

    @Test fun theVersionLineShowsTheBuiltVersion() {
        assertEquals("Version ${BuildConfig.VERSION_NAME}", AboutOrbit.versionLine(BuildConfig.VERSION_NAME))
    }

    @Test fun aMissingVersionFallsBackToUnknown() {
        assertEquals("Version unknown", AboutOrbit.versionLine(""))
        assertEquals("Version unknown", AboutOrbit.versionLine("   "))
        assertEquals("Version unknown", AboutOrbit.versionLine("\t\n"))
    }

    @Test fun everyLibraryShippedInTheAppIsCredited() {
        // Release dependencies only: debugImplementation (layout preview tools) and test libraries never ship.
        val gradle = File("build.gradle.kts").readText()
        val dependencies = gradle.substringAfter("\ndependencies {")
        val shipped = dependencies.lines()
            .map { it.trim() }
            .filterNot { it.startsWith("debugImplementation") || it.startsWith("test") || it.startsWith("androidTest") }
            .flatMap { line -> Regex("""libs\.([A-Za-z0-9.]+)""").findAll(line).map { it.groupValues[1] }.toList() }
            .toSet()
        assertTrue("found no dependencies in build.gradle.kts", shipped.size >= 5)
        val credited = AboutOrbit.LIBRARIES.flatMap { it.modules }.toSet()
        assertEquals("Add a credit in AboutOrbit.LIBRARIES", emptySet<String>(), shipped - credited)
        assertEquals("Remove credits for libraries Orbit no longer ships", emptySet<String>(), credited - shipped)
    }

    @Test fun theAppLicenseMatchesTheRepositoryLicense() {
        val repositoryLicense = File("../LICENSE").readText().replace("\r\n", "\n")
        assertTrue(repositoryLicense.startsWith("Copyright (c) 2026 Orcaonmars\n"))
        assertTrue(Regex("GNU AFFERO GENERAL PUBLIC LICENSE\\s+Version 3,").containsMatchIn(repositoryLicense))
        assertEquals("The app must ship the same text", repositoryLicense, File("src/main/res/raw/agpl_3_0.txt").readText().replace("\r\n", "\n"))
        assertEquals("Orbit itself is free software under the ${AboutOrbit.AGPL_3}.", AboutOrbit.ORBIT_LICENSE_LINE)
        val strings = File("src/main/res/values/strings.xml").readText()
        assertTrue(strings.contains("<string name=\"about_app_license\">${AboutOrbit.ORBIT_LICENSE_LINE}</string>"))
        assertEquals(AboutOrbit.MIT, AboutOrbit.LIBRARIES.single { "noise" in it.modules }.license)
        val bundled = File("src/main/assets/desktop-licenses.txt").readText()
        assertTrue(bundled.contains("MIT License") && bundled.contains("Permission is hereby granted"))
    }

    @Test fun theBundledLicenseIsTheFullApacheText() {
        val text = licenseFile.readText()
        assertTrue(text.contains("Apache License"))
        assertTrue(text.contains("Version 2.0, January 2004"))
        assertTrue(text.contains("END OF TERMS AND CONDITIONS"))
        val others = AboutOrbit.LIBRARIES.filter { it.license != AboutOrbit.APACHE_2 }
        assertEquals(listOf("llama.cpp", "whisper.cpp", "Whisper speech model", "Noise-Java", "Mermaid and the libraries inside it", "Vega, Vega-Lite and the libraries inside them",
            "Chart.js, three.js and KaTeX", "docx and the libraries inside it", "PptxGenJS, ExcelJS and fflate"), others.map { it.name })
        assertEquals(listOf(AboutOrbit.MIT, AboutOrbit.MIT, AboutOrbit.MIT, AboutOrbit.MIT, AboutOrbit.MIT, "BSD 3-Clause License and ISC License", AboutOrbit.MIT, AboutOrbit.MIT, AboutOrbit.MIT), others.map { it.license })
    }

    @Test fun thePhoneEngineCreditsTheFullPinnedMitNotice() {
        val credit = AboutOrbit.LIBRARIES.single { it.name == "llama.cpp" }
        assertEquals("The ggml authors", credit.by)
        assertEquals(AboutOrbit.MIT, credit.license)
        val engine = File("../engine-llama")
        val notice = engine.resolve("src/main/assets/licenses/llama-cpp.txt").readText().replace("\r\n", "\n")
        val pinned = engine.resolve("vendor/llama.cpp/LICENSE").readText().replace("\r\n", "\n")
        assertEquals("The shipped notice must match the pinned upstream license exactly", pinned, notice)
        assertTrue(notice.startsWith("MIT License"))
        assertTrue(notice.contains("Permission is hereby granted"))
        assertTrue(notice.contains("THE SOFTWARE IS PROVIDED"))
    }

    @Test fun theLectureEngineCreditsItsPinnedMitNoticeAndModel() {
        val engine = File("../engine-whisper")
        assertEquals(engine.resolve("vendor/whisper.cpp/LICENSE").readText().replace("\r\n", "\n"),
            engine.resolve("src/main/assets/licenses/whisper-cpp.txt").readText().replace("\r\n", "\n"))
        val model = engine.resolve("src/main/assets/licenses/whisper-model.txt").readText()
        assertTrue(model.startsWith("MIT License") && model.contains("Copyright (c) 2022 OpenAI"))
        assertTrue(model.contains("Permission is hereby granted") && model.contains("THE SOFTWARE IS PROVIDED"))
    }

    /** The code package keeps the app's first name, which nobody using or installing Orbit should meet. */
    @Test fun theFirstNameIsNotShownAnywhere() {
        val text = setOf("xml", "txt", "md", "html")
        val files = listOf("src/main/res", "src/main/assets", "src/debug/res", "../docs", "../fastlane")
            .flatMap { File(it).walkTopDown().filter { file -> file.isFile && file.extension in text } } +
            listOf(File("src/main/AndroidManifest.xml"), File("../README.md"), File("../README.zh-CN.md"))
        assertTrue("found only ${files.size} files", files.size > 40)
        val codeName = Regex("com[./]hydrogen[./]ai|@drawable/ic_tile_hydrogen")
        val shown = files.filter { "hydrogen" in it.readText().replace(codeName, "").lowercase() }.map { it.path }
        assertEquals(emptyList<String>(), shown)
    }

    @Test fun reflowJoinsHardLineBreaksButKeepsEveryWord() {
        assertEquals(
            listOf("1. Definitions.", "\"License\" shall mean the terms and conditions."),
            AboutOrbit.reflow("   1. Definitions.\r\n\r\n      \"License\" shall mean\n      the terms and conditions.\n\n\n")
        )
        val original = licenseFile.readText()
        val paragraphs = AboutOrbit.reflow(original)
        assertTrue(paragraphs.size > 20)
        assertEquals(original.split(Regex("\\s+")).filter { it.isNotEmpty() }, paragraphs.flatMap { it.split(' ') })
        paragraphs.forEach { assertFalse(it, it.contains('\n')) }
    }

    @Test fun privacyPolicyIsOneFixedHttpsPageInThisRepository() {
        val url = java.net.URI(AboutOrbit.PRIVACY_POLICY_URL)
        assertEquals("https", url.scheme)
        assertEquals("github.com", url.host)
        assertEquals("/orcaonmars/Orbit/blob/main/PRIVACY.md", url.path)
        assertEquals(null, url.query)
    }
}
