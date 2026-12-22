package com.hydrogen.ai.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.HydrogenDefaults
import com.hydrogen.ai.model.ImageSheetPlanner
import com.hydrogen.ai.network.ImageSheetComposer
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Draws photos into one grid image with each tile's photo number in its corner, saved as a temporary JPEG in
 * [outDir] (app cache) and deleted once its request is done. Originals are only read.
 */
class AndroidImageSheetComposer(
    private val context: Context,
    private val outDir: File,
    private val maxBytes: Long = HydrogenDefaults.DEFAULT_MAX_IMAGE_BYTES
) : ImageSheetComposer {

    init {
        // Grids left behind by a crash or a killed process. Recent ones may belong to a send still in progress.
        val cutoff = System.currentTimeMillis() - 30 * 60 * 1000L
        runCatching {
            outDir.listFiles()?.filter { it.name.startsWith(PREFIX) && it.lastModified() < cutoff }?.forEach { it.delete() }
        }
    }

    override suspend fun compose(
        items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
    ): AttachmentManifestItem? =
        composeOwnedGrid(discard = ::discard) {
            if (items.isEmpty()) return@composeOwnedGrid null
            try {
                val layout = ImageSheetPlanner.layout(items.size)
                withPhotoGrid(layout.width, layout.height) { canvas, sheet ->
                    canvas.drawColor(BACKGROUND)
                    val tilePaint = Paint().apply { color = TILE }
                    val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
                    var anyDrawn = false
                    items.forEachIndexed { i, item ->
                        ensureActive()
                        val cell = layout.cells[i]
                        canvas.drawRect(Rect(cell.x, cell.y, cell.x + cell.width, cell.y + cell.height), tilePaint)
                        val photo = (AndroidImageCodec.read(context, item.localUri, item.mimeType, maxBytes)
                            as? AndroidImageCodec.Read.Bytes)?.takeUnless { AndroidImageCodec.isCutOff(it.data) }
                            ?.let { AndroidImageCodec.decodeUpright(it.data, cell.width) }
                        if (photo != null) {
                            try {
                                val fit = ImageSheetPlanner.fitInside(photo.width, photo.height, cell)
                                canvas.drawBitmap(photo, null, Rect(fit.x, fit.y, fit.x + fit.width, fit.y + fit.height), imagePaint)
                                anyDrawn = true
                            } finally {
                                photo.recycle()
                            }
                        } else {
                            onUnreadable(item.id)
                            drawCentred(canvas, "Photo ${firstNumber + i} could not be read", cell, cell.width / 16f)
                        }
                        drawNumber(canvas, (firstNumber + i).toString(), cell)
                    }
                    ensureActive()
                    if (!anyDrawn) return@composeOwnedGrid null
                    writeSheetAttachment(
                        outDir = outDir,
                        prefix = PREFIX,
                        firstNumber = firstNumber,
                        itemCount = items.size,
                        encode = { AndroidImageCodec.encodeJpeg(sheet) }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Out of memory or an unreadable photo: the caller says which photos could not be included.
                null
            }
        }

    // The same preparation as sending, plus the cut-off files that would decode as a partly blank picture.
    override suspend fun canRead(item: AttachmentManifestItem): Boolean {
        val prepared = AndroidContentImagePayloadLoader(context, maxBytes).loadImage(item.localUri, item.mimeType)
        return prepared is ImageLoadResult.Success && withContext(Dispatchers.IO) {
            val read = runCatching { AndroidImageCodec.read(context, item.localUri, item.mimeType, maxBytes) }.getOrNull()
            read is AndroidImageCodec.Read.Bytes && !AndroidImageCodec.isCutOff(read.data)
        }
    }

    override fun discard(item: AttachmentManifestItem) {
        val file = runCatching { File(java.net.URI.create(item.localUri)) }.getOrNull() ?: return
        // Only ever delete grids this composer made.
        if (file.parentFile?.canonicalPath == outDir.canonicalPath && file.name.startsWith(PREFIX)) file.delete()
    }

    private fun drawNumber(canvas: Canvas, label: String, cell: ImageSheetPlanner.Cell) {
        val textSize = (cell.width * 0.09f).coerceIn(22f, 72f)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            this.textSize = textSize
            typeface = Typeface.DEFAULT_BOLD
        }
        val padX = textSize * 0.45f
        val padY = textSize * 0.25f
        val width = text.measureText(label) + padX * 2
        val height = textSize + padY * 2
        val inset = textSize * 0.3f
        val box = RectF(cell.x + inset, cell.y + inset, cell.x + inset + width, cell.y + inset + height)
        canvas.drawRoundRect(box, textSize * 0.2f, textSize * 0.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BADGE })
        canvas.drawText(label, box.left + padX, box.bottom - padY - text.descent() * 0.6f, text)
    }

    private fun drawCentred(canvas: Canvas, label: String, cell: ImageSheetPlanner.Cell, size: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = size.coerceAtLeast(14f)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(label, cell.x + cell.width / 2f, cell.y + cell.height / 2f, paint)
    }

    private companion object {
        const val PREFIX = "orbit_grid_"
        val BACKGROUND = Color.rgb(32, 33, 36)
        val TILE = Color.rgb(48, 49, 52)
        val BADGE = Color.argb(215, 0, 0, 0)
    }
}

/**
 * The background covers the entire grid. Marking it opaque prevents the JPEG encoder
 * from making a second full-size copy to flatten transparency. Release the drawing
 * surface before recycling its pixels, even on cancellation or a failed encode.
 */
internal inline fun <T> withPhotoGrid(width: Int, height: Int, draw: (Canvas, Bitmap) -> T): T {
    val sheet = createBitmap(width, height, hasAlpha = false)
    try {
        val canvas = Canvas(sheet)
        return try {
            draw(canvas, sheet)
        } finally {
            canvas.setBitmap(null)
        }
    } finally {
        sheet.recycle()
    }
}

/** A cancelled return from IO can lose a completed file before the packer can own it. */
internal suspend fun composeOwnedGrid(
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    discard: (AttachmentManifestItem) -> Unit,
    render: CoroutineScope.() -> AttachmentManifestItem?
): AttachmentManifestItem? {
    var unclaimed: AttachmentManifestItem? = null
    return try {
        withContext(dispatcher) { render().also { unclaimed = it } }
    } catch (cancelled: CancellationException) {
        unclaimed?.let { item -> runCatching { discard(item) }.onFailure(cancelled::addSuppressed) }
        throw cancelled
    }
}

internal fun writeSheetAttachment(
    outDir: File,
    prefix: String,
    firstNumber: Int,
    itemCount: Int,
    encode: () -> ByteArray?,
    writeFile: (File, ByteArray) -> Unit = { file, bytes -> file.writeBytes(bytes) }
): AttachmentManifestItem? {
    val encoded = encode()
    if (encoded == null || encoded.isEmpty()) return null
    outDir.mkdirs()
    val file = File(outDir, "$prefix${UUID.randomUUID()}.jpg")
    return try {
        writeFile(file, encoded)
        val size = file.length()
        if (size <= 0L) {
            file.delete()
            return null
        }
        val last = firstNumber + itemCount - 1
        AttachmentManifestItem(
            id = "sheet-" + file.nameWithoutExtension.removePrefix(prefix),
            displayName = if (itemCount == 1) "Photo $firstNumber" else "Photos $firstNumber to $last",
            mimeType = "image/jpeg",
            sizeBytes = size,
            localUri = file.toURI().toString()
        )
    } catch (t: Throwable) {
        file.delete()
        throw t
    }
}
