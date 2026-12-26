package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.diagram.DiagramFiles
import com.hydrogen.ai.ui.document.WordFiles
import com.hydrogen.ai.ui.visual.VisualFiles
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The files formulas and diagrams are drawn with, their checksums and the only requests the page can make. */
class BundledRendererFilesTest {
    private val assets = File("src/main/assets")

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test fun mermaidHasThePublishedInputAndBothDrawingsHaveTheRecordedChecksums() {
        val source = File(assets, "diagram/SOURCE.txt").readText()
        val published = "bf855332d909c8a5ec994c173e012110dea009ff1fc5d562cd736a76d4971bc5"
        assertTrue(source.contains(published))
        assertTrue(File("../scripts/drawings/build.mjs").readText().contains("sha256(published) !== '$published'"))
        assertTrue(File(assets, "diagram/mermaid.min.js").readText().contains("Third-party notices for mermaid"))
        for ((name, sum) in mapOf(
            "mermaid.min.js" to "1c07a7eccdea507db467d1fb18a2a2a919bb0cc34ac6e70df2da8622298a984b",
            "chart.js" to "88110dcb62718125ff98badd27c58531ac8bba7e700966868c81ac33843c1a89"
        )) {
            assertEquals(name, sum, sha256(File(assets, "diagram/$name")))
            assertTrue(name, source.contains(sum))
        }
        assertTrue(File(assets, "licenses/mermaid.txt").readText().contains("Permission is hereby granted"))
        val charts = File(assets, "licenses/charts.txt").readText()
        for (name in listOf("vega 6.4.4", "vega-lite 6.5.0", "vega-interpreter 2.3.4", "d3-scale 4.0.3")) assertTrue(name, charts.contains("$name ("))
        assertEquals(setOf("SOURCE.txt", "chart.js", "draw.js", "mermaid.min.js", "page.html"), File(assets, "diagram").list()!!.toSet())
    }

    @Test fun theLibrariesOfAVisualAreTheRecordedOnes() {
        val folder = File(assets, "visual")
        val source = File(folder, "SOURCE.txt").readText()
        for ((name, sum) in mapOf(
            "chart.js" to "25a30833765dbf96f1d805ce9d6c23fc2d0f3fa2d209b0985e9053816e37eac7",
            "three.js" to "fbd3da371e934eddeac136d6cfafe8773ad50b7ac9a9cc4f38f523cc10741cc9",
            "katex.js" to "260c569770744afe4d167907f79621516a6f70d339880b4ba533e365780f49dd"
        )) {
            assertEquals(name, sum, sha256(File(folder, name)))
            assertTrue(name, source.contains(sum))
            // Each sits inside a page, where these would end or hide its own tag.
            val text = File(folder, name).readText()
            assertFalse(name, text.contains("</script", ignoreCase = true) || text.contains("<!--"))
        }
        val frame = File(folder, "frame.js").readText()
        assertFalse(frame.contains("</script"))
        // A harmless note from WebView must not offer "Fix visual".
        assertTrue(frame.contains("if (!event.error && String(event.message).startsWith('ResizeObserver loop')) return;"))
        assertEquals(setOf("SOURCE.txt", "chart.js", "three.js", "katex.js", "frame.js"), folder.list()!!.toSet())
        val notices = File(assets, "licenses/visuals.txt").readText()
        for (name in listOf("chart.js 4.6.3", "three 0.187.0", "katex 0.19.1", "@kurkle/color 0.6.6")) assertTrue(name, notices.contains("$name (MIT)"))
    }

    @Test fun theWordScriptIsTheRecordedOneAndItsPageCanGetNothingElse() {
        val folder = File(assets, "document")
        val sum = "4f791ef80cf46adf71c22273ec3a18eb3355400da20d9e1980c984ce0b7afb0b"
        assertEquals(sum, sha256(File(folder, "word.js")))
        assertTrue(File(folder, "SOURCE.txt").readText().contains(sum))
        assertEquals(setOf("SOURCE.txt", "page.html", "word.js", "office.html", "office.js"), folder.list()!!.toSet())
        val notices = File(assets, "licenses/word.txt").readText()
        for (name in listOf("docx 9.17.0", "fflate 0.8.4", "nanoid 6.0.2")) assertTrue(name, notices.contains("$name (MIT)"))
        val policy = File(folder, "page.html").readText().substringAfter("Content-Security-Policy\" content=\"").substringBefore('"')
        assertEquals("default-src 'none'; script-src https://orbit-document.invalid/word.js; base-uri 'none'; form-action 'none'; " +
            "require-trusted-types-for 'script'", policy)
        assertEquals("page.html", WordFiles.forRequest("GET", "https://orbit-document.invalid/page.html")?.first)
        assertEquals("word.js", WordFiles.forRequest("GET", "https://orbit-document.invalid/word.js")?.first)
        for (url in listOf("https://orbit-document.invalid/", "https://orbit-document.invalid/SOURCE.txt", "https://orbit-document.invalid/page.html?x",
            "http://orbit-document.invalid/page.html", "https://example.com/word.js", "file:///android_asset/document/word.js", ""
        )) assertNull(url, WordFiles.forRequest("GET", url))
        assertNull(WordFiles.forRequest("POST", "https://orbit-document.invalid/page.html"))
    }

    @Test fun theOfficeScriptIsTheRecordedOneAndItsPageCanGetNothingElse() {
        val folder = File(assets, "document")
        val sum = "9f3267172b342df5e242e0c8ba561c79793fdec72a2956cc0b015f1eafaf6240"
        assertEquals(sum, sha256(File(folder, "office.js")))
        assertTrue(File(folder, "SOURCE.txt").readText().contains(sum))
        val notices = File(assets, "licenses/office.txt").readText()
        for (name in listOf("exceljs 4.4.0", "pptxgenjs 4.0.1", "fflate 0.8.4")) assertTrue(name, notices.contains("$name (MIT)"))
        val policy = File(folder, "office.html").readText().substringAfter("Content-Security-Policy\" content=\"").substringBefore('"')
        assertEquals("default-src 'none'; script-src https://orbit-document.invalid/office.js; base-uri 'none'; form-action 'none'; " +
            "require-trusted-types-for 'script'", policy)
        assertEquals("office.html", WordFiles.forRequest("GET", "https://orbit-document.invalid/office.html")?.first)
        assertEquals("office.js", WordFiles.forRequest("GET", "https://orbit-document.invalid/office.js")?.first)
    }

    @Test fun aVisualHasNoAddressAndNoCalls() {
        val policy = VisualFiles.policy("abc")
        val rules = policy.split("; ").associate { it.substringBefore(' ') to it.substringAfter(' ') }
        assertEquals("allow-scripts", rules["sandbox"])
        assertEquals("'none'", rules["default-src"])
        assertEquals("'none'", rules["connect-src"])
        // Not 'unsafe-inline': a javascript: address in a frame would run before WebRTC is taken out of that frame.
        assertEquals("'nonce-abc'", rules["script-src"])
        assertFalse(Regex("https?:|\\*|unsafe-eval|'self'|allow-same-origin").containsMatchIn(policy))
        assertTrue(VisualFiles.NO_CALLS.contains("'RTCPeerConnection'"))
        assertTrue(VisualFiles.code() != VisualFiles.code())
    }

    @Test fun theMathFontsAreThePublishedFiles() {
        val folder = File(assets, "math")
        val listed = Regex("""([0-9a-f]{64}) {2}(\S+\.ttf)""").findAll(File(folder, "SOURCE.txt").readText())
            .associate { it.groupValues[2] to it.groupValues[1] }
        assertEquals(14, listed.size)
        assertEquals(listed, folder.listFiles()!!.filter { it.extension == "ttf" }.associate { it.name to sha256(it) })
        assertTrue(File(assets, "licenses/OFL-KaTeX.txt").readText().contains("SIL OPEN FONT LICENSE Version 1.1"))
    }

    @Test fun thePageGetsItsOwnFilesAndNothingElse() {
        assertEquals("page.html", DiagramFiles.forRequest("GET", "https://orbit-diagram.invalid/page.html")?.first)
        assertEquals("draw.js", DiagramFiles.forRequest("GET", "https://orbit-diagram.invalid/draw.js")?.first)
        assertEquals("mermaid.min.js", DiagramFiles.forRequest("GET", "https://orbit-diagram.invalid/mermaid.min.js")?.first)
        assertEquals("chart.js", DiagramFiles.forRequest("GET", "https://orbit-diagram.invalid/chart.js")?.first)
        assertEquals("font/ttf", DiagramFiles.forRequest("GET", DiagramFiles.FONT)?.second)
        for (url in listOf(
            "https://orbit-diagram.invalid/", "https://orbit-diagram.invalid/SOURCE.txt", "https://orbit-diagram.invalid/page.html?x",
            "https://orbit-diagram.invalid/../math/SOURCE.txt", "http://orbit-diagram.invalid/page.html", "https://orbit-diagram.invalid:444/page.html",
            "https://a@orbit-diagram.invalid/page.html", "https://example.com/draw.js", "file:///android_asset/diagram/draw.js",
            "content://io.github.orcaonmars.orbit.files/x", "data:text/html,x", "about:blank", ""
        )) assertNull(url, DiagramFiles.forRequest("GET", url))
        assertNull(DiagramFiles.forRequest("POST", "https://orbit-diagram.invalid/page.html"))
    }

    @Test fun thePolicyAllowsOnlyThoseScripts() {
        val page = File(assets, "diagram/page.html").readText()
        val policy = page.substringAfter("Content-Security-Policy\" content=\"").substringBefore('"')
        assertTrue(policy.startsWith("default-src 'none'; script-src https://orbit-diagram.invalid/draw.js https://orbit-diagram.invalid/mermaid.min.js " +
            "https://orbit-diagram.invalid/chart.js; "))
        assertFalse(policy.contains("unsafe-eval"))
        assertEquals(1, Regex("unsafe-inline").findAll(policy).count())
        assertTrue(policy.contains("style-src 'unsafe-inline'"))
        assertTrue(policy.contains("; font-src https://orbit-diagram.invalid/orbit.ttf; "))
        assertTrue(policy.contains("require-trusted-types-for 'script'"))
        val draw = File(assets, "diagram/draw.js").readText()
        assertTrue(draw.contains("securityLevel: 'stricter'"))
        assertFalse(draw.contains("htmlLabels: true"))
        // Charts can't load data, and their formulas go through an interpreter instead of eval.
        val chart = File("../scripts/drawings/chart.js").readText()
        // Both kinds are measured and drawn in the app's own typeface.
        assertTrue(draw.contains("fontFamily: 'Orbit, sans-serif'") && draw.contains("document.fonts.load('14px Orbit')"))
        assertTrue(chart.contains("const FONT = 'Orbit, sans-serif'"))
        assertTrue(chart.contains("ast: true") && chart.contains("expr: expressionInterpreter") && chart.contains("loader: CLOSED"))
    }
}
