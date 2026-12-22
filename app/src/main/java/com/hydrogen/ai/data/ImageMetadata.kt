package com.hydrogen.ai.data

import java.io.ByteArrayOutputStream

/**
 * Leaves out what a camera or editor wrote next to the picture: place, time, device, author, captions and embedded
 * extras such as a motion clip. Photos sent as they are would carry it along; re-encoded photos already lose it.
 * The picture data itself is copied byte for byte, and so are the color profile and the format's own headers.
 */
internal object ImageMetadata {

    /** [bytes] without metadata, unchanged for a format it doesn't handle, or null when the file can't be followed. */
    fun strip(bytes: ByteArray): ByteArray? = when {
        bytes.startsWith(JPEG) -> guarded { jpeg(bytes) }
        bytes.startsWith(PNG) -> guarded { png(bytes) }
        bytes.size >= 12 && bytes.ascii(0, 4) == "RIFF" && bytes.ascii(8, 4) == "WEBP" -> guarded { webp(bytes) }
        bytes.startsWith(GIF) -> guarded { gif(bytes) }
        else -> bytes
    }

    private inline fun guarded(block: () -> ByteArray?): ByteArray? = try {
        block()
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    private fun jpeg(b: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(b.size)
        out.write(b, 0, 2)
        var i = 2
        while (true) {
            if (b.u8(i) != 0xFF) return null
            while (b.u8(i + 1) == 0xFF) i++
            val marker = b.u8(i + 1)
            if (marker == END) {
                // Anything after the end is not part of this picture: a motion clip or a second image.
                out.write(b, i, 2)
                return out.toByteArray()
            }
            val length = (b.u8(i + 2) shl 8) or b.u8(i + 3)
            if (length < 2) return null
            var next = i + 2 + length
            if (next > b.size) return null
            if (marker == SCAN) {
                // The compressed picture runs to the next real marker; FF00 and restart markers belong to it.
                while (b.u8(next) != 0xFF || b.u8(next + 1) == 0 || b.u8(next + 1) in 0xD0..0xD7) next++
            }
            if (keepsSegment(b, marker, i + 4, length - 2)) out.write(b, i, next - i)
            i = next
        }
    }

    private fun keepsSegment(b: ByteArray, marker: Int, start: Int, length: Int): Boolean = when (marker) {
        COMMENT -> false
        // APP2 also holds an index of extra pictures in the file. Only the color profile is about this one.
        0xE2 -> length >= ICC.length && b.ascii(start, ICC.length) == ICC
        0xE0, 0xEE -> true // JFIF, and Adobe's color transform, which decoding needs.
        in 0xE1..0xEF -> false
        else -> true
    }

    private fun png(b: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(b.size)
        out.write(b, 0, PNG.size)
        var i = PNG.size
        while (true) {
            val length = (b.u8(i) shl 24) or (b.u8(i + 1) shl 16) or (b.u8(i + 2) shl 8) or b.u8(i + 3)
            if (length < 0 || length > b.size - i - 12) return null
            val type = b.ascii(i + 4, 4)
            val size = length + 12
            if (type !in PNG_METADATA) out.write(b, i, size)
            i += size
            if (type == "IEND") return out.toByteArray()
        }
    }

    private fun webp(b: ByteArray): ByteArray? {
        val end = 8L + b.littleEndian(4)
        if (end > b.size || end < 12) return null
        val out = ByteArrayOutputStream(b.size)
        out.write(b, 0, 12)
        var flagsAt = -1
        var i = 12
        while (i < end) {
            val length = b.littleEndian(i + 4)
            val size = 8 + length + (length and 1L)
            if (i + size > end) return null
            val type = b.ascii(i, 4)
            if (type == "VP8X" && length > 0) flagsAt = out.size() + 8
            if (type !in WEBP_METADATA) out.write(b, i, size.toInt())
            i += size.toInt()
        }
        val result = out.toByteArray()
        // The header's flags say which optional parts follow, so they must not promise the removed ones.
        if (flagsAt >= 0) result[flagsAt] = (result.u8(flagsAt) and WEBP_METADATA_FLAGS.inv()).toByte()
        val riffSize = result.size - 8
        for (n in 0..3) result[4 + n] = (riffSize ushr (8 * n)).toByte()
        return result
    }

    /**
     * Frames, their timing and the colour tables are copied. Comments and application blocks (XMP, editor data) are
     * not, except for how often the animation repeats.
     */
    private fun gif(b: ByteArray): ByteArray? {
        val version = b.ascii(3, 3)
        if (version != "87a" && version != "89a") return null
        val out = ByteArrayOutputStream(b.size)
        var i = 13 + colorTable(b.u8(10))
        if (i > b.size) return null
        out.write(b, 0, i)
        while (true) {
            // Some encoders leave out the end marker, or put stray zeros between blocks.
            if (i == b.size || b.u8(i) == 0x3B) {
                out.write(0x3B)
                return out.toByteArray()
            }
            val start = i
            when (b.u8(i)) {
                0x00 -> i++
                0x2C -> {
                    // A frame: position, its own colours, code size, then the compressed picture.
                    i = subBlocksEnd(b, i + 10 + colorTable(b.u8(i + 9)) + 1)
                    out.write(b, start, i - start)
                }
                0x21 -> {
                    val label = b.u8(i + 1)
                    i = subBlocksEnd(b, i + 2)
                    when {
                        // Timing and transparency, and text drawn as part of the picture.
                        label == 0xF9 || label == 0x01 -> out.write(b, start, i - start)
                        label == 0xFF && isLoopCount(b, start) -> {
                            out.write(b, start, 18)
                            out.write(0)
                        }
                    }
                }
                else -> return null
            }
        }
    }

    /** Only the repeat count is kept, so nothing else can ride along in the same block. */
    private fun isLoopCount(b: ByteArray, at: Int): Boolean =
        b.u8(at + 2) == 11 && b.ascii(at + 3, 11) in GIF_LOOP && b.u8(at + 14) == 3 && b.u8(at + 15) == 1

    private fun colorTable(flags: Int): Int = if (flags and 0x80 == 0) 0 else 3 shl ((flags and 7) + 1)

    /** Data comes in pieces of up to 255 bytes; an empty piece ends it. */
    private fun subBlocksEnd(b: ByteArray, from: Int): Int {
        var i = from
        while (b.u8(i) != 0) i += 1 + b.u8(i)
        return i + 1
    }

    private fun ByteArray.u8(at: Int): Int = this[at].toInt() and 0xFF
    private fun ByteArray.ascii(at: Int, length: Int): String = String(this, at, length, Charsets.ISO_8859_1)
    private fun ByteArray.littleEndian(at: Int): Long =
        u8(at).toLong() or (u8(at + 1).toLong() shl 8) or (u8(at + 2).toLong() shl 16) or (u8(at + 3).toLong() shl 24)
    private fun ByteArray.startsWith(prefix: ByteArray): Boolean =
        size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }

    private val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private val GIF = byteArrayOf(0x47, 0x49, 0x46, 0x38)
    private val GIF_LOOP = setOf("NETSCAPE2.0", "ANIMEXTS1.0")
    private const val END = 0xD9
    private const val SCAN = 0xDA
    private const val COMMENT = 0xFE
    private const val ICC = "ICC_PROFILE\u0000"
    private val PNG_METADATA = setOf("eXIf", "tEXt", "zTXt", "iTXt", "tIME")
    private val WEBP_METADATA = setOf("EXIF", "XMP ")
    private const val WEBP_METADATA_FLAGS = 0x08 or 0x04
}
