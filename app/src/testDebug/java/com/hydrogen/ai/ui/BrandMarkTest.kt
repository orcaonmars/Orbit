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
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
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

/** One logo everywhere: the drawings in docs/brand/source, a tilted orbit with a flat dot in its gap. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class BrandMarkTest {
    @get:Rule val compose = createNamedComposeRule()

    private val root = File("..").takeIf { File(it, "fastlane").isDirectory } ?: File(".")
    private val res = File(root, "app/src/main/res")

    /** A drawing in docs/brand/source: its orbit, the width of the line, and the dot. */
    private class Master(val orbit: String, val line: String, val x: Float, val y: Float, val radius: Float) {
        /** The dot as Android vectors draw it, from its top round to the bottom and back. */
        val dotPath: String
            get() {
                fun Float.short() = "%.2f".format(Locale.ROOT, this).trimEnd('0').trimEnd('.')
                val r = radius.short()
                return "M${x.short()} ${(y - radius).short()}A$r $r 0 0 1 ${x.short()} ${(y + radius).short()}" +
                    "A$r $r 0 0 1 ${x.short()} ${(y - radius).short()}Z"
            }
    }

    private fun master(name: String): Master {
        val svg = File(root, "docs/brand/source/$name.svg").readText()
        fun value(pattern: String) = Regex(pattern).findAll(svg).single().groupValues[1]
        return Master(value(" d=\"([^\"]+)\""), value("stroke-width=\"([^\"]+)\""),
            value("cx=\"([^\"]+)\"").toFloat(), value("cy=\"([^\"]+)\"").toFloat(), value(" r=\"([^\"]+)\"").toFloat())
    }

    @Test fun everyCopyIsAMasterDrawingWithAFlatDot() {
        val app = master("app")
        val micro = master("micro")
        assertEquals(app.orbit, MARK_ORBIT)
        assertEquals(micro.orbit, SMALL_MARK_ORBIT)
        val copies = mapOf("ic_launcher_foreground" to "@color/orbit_mark", "ic_launcher_monochrome" to "#FFFFFFFF",
            "ic_orbit_glyph" to "#FFFFFFFF", "ic_splash_mark_art" to "@color/orbit_mark",
            "ic_splash_mark_paper_art" to "@color/orbit_mark_paper")
        for ((name, colour) in copies) {
            val xml = File(res, "drawable/$name.xml").readText()
            val drawing = if (name == "ic_orbit_glyph") micro else app
            val (orbit, dot) = Regex("<path\\s[^>]*>").findAll(xml).map { it.value }.toList().also { assertEquals(name, 2, it.size) }
            assertTrue("$name has another orbit: $orbit", "android:pathData=\"${drawing.orbit}\"" in orbit)
            assertTrue("$name has another line: $orbit", "android:strokeWidth=\"${drawing.line}\"" in orbit)
            assertTrue("The line in $name must be $colour: $orbit", "android:strokeColor=\"$colour\"" in orbit)
            assertTrue("$name has another dot: $dot", "android:pathData=\"${drawing.dotPath}\"" in dot)
            val dotColour = if (colour.startsWith("@")) "${colour}_dot" else colour
            assertTrue("The dot in $name must be $dotColour: $dot", "android:fillColor=\"$dotColour\"" in dot)
            assertFalse("$name must be flat", "gradient" in xml)
        }
        assertFalse("The launcher tile must be flat", "gradient" in File(res, "drawable/ic_launcher_background.xml").readText())
        val shapes = Regex("<(path|circle) [^>]+>")
        val drawn = shapes.findAll(File(root, "docs/brand/source/app.svg").readText()).map { it.value }.toList()
        assertEquals("The page's mark", drawn, shapes.findAll(File(root, "docs/site/mark.svg").readText()).map { it.value }.toList())
        assertTrue("The orbit has the logo's colour", "#${hex(R.color.orbit_mark)}".uppercase() in drawn[0])
        assertTrue("The dot has the default accent", "#${hex(R.color.orbit_mark_dot)}".uppercase() in drawn[1])
    }

    @Test fun theLauncherMarkStaysInTheSafeZone() {
        val bitmap = Bitmap.createBitmap(1080, 1080, Bitmap.Config.ARGB_8888)
        RuntimeEnvironment.getApplication().getDrawable(R.drawable.ic_launcher_foreground)!!
            .apply { setBounds(0, 0, 1080, 1080) }.draw(Canvas(bitmap))
        var drawn = 0
        for (x in 0 until 1080 step 2) for (y in 0 until 1080 step 2) if (bitmap.getPixel(x, y) ushr 24 > 8) {
            drawn++
            val far = hypot(x - 540f, y - 540f)
            assertTrue("Something is drawn $far tenths of a dp from the middle", far <= 330f)
        }
        assertTrue(drawn > 5000)
        assertEquals("Nothing in the middle", 0, bitmap.getPixel(540, 540) ushr 24)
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

    @Test fun repliesShowTheMarkAndADotOnATiltedOrbitWhileWorking() {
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
        /** A point of a tilted ellipse, [degrees] clockwise from its right end. */
        fun onEllipse(a: Double, b: Double, degrees: Float): Int {
            val turn = Math.toRadians(degrees.toDouble())
            val tilt = Math.toRadians(ORBIT_TILT.toDouble())
            val x = a * cos(turn)
            val y = b * sin(turn)
            return pixel((x * cos(tilt) - y * sin(tilt)).toFloat(), (x * sin(tilt) + y * cos(tilt)).toFloat())
        }
        /** The colour on the mark's own orbit. */
        fun at(degrees: Float) = onEllipse(30 / 60.0, 12.5 / 60, degrees)
        /** The colour on the thinking orbit, where its dot is at [degrees]. */
        fun onOrbit(degrees: Float) = onEllipse(0.4, 0.4 * ORBIT_FLATNESS, degrees)
        val dot = Color.Red.toArgb()
        val gap = Color.Black.toArgb()
        fun checkAtRest() {
            assertEquals(dot, at(REST_DEGREES))
            // The gap on both sides of the dot.
            assertEquals(gap, at(REST_DEGREES - 23f))
            assertEquals(gap, at(REST_DEGREES + 23f))
            for (degrees in listOf(0f, 60f, 120f, 180f, 230f)) assertEquals(Color.White.toArgb(), at(degrees))
        }
        checkAtRest()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { spinning.value = true; androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() }
        compose.mainClock.advanceTimeBy(500)
        // 500 of 1200 ms round the orbit, and the mark is gone.
        assertEquals(gap, at(180f))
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
