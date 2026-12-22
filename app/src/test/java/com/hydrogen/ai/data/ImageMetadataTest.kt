package com.hydrogen.ai.data

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Synthetic files only: every "secret" below is made up. */
class ImageMetadataTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun join(vararg parts: ByteArray) = ByteArrayOutputStream().apply { parts.forEach(::write) }.toByteArray()
    private fun text(value: String) = value.toByteArray(Charsets.ISO_8859_1)
    private fun ByteArray.has(value: String) = String(this, Charsets.ISO_8859_1).contains(value)

    private fun segment(marker: Int, data: ByteArray) =
        join(bytes(0xFF, marker, (data.size + 2) shr 8, (data.size + 2) and 0xFF), data)

    private val start = bytes(0xFF, 0xD8)
    private val end = bytes(0xFF, 0xD9)
    private val jfif = segment(0xE0, text("JFIF\u0000"))
    private val color = segment(0xE2, text("ICC_PROFILE\u0000profile"))
    private val adobe = segment(0xEE, text("Adobe"))
    private val tables = segment(0xDB, bytes(1, 2, 3))
    // FF00, a restart marker and an ordinary FF inside the compressed picture are not segment boundaries.
    private val scan = join(segment(0xDA, bytes(1, 0)), bytes(7, 0xFF, 0, 8, 0xFF, 0xD0, 9))
    private val exif = segment(0xE1, text("Exif\u0000\u0000GPS 12.34 DEMO-CAMERA"))

    @Test fun jpegKeepsThePictureAndColorsButNoMetadata() {
        val raw = join(start, jfif, exif, color, segment(0xE2, text("MPF\u0000index")), segment(0xED, text("DEMO-AUTHOR")),
            segment(0xFE, text("DEMO-COMMENT")), adobe, tables, scan, tables, scan, end, text("DEMO-MOTION-CLIP"))
        assertArrayEquals(join(start, jfif, color, adobe, tables, scan, tables, scan, end), ImageMetadata.strip(raw))
    }

    @Test fun pngDropsTextTimeAndExif() {
        fun chunk(type: String, data: ByteArray) =
            join(bytes(0, 0, data.size shr 8, data.size and 0xFF), text(type), data, bytes(1, 2, 3, 4))
        val head = bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val picture = arrayOf(chunk("IHDR", ByteArray(13)), chunk("iCCP", text("profile")), chunk("IDAT", bytes(5, 6)))
        val raw = join(head, *picture, chunk("tEXt", text("DEMO-AUTHOR")), chunk("eXIf", text("GPS")),
            chunk("iTXt", text("DEMO")), chunk("zTXt", text("DEMO")), chunk("tIME", ByteArray(7)),
            chunk("IEND", ByteArray(0)), text("DEMO-TRAILER"))
        assertArrayEquals(join(head, *picture, chunk("IEND", ByteArray(0))), ImageMetadata.strip(raw))
    }

    @Test fun webpDropsItsMetadataAndCorrectsTheHeader() {
        fun size(n: Int) = bytes(n and 0xFF, n shr 8, 0, 0)
        fun chunk(type: String, data: ByteArray) =
            join(text(type), size(data.size), data, ByteArray(data.size and 1))
        fun file(vararg chunks: ByteArray) = join(*chunks).let { join(text("RIFF"), size(it.size + 4), text("WEBP"), it) }
        fun header(flags: Int) = chunk("VP8X", bytes(flags, 0, 0, 0, 1, 0, 0, 1, 0, 0))
        val raw = file(header(0x2C), chunk("ICCP", text("abc")), chunk("VP8 ", bytes(1, 2, 3)),
            chunk("EXIF", text("GPS")), chunk("XMP ", text("DEMO-AUTHOR")))
        assertArrayEquals(file(header(0x20), chunk("ICCP", text("abc")), chunk("VP8 ", bytes(1, 2, 3))),
            ImageMetadata.strip(raw))
    }

    @Test fun damagedFilesAreRefusedAndOtherFormatsAreLeftAlone() {
        val whole = join(start, exif, tables, scan, end)
        for (length in 3 until whole.size) assertNull("cut at $length", ImageMetadata.strip(whole.copyOf(length)))
        val other = text("BM not handled here")
        assertSame(other, ImageMetadata.strip(other))
    }

    private fun pieces(vararg data: ByteArray) = join(*data.map { join(bytes(it.size), it) }.toTypedArray(), bytes(0))
    private val loop = join(bytes(0x21, 0xFF), pieces(text("NETSCAPE2.0"), bytes(1, 0, 0)))
    private val gifHead = join(text("GIF89a"), bytes(1, 0, 1, 0, 0x80, 0, 0), ByteArray(6) { 9 })
    private val timing = bytes(0x21, 0xF9, 4, 4, 10, 0, 0, 0)
    // The second frame has its own colours, and picture data that looks like an extension and an end marker.
    private val frame = join(bytes(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2), pieces(bytes(0x4C, 1)))
    private val frame2 = join(bytes(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, 0x81), ByteArray(12) { 3 }, bytes(2), pieces(bytes(0x21, 0xFE, 0x3B), bytes(7)))

    @Test fun gifKeepsItsFramesTimingAndLoopOnly() {
        val comment = join(bytes(0x21, 0xFE), pieces(text("DEMO-COMMENT")))
        // XMP is stored without piece lengths and ends in a run that leads any reader to its end.
        val xmp = join(bytes(0x21, 0xFF, 11), text("XMP DataXMP"), text("<x>DEMO-AUTHOR</x>"),
            bytes(1), ByteArray(256) { (255 - it).toByte() }, bytes(0))
        val editor = join(bytes(0x21, 0xFF), pieces(text("DEMOEDIT1.0"), text("DEMO-PLACE")))
        val clean = join(gifHead, loop, timing, frame, timing, frame2, bytes(0x3B))
        val raw = join(gifHead, comment, loop, xmp, timing, comment, frame, editor, timing, frame2, bytes(0x3B), text("DEMO-TRAILER"))
        assertArrayEquals(clean, ImageMetadata.strip(raw))
        assertArrayEquals("already clean", clean, ImageMetadata.strip(clean))
        assertArrayEquals("no end marker", clean, ImageMetadata.strip(clean.copyOf(clean.size - 1)))
        val stuffed = join(bytes(0x21, 0xFF), pieces(text("NETSCAPE2.0"), bytes(1, 0, 0), text("DEMO-HIDDEN")))
        assertArrayEquals(join(gifHead, loop, frame, bytes(0x3B)), ImageMetadata.strip(join(gifHead, stuffed, frame, bytes(0x3B))))
        assertNull("cut inside a frame", ImageMetadata.strip(join(gifHead, frame.copyOf(frame.size - 2))))
    }

    @Test fun whatIsSentHasNoMetadataEvenWhenTheFileCannotBeCleaned() {
        val raw = join(start, exif, tables, scan, end)
        fun sent(file: ByteArray): ByteArray {
            var result = ByteArray(0)
            val load = prepareImagePayload(file, "image/jpeg", 10, 10, needsReencode = { false },
                reencodeToJpeg = { text("RE-ENCODED") }, encodeBase64 = { result = it; "" })
            assertEquals(result.size.toLong(), (load as ImageLoadResult.Success).payload.sizeBytes)
            return result
        }
        assertFalse(sent(raw).has("GPS"))
        assertArrayEquals(text("RE-ENCODED"), sent(raw.copyOf(raw.size - 2)))
    }
}
