package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.model.ContrastPolicy
import com.hydrogen.ai.ui.components.OrbitSearchField
import com.hydrogen.ai.ui.components.OrbitTextField
import com.hydrogen.ai.ui.theme.OrbitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-night-mdpi")
class NightFieldContrastTest {
    @get:Rule val compose = createComposeRule()

    @Test fun launchAndContentAgreeAndInputBoundariesStandOut() {
        lateinit var host: View
        compose.atLargeType {
            host = LocalView.current
            val palette = OrbitTheme.colors
            assertEquals(LocalContext.current.getColor(R.color.orbit_night_background), palette.bg.toArgb())
            Column(Modifier.fillMaxSize().background(palette.bg).padding(OrbitTheme.space.l)) {
                OrbitTextField("", {}, "Name", Modifier.testTag("form"))
                OrbitSearchField("", {}, "Search", "Clear", Modifier.testTag("search"))
                OrbitSearchField(TextFieldValue(), {}, "Find", "Clear", Modifier.testTag("composing"))
            }
        }
        // Draw the Compose host directly: the JVM has no display to service PixelCopy requests.
        val image = compose.runOnIdle {
            Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }
        }
        try {
            for (tag in listOf("form", "search", "composing")) {
                val bounds = compose.onNodeWithTag(tag).assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
                // Compare the straight left edge to the interior, before either label or search icon.
                val x = bounds.left.toInt()
                val y = bounds.center.y.toInt()
                val inside = image.getPixel(x + 5, y)
                val ratio = (0..2).maxOf { dx -> ContrastPolicy.contrastRatio(image.getPixel(x + dx, y), inside) }
                assertTrue("$tag boundary must reach 3:1, measured $ratio", ratio >= 3.0)
            }
        } finally {
            image.recycle()
        }
    }
}
