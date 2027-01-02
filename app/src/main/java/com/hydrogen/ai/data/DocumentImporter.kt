package com.hydrogen.ai.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.graphics.createBitmap
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.DocxTextExtractor
import com.hydrogen.ai.model.FileAttachPolicy
import com.hydrogen.ai.model.PdfTextExtractor
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

sealed interface DocumentImportResult {
    /** Text to append to the composer draft. */
    data class Text(val draftText: String, val displayName: String, val truncated: Boolean) : DocumentImportResult
    /** Images to stage (a picked image, or rendered PDF pages). */
    data class Images(val items: List<AttachmentManifestItem>, val totalPages: Int = items.size) : DocumentImportResult
    data class Failure(val reason: String) : DocumentImportResult
}

/** A picked file's words, unformatted, for a project. */
sealed interface TextReadResult {
    data class Ok(val displayName: String, val text: String, val truncated: Boolean) : TextReadResult
    data class Failure(val reason: String) : TextReadResult
}

/** Turns a user-picked document into composer text or staged page images. Nothing is sent automatically. */
class DocumentImporter(private val attachmentStorage: LocalAttachmentStorage) {

    /**
     * Reads a file for a project: text and code files, a PDF's text and a Word file's text. Pictures and scanned
     * PDFs have no words to keep, so they are refused with a reason rather than stored as images.
     */
    suspend fun readText(context: Context, uri: Uri): TextReadResult = withContext(Dispatchers.IO) {
        try {
            var displayName = uri.lastPathSegment ?: "file"
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) displayName = c.getString(0) ?: displayName
            }
            val name = displayName.replace('\n', ' ').take(120)
            when (FileAttachPolicy.classify(context.contentResolver.getType(uri), displayName)) {
                FileAttachPolicy.Kind.TEXT -> {
                    val limit = FileAttachPolicy.MAX_TEXT_BYTES
                    val bytes = readUpTo(context, uri, limit) ?: return@withContext TextReadResult.Failure("Cannot open '$name'.")
                    val truncated = FileAttachPolicy.isTruncatedBySize(bytes.size, limit)
                    val text = FileAttachPolicy.decodeText(if (truncated) bytes.copyOf(limit) else bytes)
                        ?: return@withContext TextReadResult.Failure("'$name' looks like a binary file, not text.")
                    if (text.isBlank()) TextReadResult.Failure("'$name' is empty.")
                    else TextReadResult.Ok(displayName, text, truncated)
                }
                FileAttachPolicy.Kind.PDF -> {
                    val limit = FileAttachPolicy.MAX_PDF_BYTES_FOR_TEXT
                    val bytes = readUpTo(context, uri, limit) ?: return@withContext TextReadResult.Failure("Cannot open '$name'.")
                    val result = PdfTextExtractor.extract(bytes, FileAttachPolicy.MAX_TEXT_CHARS)
                    if (result.reason != null || result.text.isBlank()) {
                        TextReadResult.Failure("'$name' has no text Pagoda can read, so it can't go in a project. A scanned PDF can still be attached to a message.")
                    } else {
                        TextReadResult.Ok(displayName, result.text, result.truncated || FileAttachPolicy.isTruncatedBySize(bytes.size, limit))
                    }
                }
                FileAttachPolicy.Kind.WORD -> {
                    val limit = FileAttachPolicy.MAX_WORD_BYTES
                    val bytes = readUpTo(context, uri, limit) ?: return@withContext TextReadResult.Failure("Cannot open '$name'.")
                    if (FileAttachPolicy.isTruncatedBySize(bytes.size, limit)) return@withContext TextReadResult.Failure("'$name' is too big. Add a Word file under 24 MB.")
                    val result = DocxTextExtractor.extract(bytes, FileAttachPolicy.MAX_TEXT_CHARS)
                    if (result.reason != null) TextReadResult.Failure(FileAttachPolicy.wordFailureMessage(displayName, result.reason))
                    else TextReadResult.Ok(displayName, result.text, result.truncated)
                }
                FileAttachPolicy.Kind.IMAGE, FileAttachPolicy.Kind.UNSUPPORTED -> TextReadResult.Failure(
                    "Projects keep text, code, PDF and Word files. '$name' is not one of those."
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            TextReadResult.Failure("Pagoda was not given access to that file.")
        } catch (e: Exception) {
            TextReadResult.Failure("Could not read the file: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Up to [limit] + 1 bytes, so the caller can tell the file was longer; null when it can't be opened. */
    private fun readUpTo(context: Context, uri: Uri, limit: Int): ByteArray? =
        context.contentResolver.openInputStream(uri)?.use { input -> FileAttachPolicy.readUpTo(input, limit) }

    suspend fun import(context: Context, uri: Uri, maxPdfPages: Int): DocumentImportResult {
        // IO may finish before a cancelled caller receives and takes ownership of its images.
        var unclaimed = emptyList<AttachmentManifestItem>()
        try {
            return withContext(Dispatchers.IO) {
                importDocument(context, uri, maxPdfPages).also {
                    if (it is DocumentImportResult.Images) unclaimed = it.items
                }
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    unclaimed.forEach { item ->
                        runCatching {
                            check(attachmentStorage.deleteIfOwned(item.localUri) ||
                                resolveLocalAttachmentFile(item.localUri) == null) {
                                "Could not remove a cancelled document attachment."
                            }
                        }.exceptionOrNull()?.let(cancelled::addSuppressed)
                    }
                }
            }
            throw cancelled
        }
    }

    private suspend fun importDocument(context: Context, uri: Uri, maxPdfPages: Int): DocumentImportResult {
        return try {
            var displayName = uri.lastPathSegment ?: "file"
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) displayName = c.getString(0) ?: displayName
            }
            val mimeType = context.contentResolver.getType(uri)
            when (FileAttachPolicy.classify(mimeType, displayName)) {
                FileAttachPolicy.Kind.TEXT -> importText(context, uri, displayName)
                FileAttachPolicy.Kind.PDF -> importPdf(context, uri, displayName, maxPdfPages)
                FileAttachPolicy.Kind.WORD -> importWord(context, uri, displayName)
                FileAttachPolicy.Kind.IMAGE -> when (val r = attachmentStorage.importContentUri(context, uri)) {
                    is AttachmentImportResult.Success -> DocumentImportResult.Images(listOf(r.item))
                    is AttachmentImportResult.Failure -> DocumentImportResult.Failure(r.reason)
                }
                FileAttachPolicy.Kind.UNSUPPORTED -> DocumentImportResult.Failure(
                    FileAttachPolicy.unsupportedMessage(displayName)
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            DocumentImportResult.Failure("Pagoda was not given access to that file.")
        } catch (e: Exception) {
            DocumentImportResult.Failure("Could not read the file: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    private fun importText(context: Context, uri: Uri, displayName: String): DocumentImportResult {
        val limit = FileAttachPolicy.MAX_TEXT_BYTES
        val bytes = readUpTo(context, uri, limit) ?: return DocumentImportResult.Failure("Cannot open '$displayName'.")
        val truncated = FileAttachPolicy.isTruncatedBySize(bytes.size, limit)
        val text = FileAttachPolicy.decodeText(if (truncated) bytes.copyOf(limit) else bytes)
            ?: return DocumentImportResult.Failure("'$displayName' looks like a binary file, not text.")
        if (text.isBlank()) return DocumentImportResult.Failure("'$displayName' is empty.")
        return DocumentImportResult.Text(FileAttachPolicy.formatForDraft(displayName, text, truncated), displayName, truncated)
    }

    /** A Word file's words go into the message box as text, like a PDF with text. Nothing is sent yet. */
    private fun importWord(context: Context, uri: Uri, displayName: String): DocumentImportResult {
        val limit = FileAttachPolicy.MAX_WORD_BYTES
        val bytes = readUpTo(context, uri, limit) ?: return DocumentImportResult.Failure("Cannot open '$displayName'.")
        if (FileAttachPolicy.isTruncatedBySize(bytes.size, limit)) {
            return DocumentImportResult.Failure("'$displayName' is too big. Attach a Word file under 24 MB.")
        }
        val result = DocxTextExtractor.extract(bytes, FileAttachPolicy.MAX_TEXT_CHARS)
        if (result.reason != null) {
            return DocumentImportResult.Failure(FileAttachPolicy.wordFailureMessage(displayName, result.reason))
        }
        return DocumentImportResult.Text(
            FileAttachPolicy.formatForDraft(displayName, result.text, result.truncated), displayName, result.truncated
        )
    }

    /** A PDF with real text goes into the message box as text (works with every model, editable before
     *  sending); scanned or custom-encoded PDFs fall back to page images for vision models. */
    private suspend fun importPdf(context: Context, uri: Uri, displayName: String, maxPdfPages: Int): DocumentImportResult {
        extractPdfText(context, uri, displayName)?.let { return it }
        return importPdfPages(context, uri, displayName, maxPdfPages)
    }

    private fun extractPdfText(context: Context, uri: Uri, displayName: String): DocumentImportResult.Text? {
        val limit = FileAttachPolicy.MAX_PDF_BYTES_FOR_TEXT
        val bytes = readUpTo(context, uri, limit) ?: return null
        val result = PdfTextExtractor.extract(bytes, FileAttachPolicy.MAX_TEXT_CHARS)
        if (result.reason != null || result.text.isBlank()) return null
        val truncated = result.truncated || FileAttachPolicy.isTruncatedBySize(bytes.size, limit)
        return DocumentImportResult.Text(
            FileAttachPolicy.formatForDraft(displayName, result.text, truncated), displayName, truncated
        )
    }

    private suspend fun importPdfPages(context: Context, uri: Uri, displayName: String, maxPdfPages: Int): DocumentImportResult {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: return DocumentImportResult.Failure("Cannot open '$displayName'.")
        val baseName = displayName.substringBeforeLast('.').ifBlank { "document" }
        val staged = mutableListOf<AttachmentManifestItem>()
        var totalPages = 0
        // Staged pages are kept only when Images is returned; any other exit (failure result, renderer error,
        // OutOfMemoryError, cancellation) deletes them in finally so no orphan JPEGs remain.
        var keepStaged = false
        try {
            PdfRenderer(pfd).use { renderer ->
                totalPages = renderer.pageCount
                val count = minOf(FileAttachPolicy.pagesToRender(totalPages), maxPdfPages.coerceAtLeast(1))
                for (index in 0 until count) {
                    val jpeg = renderer.openPage(index).use { page ->
                        val (w, h) = FileAttachPolicy.renderSize(page.width, page.height)
                        val bitmap = createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        try {
                            bitmap.eraseColor(Color.WHITE) // PDFs are transparent by default
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                        } finally {
                            bitmap.recycle()
                        }
                    }
                    when (val r = attachmentStorage.importFromStream(
                        displayName = "$baseName-p${index + 1}.jpg",
                        mimeType = "image/jpeg",
                        reportedSizeBytes = jpeg.size.toLong(),
                        openInput = { ByteArrayInputStream(jpeg) }
                    )) {
                        is AttachmentImportResult.Success -> staged += r.item
                        is AttachmentImportResult.Failure -> return DocumentImportResult.Failure(r.reason)
                    }
                }
            }
            if (staged.isEmpty()) return DocumentImportResult.Failure("'$displayName' has no pages.")
            keepStaged = true
            return DocumentImportResult.Images(staged, totalPages)
        } catch (e: SecurityException) {
            return DocumentImportResult.Failure("'$displayName' is password-protected and cannot be opened.")
        } catch (e: java.io.IOException) {
            return DocumentImportResult.Failure("'$displayName' is not a readable PDF.")
        } finally {
            // Other throwables (IllegalStateException, OutOfMemoryError, CancellationException) propagate unchanged
            // after cleanup: import() reports ordinary exceptions and rethrows cancellation.
            if (!keepStaged) staged.forEach { runCatching { attachmentStorage.deleteIfOwned(it.localUri) } }
            runCatching { pfd.close() }
        }
    }
}
