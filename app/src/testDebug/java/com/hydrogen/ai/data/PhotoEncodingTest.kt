package com.hydrogen.ai.data

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PhotoEncodingTest {
    @Test fun narrowScreenshotsStillFitTheSendingEdge() {
        for ((width, height) in listOf(1 to 4_000, 17 to 8_000, 8_000 to 17)) {
            val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val png = ByteArrayOutputStream()
            try {
                assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, png))
            } finally {
                source.recycle()
            }
            val decoded = checkNotNull(AndroidImageCodec.decodeUpright(png.toByteArray(), ImageSendSizing.MAX_EDGE_PX))
            try {
                assertEquals(ImageSendSizing.fitWithin(width, height), decoded.width to decoded.height)
            } finally {
                decoded.recycle()
            }
        }
    }

    @Test fun texturedPhotosAreEncodedWithinBudgetWithoutChangingTheirDimensions() {
        val edge = ImageSendSizing.MAX_EDGE_PX
        val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        val random = Random(7)
        val row = IntArray(edge)
        try {
            for (y in 0 until edge) {
                for (x in row.indices) row[x] = random.nextInt() or 0xff000000.toInt()
                bitmap.setPixels(row, 0, edge, 0, y, edge, 1)
            }
            val encoded = checkNotNull(AndroidImageCodec.encodeJpeg(bitmap))
            assertTrue("Encoded ${encoded.size} bytes", encoded.size <= ImageSendSizing.PASSTHROUGH_MAX_BYTES)
            val dimensions = AndroidImageCodec.bounds(encoded)
            assertEquals(edge, dimensions.width)
            assertEquals(edge, dimensions.height)
        } finally {
            bitmap.recycle()
        }
    }
}
