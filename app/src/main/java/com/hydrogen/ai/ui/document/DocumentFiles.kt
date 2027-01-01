package com.hydrogen.ai.ui.document

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.hydrogen.ai.model.DiagramKind
import com.hydrogen.ai.model.DiagramSource
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.ui.diagram.DiagramColors
import com.hydrogen.ai.ui.diagram.DiagramDrawer
import com.hydrogen.ai.ui.diagram.DiagramJob
import com.hydrogen.ai.ui.theme.OrbitPalettes
import java.io.File
import java.security.MessageDigest

/** Finished documents in the app's cache: `documents/`, the only folder shared through the file provider. */
internal object DocumentFiles {
    /** Beside a file that lacks a drawing, so that it is made again the next time instead of kept. */
    private const val INCOMPLETE = "incomplete"

    /**
     * The file called [name] for [key]. [write] makes it once and says whether everything in it could be drawn. Folders
     * older than three days are cleared first.
     */
    suspend fun cached(context: Context, key: String, name: String, write: suspend (File) -> Boolean): File {
        val root = File(context.cacheDir, "documents")
        clearOld(root)
        val dir = File(root, digest(key)).apply { mkdirs() }
        val file = File(dir, name)
        val incomplete = File(dir, INCOMPLETE)
        if (file.isFile && file.length() > 0 && !incomplete.exists()) return file
        val partial = File(dir, "$name.part")
        try {
            if (write(partial)) incomplete.delete() else incomplete.createNewFile()
            file.delete()
            check(partial.renameTo(file)) { "Couldn't save the document" }
        } finally {
            partial.delete()
        }
        return file
    }

    private fun digest(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .take(10).joinToString("") { "%02x".format(it) }

    private fun clearOld(root: File) {
        val cutoff = System.currentTimeMillis() - 3L * 24 * 60 * 60 * 1000
        root.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
    }
}

/** A drawing for paper. [width] and [height] are in CSS pixels, of which paper has 96 to the inch. */
internal class DocumentPicture(val bitmap: Bitmap, density: Float) {
    val width = bitmap.width / density
    val height = bitmap.height / density
}

/** The diagrams and charts of one document, each drawn before the file is made. */
internal class DocumentPictures(private val drawn: Map<MdBlock.CodeBlock, DocumentPicture>, val missing: Int) {
    operator fun get(block: MdBlock.CodeBlock): DocumentPicture? = drawn[block]

    companion object {
        val NONE = DocumentPictures(emptyMap(), 0)

        /** Three times the size on paper is 288 dots to the inch. */
        private const val SHARP = 3f
        private const val PLAIN = 1.5f

        /** A document full of drawings gets the later ones less sharp instead of running out of memory. */
        private const val SHARP_BYTES = 64L shl 20
        private const val CHART_WIDTH = 520

        /** Paper is always light, whatever the app looks like. */
        private val colors = with(OrbitPalettes.Paper) {
            DiagramColors(dark = false, background = Color.WHITE, fill = code.toArgb(), second = surface2.toArgb(),
                text = text.toArgb(), border = muted.toArgb(), line = muted.toArgb())
        }

        suspend fun draw(context: Context, blocks: List<MdBlock>, drawer: DiagramDrawer): DocumentPictures {
            val drawn = HashMap<MdBlock.CodeBlock, DocumentPicture>()
            var bytes = 0L
            var missing = 0
            for (block in blocks.filterIsInstance<MdBlock.CodeBlock>().distinct()) {
                val kind = DiagramSource.kind(block) ?: continue
                val density = if (bytes < SHARP_BYTES) SHARP else PLAIN
                val bitmap = drawer.draw(context, DiagramJob(block.code, colors, density, 1f, kind == DiagramKind.CHART, CHART_WIDTH))
                if (bitmap == null) missing++
                else {
                    bytes += bitmap.byteCount
                    drawn[block] = DocumentPicture(bitmap, density)
                }
            }
            return DocumentPictures(drawn, missing)
        }
    }
}
