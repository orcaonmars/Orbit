package com.hydrogen.ai.ui

import android.content.Context
import android.graphics.Bitmap
import com.hydrogen.ai.model.DocumentText
import com.hydrogen.ai.ui.diagram.DiagramDrawer
import com.hydrogen.ai.ui.diagram.DiagramJob
import com.hydrogen.ai.ui.document.DocumentFiles
import com.hydrogen.ai.ui.document.DocumentPictures
import com.hydrogen.ai.ui.document.WordExport
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** What goes into a Word file. The file itself is made in a real WebView by pdfExportDeviceTest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WordExportTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val jobs = mutableListOf<DiagramJob>()
    private val drawer = object : DiagramDrawer {
        override fun ready(job: DiagramJob) = null
        override fun knownSize(job: DiagramJob) = null
        override suspend fun draw(context: Context, job: DiagramJob): Bitmap? {
            jobs += job
            return if ("broken" in job.source) null else Bitmap.createBitmap(300, 150, Bitmap.Config.ARGB_8888)
        }
    }

    private fun parts(markdown: String): List<JSONObject> = runBlocking {
        val blocks = DocumentText.read("T", markdown)
        val parts = WordExport.job("T", blocks, DocumentPictures.draw(context, blocks, drawer)).getJSONArray("blocks")
        List(parts.length()) { parts.getJSONObject(it) }.drop(1)
    }

    @Test fun drawingsGoInAsPicturesAndABrokenOneAsItsSource() {
        val parts = parts("```mermaid\ngraph TD\n  A --> B\n```\n\n```chart\n{}\n```\n\n```mermaid\nbroken\n```\n\n```kotlin\nval a = 1\n```")
        assertEquals(listOf("picture", "picture", "code", "code"), parts.map { it.getString("is") })
        assertEquals(100.0, parts[0].getDouble("width"), 0.0)
        assertEquals("graph TD\n  A --> B", parts[0].getString("alt"))
        assertEquals("broken", parts[2].getString("code"))
        assertEquals(listOf(false, true, false), jobs.map { it.chart })
        assertTrue("Paper is light", jobs.none { it.colors.dark })
    }

    @Test fun wordsKeepTheirLooksNumbersAndFormulas() {
        val (item, bullet, formula, table) = parts("7. **Seven** and \$x^2\$\n\n- [a](https://example.com) `b`\n\n\$\$\ny = 1\n\$\$\n\n| A | B |\n| ---: | :---: |\n| 1 | 2 |")
        assertEquals(7, item.getInt("number"))
        val spans = item.getJSONArray("spans")
        assertTrue(spans.getJSONObject(0).getBoolean("bold"))
        assertEquals("x^2", spans.getJSONObject(2).getString("math"))
        assertFalse(bullet.has("number"))
        assertEquals("https://example.com", bullet.getJSONArray("spans").getJSONObject(0).getString("url"))
        assertEquals("y = 1", formula.getString("latex"))
        assertEquals("[\"end\",\"center\"]", table.getJSONArray("align").toString())
    }

    @Test fun aWholeFileIsKeptAndOneThatLacksADrawingIsMadeAgain() = runBlocking {
        var made = 0
        suspend fun make(key: String, whole: Boolean) = DocumentFiles.cached(context, key, "a.docx") { it.writeText("${++made}"); whole }
        assertEquals("1", make("whole", true).readText())
        assertEquals("1", make("whole", true).readText())
        assertEquals("2", make("part", false).readText())
        assertEquals("3", make("part", true).readText())
        assertEquals("3", make("part", true).readText())
    }
}
