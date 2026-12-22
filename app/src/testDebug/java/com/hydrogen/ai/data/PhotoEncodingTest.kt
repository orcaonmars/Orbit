package com.hydrogen.ai.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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

    @Test fun realPicturesKeepEveryPixelWhenTheirMetadataIsLeftOut() {
        val source = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        for (y in 0 until 30) for (x in 0 until 40) source.setPixel(x, y, 0xff000000.toInt() or (x * 6 shl 16) or (y * 8 shl 8) or 90)
        val note = "Exif\u0000\u0000DEMO-PLACE".toByteArray()
        for (format in listOf(Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.WEBP_LOSSY)) {
            val raw = ByteArrayOutputStream().also { assertTrue(source.compress(format, 90, it)) }.toByteArray()
            val tagged = if (format == Bitmap.CompressFormat.JPEG) {
                raw.copyOf(2) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, (note.size + 2).toByte()) + note + raw.drop(2)
            } else raw
            val clean = checkNotNull(ImageMetadata.strip(tagged)) { "$format" }
            assertTrue("$format", !String(clean, Charsets.ISO_8859_1).contains("DEMO-PLACE"))
            val before = BitmapFactory.decodeByteArray(tagged, 0, tagged.size)
            val after = BitmapFactory.decodeByteArray(clean, 0, clean.size)
            assertTrue("$format", before.sameAs(after))
            before.recycle()
            after.recycle()
        }
        source.recycle()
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
