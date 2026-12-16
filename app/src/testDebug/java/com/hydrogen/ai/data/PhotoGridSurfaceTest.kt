package com.hydrogen.ai.data

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PhotoGridSurfaceTest {
    @Test fun opaqueGridEncodesWithoutAnExtraFlatteningCopy() {
        lateinit var drawn: Bitmap
        lateinit var owner: Canvas
        val bytes = withPhotoGrid(128, 128) { canvas, grid ->
            owner = canvas
            drawn = grid
            assertFalse(grid.hasAlpha())
            canvas.drawColor(Color.WHITE)
            AndroidImageCodec.encodeJpeg(grid)
        }
        assertNotNull(bytes)
        assertEquals(0, owner.width)
        assertTrue(drawn.isRecycled)
    }

    @Test fun stopReleasesTheSurfaceBeforeTheNextPart() {
        lateinit var drawn: Bitmap
        lateinit var owner: Canvas
        assertThrows(CancellationException::class.java) {
            withPhotoGrid(64, 64) { canvas, grid ->
                owner = canvas
                drawn = grid
                throw CancellationException("Stopped")
            }
        }
        assertEquals(0, owner.width)
        assertTrue(drawn.isRecycled)
    }
}
