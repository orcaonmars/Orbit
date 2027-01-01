package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.ui.math.MathDrawings
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Formulas in a reply, drawn for real in both themes and at 200% text. With ORBIT_CAPTURE_DIR set the pictures are kept
 * in its `math` folder.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h720dp-xhdpi")
class MathReplyTest {
    @get:Rule val compose = createNamedComposeRule()
    private val usual = MathDrawings.mainThreadNanos

    @Before fun drawEverythingAtOnce() { MathDrawings.mainThreadNanos = Long.MAX_VALUE / 4 }
    @After fun restore() { MathDrawings.mainThreadNanos = usual }

    private fun show(reply: String, dark: Boolean, scale: Float = 1f): Bitmap {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                Surface(Modifier.fillMaxSize(), color = OrbitTheme.colors.bg, contentColor = OrbitTheme.colors.text) {
                    Box(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) { MarkdownMessage(reply) }
                }
            }
        }
        compose.waitForIdle()
        val view = (compose.onNode(isRoot()).fetchSemanticsNode().root as ViewRootForTest).view.rootView
        return compose.runOnIdle { Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) } }
    }

    private fun keep(picture: Bitmap, name: String) {
        val folder = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "math").apply { mkdirs() } } ?: return
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Pixels that stand out from the page. */
    private fun ink(picture: Bitmap): Int {
        val page = picture.getPixel(2, 2)
        var count = 0
        for (y in 0 until picture.height) for (x in 0 until picture.width) {
            val pixel = picture.getPixel(x, y)
            if (kotlin.math.abs(Color.green(pixel) - Color.green(page)) > 60) count++
        }
        return count
    }

    @Test fun formulasAreDrawnOnPaper() {
        val picture = show(REPLY, dark = false)
        keep(picture, "reply-light")
        assertTrue(ink(picture) > 5_000)
    }

    @Test fun formulasAreDrawnAtNight() {
        val picture = show(REPLY, dark = true)
        keep(picture, "reply-dark")
        assertTrue(ink(picture) > 5_000)
    }

    @Test fun formulasGrowWithTheTextAndStillFit() {
        val picture = show(REPLY, dark = false, scale = 2f)
        keep(picture, "reply-200")
        assertTrue(ink(picture) > 5_000)
        // A formula wider than the screen scrolls sideways instead of being cut off.
        compose.onNode(hasText("x_{1,2}", substring = true) and hasScrollAction()).assertExists()
    }

    @Test fun mathInEveryPlaceARepliesPutsIt() = keep(show(PLACES, dark = false), "places")

    @Test fun theSourceIsWhatScreenReadersAndCopyGet() {
        show(REPLY, dark = false)
        compose.onNodeWithText("The area under \$f(x) = x^2\$ from", substring = true).assertIsDisplayed()
        compose.onNodeWithText("\\frac{-b \\pm \\sqrt{b^2 - 4ac}}{2a}", substring = true).assertExists()
    }

    @Test fun aBrokenFormulaLeavesTheRestOfTheReplyAlone() {
        show("Before \$\\frac{a}{\$ after.\n\n\$\$\\unknown{x}\$\$\n\nThe end, \$x^2\$.\n\n\$\$\n\\frac{1}{2", dark = false)
        compose.onNodeWithText("Before \$\\frac{a}{\$ after.").assertIsDisplayed()
        compose.onNodeWithText("\$\$\\unknown{x}\$\$").assertIsDisplayed()
        compose.onNodeWithText("The end, \$x^2\$.").assertIsDisplayed()
        // Still arriving: the source shows until the formula is closed.
        compose.onNodeWithText("\\frac{1}{2", substring = true).assertIsDisplayed()
    }

    private companion object {
        val REPLY = """
            ## Area under a curve

            The area under ${'$'}f(x) = x^2${'$'} from ${'$'}0${'$'} to ${'$'}a${'$'} is

            $$\int_0^a x^2\,dx = \frac{a^3}{3}$$

            For ${'$'}a = 3${'$'} that is ${'$'}\frac{27}{3} = 9${'$'} square units. It costs ${'$'}5 and ${'$'}10 to print.

            The roots of ${'$'}ax^2 + bx + c${'$'} are

            \[x_{1,2} = \frac{-b \pm \sqrt{b^2 - 4ac}}{2a}\]

            - Sum: \(\sum_{i=1}^{n} i = \frac{n(n+1)}{2}\)
            - Rotation by ${'$'}\theta${'$'}:
              $$\begin{pmatrix} \cos\theta & -\sin\theta \\ \sin\theta & \cos\theta \end{pmatrix}$$
        """.trimIndent()
        val PLACES = """
            # Title with ${'$'}E = mc^2${'$'}

            > Quoted: ${'$'}\alpha \le \beta${'$'} and more words so that the quote runs over two lines, then ${'$'}\sqrt{2}${'$'}.

            | Name | Formula |
            | --- | ---: |
            | Mean | ${'$'}\bar{x} = \frac{1}{n}\sum_{i=1}^{n} x_i${'$'} |
            | **Variance** | ${'$'}\sigma^2${'$'} |

            Wide: ${'$'}a_1 + a_2 + a_3 + a_4 + a_5 + a_6 + a_7 + a_8 + a_9 + a_{10} + a_{11} = \text{total}${'$'}, which scrolls.

            1. **Bold with ${'$'}x${'$'}** and a [link](https://example.org), `${'$'}code${'$'}`
            2. ${'$'}${'$'}y = \begin{cases} 1 & x > 0 \\ 0 & \text{否则} \end{cases}${'$'}${'$'}
        """.trimIndent()
    }
}
