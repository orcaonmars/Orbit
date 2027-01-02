package com.hydrogen.ai.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.core.net.toUri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI

/** Reads, decodes and re-encodes attachment images on the phone. Originals are only ever read. */
internal object AndroidImageCodec {

    sealed interface Read {
        class Bytes(val data: ByteArray, val mimeType: String) : Read
        class Failed(val reason: String) : Read
    }

    /** The file's bytes, from Pagoda's own attachment folder (file:) or a content: address. */
    fun read(context: Context, localUri: String, expectedMimeType: String, maxBytes: Long): Read {
        val parsed = URI.create(localUri)
        if (parsed.scheme == "file") {
            val file = File(parsed)
            if (!file.exists() || !file.isFile) return Read.Failed("Persisted attachment file missing: ${file.name}")
            return readStream(file.inputStream(), expectedMimeType.takeIf { it.startsWith("image/") }, maxBytes)
        }
        val uri = localUri.toUri()
        val type = context.contentResolver.getType(uri)?.takeIf { it.startsWith("image/") }
            ?: expectedMimeType.takeIf { it.startsWith("image/") }
        val input = context.contentResolver.openInputStream(uri) ?: return Read.Failed("Cannot open attachment stream.")
        return readStream(input, type, maxBytes)
    }

    /** Reads [input] to the end within [maxBytes] and always closes it. */
    private fun readStream(input: InputStream, mime: String?, maxBytes: Long): Read = input.use {
        if (mime == null) return Read.Failed("Unsupported or unknown image MIME type.")
        val bytes = readLimited(it, maxBytes)
            ?: return Read.Failed("Image exceeds max allowed size (${maxBytes / (1024 * 1024)} MB).")
        if (bytes.isEmpty()) return Read.Failed("Attachment file is empty.")
        Read.Bytes(bytes, mime)
    }

    private fun readLimited(input: InputStream, maxBytes: Long): ByteArray? {
        val buffer = ByteArray(16 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (n == 0) throw java.io.IOException("Attachment stream returned no data.")
            total += n
            if (total > maxBytes) return null
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    class Bounds(val width: Int, val height: Int, val orientation: Int) {
        val rotatedOrFlipped: Boolean
            get() = orientation != ExifInterface.ORIENTATION_NORMAL && orientation != ExifInterface.ORIENTATION_UNDEFINED
    }

    fun bounds(bytes: ByteArray): Bounds {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes))
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        return Bounds(opts.outWidth, opts.outHeight, orientation)
    }

    /** Decodes upright and no larger than [maxEdge] on its longest side; null when the image can't be decoded. */
    fun decodeUpright(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val b = bounds(bytes)
        if (b.width <= 0 || b.height <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeSampleSize(b.width, b.height, maxEdge, maxEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val matrix = orientationMatrix(b.orientation)
        val (w, h) = ImageSendSizing.fitWithin(decoded.width, decoded.height, maxEdge)
        if (w != decoded.width || h != decoded.height) {
            // Round each edge separately before orientation. A 1px-wide screenshot still
            // needs to shrink vertically; its width alone would produce a scale of one.
            matrix.preScale(w.toFloat() / decoded.width, h.toFloat() / decoded.height)
        }
        if (matrix.isIdentity) return decoded
        val out = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (out !== decoded) decoded.recycle()
        return out
    }

    /**
     * True for a JPEG, PNG or WebP file that ends too early, as after an interrupted copy. Android still decodes one,
     * with the missing part blank, so a model would be shown an empty picture under a real photo's number.
     */
    fun isCutOff(b: ByteArray): Boolean {
        fun u8(at: Int) = b[at].toInt() and 0xFF
        return try {
            when {
                b.size >= 2 && u8(0) == 0xFF && u8(1) == 0xD8 -> {
                    // Skip whole segments first: an embedded thumbnail has an end marker of its own.
                    var i = 2
                    while (u8(i) == 0xFF && u8(i + 1) != 0xDA) {
                        if (u8(i + 1) == 0xFF) { i++; continue }
                        if (u8(i + 1) == 0xD9) return false
                        i += 2 + (u8(i + 2) shl 8) + u8(i + 3)
                    }
                    if (u8(i) != 0xFF) return false // Not laid out as expected; leave it to the decoder.
                    while (u8(i) != 0xFF || u8(i + 1) != 0xD9) i++
                    false
                }
                b.size >= 8 && u8(0) == 0x89 && String(b, 1, 3, Charsets.ISO_8859_1) == "PNG" -> {
                    var i = 8L
                    var type = ""
                    while (type != "IEND") {
                        val at = i.toInt()
                        val length = (u8(at).toLong() shl 24) or (u8(at + 1).toLong() shl 16) or
                            (u8(at + 2).toLong() shl 8) or u8(at + 3).toLong()
                        type = String(b, at + 4, 4, Charsets.ISO_8859_1)
                        i += 12 + length
                        if (i > b.size) return true
                    }
                    false
                }
                b.size >= 12 && String(b, 0, 4, Charsets.ISO_8859_1) == "RIFF" -> {
                    val size = u8(4).toLong() or (u8(5).toLong() shl 8) or (u8(6).toLong() shl 16) or (u8(7).toLong() shl 24)
                    size + 8 > b.size
                }
                else -> false
            }
        } catch (_: IndexOutOfBoundsException) {
            true
        }
    }

    fun orientationMatrix(orientation: Int): Matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        }
    }

    internal fun compressToJpegBytes(compress: (ByteArrayOutputStream) -> Boolean): ByteArray? {
        val out = ByteArrayOutputStream()
        if (!compress(out)) return null
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /**
     * JPEG bytes, with any transparent areas drawn on white (JPEG has no transparency); null if encoding fails.
     * The quality drops while the picture is over [aim]. One that stays over it is still fine up to the inline limit.
     */
    fun encodeJpeg(bitmap: Bitmap, quality: Int = ImageSendSizing.JPEG_QUALITY, aim: Long = ImageSendSizing.PASSTHROUGH_MAX_BYTES): ByteArray? {
        val opaque = if (bitmap.hasAlpha()) {
            createBitmap(bitmap.width, bitmap.height)
        } else {
            bitmap
        }
        return try {
            if (opaque !== bitmap) {
                Canvas(opaque).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            }
            // Highly textured images can exceed the inline size budget even after resizing.
            // Reuse the same bitmap and lower quality only when necessary.
            var level = quality
            var bytes = compressToJpegBytes { out -> opaque.compress(Bitmap.CompressFormat.JPEG, level, out) }
            while (bytes != null && bytes.size > aim && level > 40) {
                level = (level - 15).coerceAtLeast(40)
                bytes = compressToJpegBytes { out -> opaque.compress(Bitmap.CompressFormat.JPEG, level, out) }
            }
            bytes?.takeIf { it.size <= ImageSendSizing.PASSTHROUGH_MAX_BYTES }
        } finally {
            if (opaque !== bitmap) opaque.recycle()
        }
    }
}
