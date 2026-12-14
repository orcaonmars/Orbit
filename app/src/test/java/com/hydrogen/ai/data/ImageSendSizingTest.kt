package com.hydrogen.ai.data

import com.hydrogen.ai.model.ImageSheetPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Exact boundaries of when a photo is re-encoded before sending, and of the size it is shrunk to. */
class ImageSendSizingTest {

    private fun reencode(
        bytes: Long = 100_000L,
        width: Int = 800,
        height: Int = 600,
        mime: String = "image/jpeg",
        rotated: Boolean = false
    ) = ImageSendSizing.needsReencode(bytes, width, height, mime, rotatedOrFlipped = rotated)

    @Test
    fun constantsStayInLineWithTheGridEdge() {
        assertEquals(ImageSheetPlanner.MAX_EDGE_PX, ImageSendSizing.MAX_EDGE_PX)
        assertEquals(1_568, ImageSendSizing.MAX_EDGE_PX)
        assertEquals(1_500_000L, ImageSendSizing.PASSTHROUGH_MAX_BYTES)
        assertEquals(85, ImageSendSizing.JPEG_QUALITY)
    }

    @Test
    fun byteLimitIsInclusive() {
        assertFalse(reencode(bytes = ImageSendSizing.PASSTHROUGH_MAX_BYTES))
        assertTrue(reencode(bytes = ImageSendSizing.PASSTHROUGH_MAX_BYTES + 1))
    }

    @Test
    fun edgeLimitIsInclusiveOnEitherSide() {
        assertFalse(reencode(width = 1_568, height = 1_568))
        assertTrue(reencode(width = 1_569, height = 10))
        assertTrue(reencode(width = 10, height = 1_569))
    }

    @Test
    fun passthroughTypesAreMatchedWithoutRegardToCase() {
        for (mime in listOf("image/jpeg", "image/jpg", "image/png", "image/webp", "image/gif", "IMAGE/JPEG", "Image/Png")) {
            assertFalse(mime, reencode(mime = mime))
        }
        for (mime in listOf("image/heic", "image/heif", "image/bmp", "image/avif", "", "application/octet-stream")) {
            assertTrue(mime, reencode(mime = mime))
        }
    }

    @Test
    fun anUnreadableSizeAlwaysSendsTheOriginal() {
        assertFalse(reencode(width = 0, height = 600, rotated = true))
        assertFalse(reencode(width = 800, height = 0, mime = "image/heic"))
        assertFalse(reencode(width = -1, height = -1, bytes = 50_000_000L))
    }

    @Test
    fun orientationFlagForcesAReencodeEvenForTinyFiles() {
        assertTrue(reencode(bytes = 1L, width = 1, height = 1, mime = "image/png", rotated = true))
    }

    @Test
    fun fitWithinLeavesUnreadableSizesAlone() {
        assertEquals(0 to 500, ImageSendSizing.fitWithin(0, 500))
        assertEquals(-3 to 10, ImageSendSizing.fitWithin(-3, 10))
        assertEquals(5_000 to 0, ImageSendSizing.fitWithin(5_000, 0))
    }

    @Test
    fun fitWithinKeepsAnImageExactlyAtTheEdge() {
        assertEquals(1_568 to 1_000, ImageSendSizing.fitWithin(1_568, 1_000))
        assertEquals(1_568 to 1_568, ImageSendSizing.fitWithin(1_568, 1_568))
    }

    @Test
    fun fitWithinHonoursACustomEdge() {
        assertEquals(100 to 50, ImageSendSizing.fitWithin(1_000, 500, maxEdge = 100))
        assertEquals(100 to 50, ImageSendSizing.fitWithin(100, 50, maxEdge = 5_000))
    }

    @Test
    fun anExtremePanoramaKeepsAtLeastOnePixelOnItsShortSide() {
        assertEquals(1_000 to 1, ImageSendSizing.fitWithin(20_000, 10, maxEdge = 1_000))
        assertEquals(1 to 1_000, ImageSendSizing.fitWithin(10, 20_000, maxEdge = 1_000))
    }

    @Test
    fun shrunkSizesNeverExceedTheEdge() {
        val sizes = listOf(1_569 to 1_569, 4_032 to 3_024, 3_024 to 4_032, 12_000 to 9_000, 1_600 to 1)
        for ((w, h) in sizes) {
            val (fw, fh) = ImageSendSizing.fitWithin(w, h)
            assertTrue("$w x $h became $fw x $fh", maxOf(fw, fh) <= ImageSendSizing.MAX_EDGE_PX)
            assertTrue("$w x $h became $fw x $fh", fw >= 1 && fh >= 1)
        }
    }
}
