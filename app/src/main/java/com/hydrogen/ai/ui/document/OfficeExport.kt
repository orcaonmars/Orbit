package com.hydrogen.ai.ui.document

import android.content.Context
import android.util.Base64
import com.hydrogen.ai.model.DocumentText
import com.hydrogen.ai.model.OfficeKind
import com.hydrogen.ai.model.PdfMarkdown
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Turns the JSON a model wrote into a PowerPoint or an Excel file. A hidden [WordPage] checks it and makes the file from
 * its own text, tables, charts and formulas, so all of them can be edited. See scripts/drawings/office/spec.ts.
 */
internal object OfficeExport {
    /** The [file], how many slides or sheets it has, and what is in it as Markdown. */
    class Made(val file: File, val count: Int, val contents: String)

    /** The JSON has a mistake. [message] says where, for the model that wrote it. */
    class Mistake(override val message: String) : Exception(message)

    /** Raise when the look of a file or what it is read from changes, so cached files are made again. */
    private const val LAYOUT_VERSION = 1
    private const val OPEN_LIMIT_MS = 10_000L
    private const val WRITE_LIMIT_MS = 30_000L
    const val MOST_CHARACTERS = 1_000_000

    /** Beside the file: its count and contents. */
    private const val ABOUT = "about.json"

    /** [title] names the file, and [chart] is the word a screen reader hears before a chart's own title. */
    suspend fun writeToCache(context: Context, kind: OfficeKind, title: String, json: String, chart: String): Made = withContext(Dispatchers.IO) {
        require(json.length <= MOST_CHARACTERS) { "Too long for one file" }
        val file = DocumentFiles.cached(context, "office $LAYOUT_VERSION\u0000$kind\u0000$title\u0000$json", PdfMarkdown.fileName(title, kind.ending)) { file ->
            val answer = write(context, job(kind, title, json, chart))
            if (answer.has("problem")) throw Mistake(answer.getString("problem"))
            val bytes = Base64.decode(answer.optString("file"), Base64.DEFAULT)
            check(bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) { "No file: ${answer.optString("error")}" }
            File(file.parentFile, ABOUT).writeText(JSONObject().put("count", answer.getInt("count")).put("text", answer.getString("text")).toString())
            file.writeBytes(bytes)
            true
        }
        val about = JSONObject(File(file.parentFile, ABOUT).readText())
        Made(file, about.getInt("count"), about.getString("text"))
    }

    /** What the page gets: see scripts/drawings/office/page.ts. */
    internal fun job(kind: OfficeKind, title: String, json: String, chart: String): JSONObject = JSONObject()
        .put("kind", kind.tag).put("title", title).put("text", json).put("asianFont", DocumentText.asianFont(json).second).put("chart", chart)

    private suspend fun write(context: Context, job: JSONObject): JSONObject {
        val page = withContext(Dispatchers.Main) { WordPage(context, WordFiles.OFFICE_PAGE) }
        var finished = false
        try {
            withTimeoutOrNull(OPEN_LIMIT_MS) { page.open(); true } ?: error("The page didn't open")
            val answer = withTimeoutOrNull(WRITE_LIMIT_MS) { page.ask(job.toString()) }
            finished = answer != null
            return JSONObject(checkNotNull(answer) { "The page didn't answer" })
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { page.close(stuck = !finished) }
        }
    }
}
