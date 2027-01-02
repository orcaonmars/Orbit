package com.hydrogen.ai.data

import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.ImageSheetPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Anthropic refuses a request with more than 20 images if any of them is over 3,000 pixels on either side. Every
 * photo and grid Pagoda sends is shrunk to its sending edge first, so these lock that edge under the limit.
 * (A photo whose size can't be read isn't sent at all; ImagePayloadLoaderTest covers that.)
 */
class ManyPhotoRequestSizeTest {

    @Test fun theSendingEdgeIsWithinTheManyImageLimit() {
        assertTrue(ImageSendSizing.MAX_EDGE_PX <= ImageLimits.MANY_IMAGES_MAX_EDGE_PX)
        assertTrue(ImageSheetPlanner.MAX_EDGE_PX <= ImageLimits.MANY_IMAGES_MAX_EDGE_PX)
    }

    @Test fun smallFilesOverTheEdgeAreShrunkToo() {
        // A tiny PNG can still be very wide; file size alone never lets a photo skip shrinking.
        assertTrue(ImageSendSizing.needsReencode(50_000, 3_001, 100, "image/png", rotatedOrFlipped = false))
        assertTrue(ImageSendSizing.needsReencode(80_000, 100, 8_000, "image/webp", rotatedOrFlipped = false))
        assertTrue(ImageSendSizing.needsReencode(400_000, 1_569, 1_569, "image/jpeg", rotatedOrFlipped = false))
        assertTrue(ImageSendSizing.needsReencode(900_000, 6_000, 6_000, "image/gif", rotatedOrFlipped = false))
        // Already within the edge and small: sent as it is, pixel for pixel.
        assertFalse(ImageSendSizing.needsReencode(400_000, 1_568, 1_176, "image/jpeg", rotatedOrFlipped = false))
    }

    @Test fun shrinkingAlwaysLandsWithinTheEdge() {
        for ((w, h) in listOf(8_000 to 6_000, 3_001 to 3_001, 12_000 to 900, 900 to 12_000, 1_569 to 2)) {
            val (fw, fh) = ImageSendSizing.fitWithin(w, h)
            assertTrue("$w x $h became $fw x $fh", maxOf(fw, fh) <= ImageSendSizing.MAX_EDGE_PX)
        }
        assertEquals(1_568 to 1_176, ImageSendSizing.fitWithin(8_000, 6_000))
    }

    @Test fun everyGridFitsWithinTheEdge() {
        for (count in 1..9) {
            val layout = ImageSheetPlanner.layout(count)
            assertTrue("grid of $count", maxOf(layout.width, layout.height) <= ImageLimits.MANY_IMAGES_MAX_EDGE_PX)
            assertTrue("grid of $count", maxOf(layout.width, layout.height) <= ImageSheetPlanner.MAX_EDGE_PX)
        }
    }
}
