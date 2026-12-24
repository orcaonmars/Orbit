package com.hydrogen.ai.ui

import com.hydrogen.ai.ui.diagram.DiagramFiles
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The files formulas and diagrams are drawn with: unchanged from their packages, and the only ones the page can get. */
class BundledRendererFilesTest {
    private val assets = File("src/main/assets")

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test fun mermaidIsThePublishedFileAndTheChartFileIsTheRecordedOne() {
        val source = File(assets, "diagram/SOURCE.txt").readText()
        for ((name, sum) in mapOf(
            "mermaid.min.js" to "bf855332d909c8a5ec994c173e012110dea009ff1fc5d562cd736a76d4971bc5",
            "chart.js" to "eb5947eadd6ef4b7e2fac421241684976dfd5f70a4888acdff3ef237248da8a8"
        )) {
            assertEquals(name, sum, sha256(File(assets, "diagram/$name")))
            assertTrue(name, source.contains(sum))
        }
        assertTrue(File(assets, "licenses/mermaid.txt").readText().contains("Permission is hereby granted"))
        val charts = File(assets, "licenses/charts.txt").readText()
        for (name in listOf("vega 6.4.4", "vega-lite 6.5.0", "vega-interpreter 2.3.4", "d3-scale 4.0.3")) assertTrue(name, charts.contains("$name ("))
        assertEquals(setOf("SOURCE.txt", "chart.js", "draw.js", "mermaid.min.js", "page.html"), File(assets, "diagram").list()!!.toSet())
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
        assertTrue(policy.contains("require-trusted-types-for 'script'"))
        val draw = File(assets, "diagram/draw.js").readText()
        assertTrue(draw.contains("securityLevel: 'stricter'"))
        assertFalse(draw.contains("htmlLabels: true"))
        // Charts can't load data, and their formulas go through an interpreter instead of eval.
        val chart = File("../scripts/drawings/chart.js").readText()
        assertTrue(chart.contains("ast: true") && chart.contains("expr: expressionInterpreter") && chart.contains("loader: CLOSED"))
    }
}
