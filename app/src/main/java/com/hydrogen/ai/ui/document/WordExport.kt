package com.hydrogen.ai.ui.document

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import androidx.core.graphics.createBitmap
import com.hydrogen.ai.model.DocumentText
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MdSpan
import com.hydrogen.ai.model.PdfMarkdown
import com.hydrogen.ai.ui.diagram.DiagramDrawer
import com.hydrogen.ai.ui.math.MATH_SCALE
import com.hydrogen.ai.ui.math.MathDrawings
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns an AI-made document into a Word file that says what its PDF says. A hidden [WordPage] puts the file together
 * from the blocks Pagoda read. Formulas become Word's own equations, and drawings go in as pictures.
 */
internal object WordExport {
    const val MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    /** Raise when the look of the file or the Markdown it reads changes, so cached files are made again. */
    private const val LAYOUT_VERSION = 1
    private const val OPEN_LIMIT_MS = 10_000L
    private const val WRITE_LIMIT_MS = 30_000L
    private const val INK = 0xFF15181B.toInt()

    /** In CSS pixels, like the words around it. */
    private const val FORMULA_SIZE = 14f
    private const val DETAIL = 3f

    suspend fun writeToCache(context: Context, title: String, markdown: String, drawer: DiagramDrawer): File =
        withContext(Dispatchers.IO) {
            DocumentFiles.cached(context, "word $LAYOUT_VERSION\u0000$title\u0000$markdown", PdfMarkdown.fileName(title, ".docx")) { file ->
                val blocks = DocumentText.read(title, markdown)
                val pictures = DocumentPictures.draw(context, blocks, drawer)
                file.writeBytes(write(context, job(title, blocks, pictures)))
                pictures.missing == 0
            }
        }

    private suspend fun write(context: Context, job: JSONObject): ByteArray {
        val page = withContext(Dispatchers.Main) { WordPage(context) }
        var finished = false
        try {
            withTimeoutOrNull(OPEN_LIMIT_MS) { page.open(); true } ?: error("The Word page didn't open")
            var answer = ask(page, job)
            answer.optJSONArray("need")?.let { need ->
                job.put("formulas", formulas(context, need))
                answer = ask(page, job)
            }
            finished = true
            val file = Base64.decode(answer.optString("file"), Base64.DEFAULT)
            check(file.size > 4 && file[0] == 'P'.code.toByte() && file[1] == 'K'.code.toByte()) { "No Word file: ${answer.optString("error")}" }
            return file
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { page.close(stuck = !finished) }
        }
    }

    private suspend fun ask(page: WordPage, job: JSONObject): JSONObject {
        val answer = withTimeoutOrNull(WRITE_LIMIT_MS) { page.ask(job.toString()) }
        return JSONObject(checkNotNull(answer) { "The Word page didn't answer" })
    }

    /** What the page gets: see scripts/drawings/word/word.js. */
    internal fun job(title: String, blocks: List<MdBlock>, pictures: DocumentPictures): JSONObject {
        val parts = JSONArray()
        for (block in blocks) parts.put(when (block) {
            is MdBlock.Heading -> part("heading").put("level", block.level).put("spans", spans(block.spans))
            is MdBlock.Paragraph -> part("paragraph").put("spans", spans(block.spans))
            is MdBlock.Quote -> part("quote").put("spans", spans(block.spans))
            is MdBlock.ListItem -> part("item").put("depth", block.indent).put("spans", spans(block.spans))
                .putOpt("number", block.marker.dropLast(1).toIntOrNull())
            is MdBlock.CodeBlock -> pictures[block]?.let { picture(it).put("is", "picture").put("alt", block.code) }
                ?: part("code").put("code", block.code)
            is MdBlock.Math -> part("math").put("source", block.source).putOpt("latex", block.latex)
            is MdBlock.Table -> part("table").put("header", cells(block.header))
                .put("align", JSONArray(block.align.map { it.name.lowercase(Locale.ROOT) }))
                .put("rows", JSONArray(block.rows.map(::cells)))
            MdBlock.Rule -> part("rule")
        })
        val (language, font) = DocumentText.asianFont(blocks.toString())
        return JSONObject().put("title", title).put("language", language).put("asianFont", font)
            .put("blocks", parts).put("formulas", JSONObject())
    }

    private fun part(name: String) = JSONObject().put("is", name)

    private fun cells(row: List<List<MdSpan>>) = JSONArray(row.map(::spans))

    private fun spans(spans: List<MdSpan>) = JSONArray(spans.map { span ->
        JSONObject().put("text", span.text).putOpt("math", span.math).putOpt("url", span.url).apply {
            if (span.bold) put("bold", true)
            if (span.italic) put("italic", true)
            if (span.code) put("code", true)
        }
    })

    private fun picture(picture: DocumentPicture): JSONObject {
        val png = ByteArrayOutputStream().also { picture.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return JSONObject().put("png", Base64.encodeToString(png, Base64.NO_WRAP))
            .put("width", picture.width.toDouble()).put("height", picture.height.toDouble())
    }

    /** Pictures of the formulas Word has no equation for. One that can't be drawn either is null, and its source is printed. */
    private fun formulas(context: Context, need: JSONArray): JSONObject {
        val drawn = JSONObject()
        for (i in 0 until need.length()) {
            val latex = need.getJSONObject(i).getString("latex")
            val display = need.getJSONObject(i).getBoolean("display")
            val drawing = MathDrawings.draw(context, MathDrawings.Key(latex, display, FORMULA_SIZE * MATH_SCALE * DETAIL, INK)).drawing
            val picture = drawing?.let {
                val bitmap = createBitmap(ceil(it.width).toInt().coerceAtLeast(1), ceil(it.height).toInt().coerceAtLeast(1))
                Canvas(bitmap).drawPicture(it.picture)
                picture(DocumentPicture(bitmap, DETAIL))
            }
            drawn.put((if (display) "d" else "i") + latex, picture ?: JSONObject.NULL)
        }
        return drawn
    }
}
