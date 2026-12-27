package com.hydrogen.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The native loader reads ICU data out of the staged SDK. Exercise it without a screen or a provider. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayoutSdkTest {
    @Test fun nativeGraphicsStartFromTheCheckoutPath() {
        val image = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        try {
            Canvas(image).drawColor(Color.BLUE)
            assertEquals(Color.BLUE, image.getPixel(1, 1))
        } finally {
            image.recycle()
        }
    }
}
