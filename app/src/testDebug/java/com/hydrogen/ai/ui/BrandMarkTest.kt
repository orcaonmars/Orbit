package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Path
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.R
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitAccents
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitPalettes
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** One logo everywhere: the C with its tail, and a flat dot in the opening. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class BrandMarkTest {
    @get:Rule val compose = createNamedComposeRule()

    private val root = File("..").takeIf { File(it, "fastlane").isDirectory } ?: File(".")
    private val res = File(root, "app/src/main/res")
    private val ring = "M54 33.5A20.5 20.5 0 1 0 74.5 54"

    @Test fun everyVectorCopyHasTheSameShapesAndAFlatDot() {
        val copies = listOf("drawable/ic_launcher_foreground", "drawable/ic_launcher_monochrome", "drawable/ic_orbit_glyph",
            "drawable/ic_splash_mark_art", "drawable/ic_splash_mark_paper_art").associateWith { File(res, "$it.xml").readText() }
        for ((name, xml) in copies) {
            assertTrue("$name has another tail", MARK_TAIL in xml)
            assertTrue("$name has another ring", ring in xml)
            val dot = Regex("<path\\s[^>]*android:pathData=\"M68\\.5 [^>]*>").findAll(xml).single().value
            val dotColour = when (name) {
                "drawable/ic_launcher_monochrome", "drawable/ic_orbit_glyph" -> "#FFFFFFFF"
                "drawable/ic_splash_mark_paper_art" -> "@color/orbit_mark_paper_dot"
                else -> "@color/orbit_mark_dot"
            }
            assertTrue("The dot in $name must be $dotColour: $dot", "android:fillColor=\"$dotColour\"" in dot)
            assertFalse("$name must be flat", "gradient" in xml)
        }
        assertFalse("The launcher tile must be flat", "gradient" in File(res, "drawable/ic_launcher_background.xml").readText())
        val page = File(root, "docs/site/mark.svg").readText()
        assertTrue(MARK_TAIL in page && ring in page)
        assertTrue("The page's dot must be the default accent",
            "<circle cx=\"68.5\" cy=\"39.5\" r=\"6.5\" fill=\"#${hex(R.color.orbit_mark_dot)}\"/>" in page)
        assertEquals("The page's mark", 2, Regex("\"#${hex(R.color.orbit_mark)}\"").findAll(page).count())
    }

    private fun hex(id: Int) = Integer.toHexString(RuntimeEnvironment.getApplication().getColor(id)).takeLast(6)

    @Test fun theLogoOutsideTheAppUsesTheAppsColours() {
        fun Color.hex() = Integer.toHexString(toArgb()).takeLast(6)
        assertEquals(OrbitPalettes.Night.text.hex(), hex(R.color.orbit_mark))
        assertEquals(OrbitAccents.Default.nightAccent.hex(), hex(R.color.orbit_mark_dot))
        assertEquals(OrbitPalettes.Paper.text.hex(), hex(R.color.orbit_mark_paper))
        assertEquals(OrbitAccents.Default.paperAccent.hex(), hex(R.color.orbit_mark_paper_dot))
        assertEquals(OrbitPalettes.Night.bg.hex(), hex(R.color.orbit_night_background))
    }

    @Test fun notificationsUseTheMark() {
        val sources = File(root, "app/src/main/java").walkTopDown().filter { it.extension == "kt" }
            .flatMap { it.readLines() }.filter { ".setSmallIcon(" in it }.toList()
        assertEquals(5, sources.size)
        for (line in sources) assertTrue(line, "R.drawable.ic_orbit_glyph" in line)
    }

    /**
     * The store icons are the launcher icon's visible 72 dp with rounded corners. To write them again after a change,
     * run this test with ORBIT_WRITE_ICONS=1 in the environment.
     */
    @Test fun storeIconsMatchTheLauncherIcon() {
        val expected = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val context = RuntimeEnvironment.getApplication()
        Canvas(expected).apply {
            clipPath(Path().apply { addRoundRect(0f, 0f, 512f, 512f, 44f, 44f, Path.Direction.CW) })
            for (layer in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
                context.getDrawable(layer)!!.apply { setBounds(-128, -128, 640, 640) }.draw(this)
            }
        }
        for (language in listOf("en-US", "zh-CN")) {
            val file = File(root, "fastlane/metadata/android/$language/images/icon.png")
            if (System.getenv("ORBIT_WRITE_ICONS") == "1") {
                file.outputStream().use { expected.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val actual = BitmapFactory.decodeFile(file.path)
            assertEquals(512, actual.width)
            assertEquals(512, actual.height)
            var off = 0L
            for (x in 0 until 512 step 2) for (y in 0 until 512 step 2) {
                val a = expected.getPixel(x, y)
                val b = actual.getPixel(x, y)
                if (listOf(0, 8, 16, 24).any { abs((a shr it and 255) - (b shr it and 255)) > 24 }) off++
            }
            // Edges may be smoothed a little differently on another computer.
            assertTrue("$language differs in $off of 65536 places", off < 330)
        }
    }

    @Test fun repliesShowTheOpenMarkAndADotOnATiltedOrbitWhileWorking() {
        val spinning = mutableStateOf(false)
        val reduced = mutableStateOf(false)
        lateinit var view: android.view.View
        compose.atLargeType {
            view = LocalView.current
            CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = reduced.value)) {
                Box(Modifier.testTag("mark").background(Color.Black).size(240.dp)) {
                    OrbitIndicator(spinning.value, size = 240.dp, ringColor = Color.White, dotColor = Color.Red)
                }
            }
        }
        fun pixel(x: Float, y: Float): Int {
            val bounds = compose.onNodeWithTag("mark").fetchSemanticsNode().boundsInRoot
            return compose.runOnIdle {
                val pixels = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(pixels))
                pixels.getPixel((bounds.center.x + x * bounds.width).toInt(), (bounds.center.y + y * bounds.width).toInt())
            }
        }
        /** The colour on the mark's own ring, [degrees] clockwise from 3 o'clock. */
        fun at(degrees: Float): Int {
            val turn = Math.toRadians(degrees.toDouble())
            return pixel((20.5 / 60 * cos(turn)).toFloat(), (20.5 / 60 * sin(turn)).toFloat())
        }
        /** The colour on the thinking orbit, where its dot is at [degrees]. */
        fun onOrbit(degrees: Float): Int {
            val turn = Math.toRadians(degrees.toDouble())
            val tilt = Math.toRadians(ORBIT_TILT.toDouble())
            val x = 0.4 * cos(turn)
            val y = 0.4 * ORBIT_FLATNESS * sin(turn)
            return pixel((x * cos(tilt) - y * sin(tilt)).toFloat(), (x * sin(tilt) + y * cos(tilt)).toFloat())
        }
        val dot = Color.Red.toArgb()
        val gap = Color.Black.toArgb()
        fun checkAtRest() {
            assertEquals(dot, at(REST_DEGREES))
            // The old ring was closed here, on both sides of the dot.
            assertEquals(gap, at(REST_DEGREES - 24.5f))
            assertEquals(gap, at(REST_DEGREES + 24.5f))
            for (degrees in listOf(5f, 90f, 180f, 265f)) assertEquals(Color.White.toArgb(), at(degrees))
        }
        checkAtRest()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { spinning.value = true; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(500)
        // 500 of 1200 ms round the orbit, and the mark is gone.
        assertEquals(gap, at(90f))
        assertFalse("The dot did not move", onOrbit(REST_DEGREES) == dot)
        assertTrue("The dot is not on its orbit", (0 until 360 step 5).any { onOrbit(it.toFloat()) == dot })
        compose.runOnUiThread { reduced.value = true; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(100)
        compose.mainClock.autoAdvance = true
        assertEquals("With reduced motion the dot stays still on its orbit", dot, onOrbit(REST_DEGREES))
        compose.runOnUiThread { spinning.value = false; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        checkAtRest()
    }
}
