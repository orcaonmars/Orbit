package com.hydrogen.ai.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.model.offline.FitVerdict
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.ModelPriority
import com.hydrogen.ai.model.offline.PhoneModelCandidate
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w480dp-h1200dp-mdpi")
class InstalledPhoneChoicesLayoutTest {
    @get:Rule val compose = createNamedComposeRule()

    private val fast = InstalledModel("", "Fast fixture.gguf", "a".repeat(64), 300_000_000,
        "MIT", "F32", 500_000_000, measuredWordsPerSecond = 14.0)
    private val quality = InstalledModel("", "Quality fixture.gguf", "b".repeat(64), 1_400_000_000,
        "MIT", "F32", 8_000_000_000, measuredWordsPerSecond = 6.0)

    @Test fun modelsStayGroupedInNight() = grouped(dark = true, scale = 1f)
    @Test fun modelsStayGroupedInPaperAtLargerText() = grouped(dark = false, scale = 1.3f)

    private fun grouped(dark: Boolean, scale: Float) {
        RuntimeEnvironment.setFontScale(scale)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        PhoneModelPriorityStore(ctx).write(ModelPriority.BALANCED)
        val models = listOf(fast, quality)
        val facts = models.mapIndexed { index, file ->
            PhoneModelCandidate("gguf:${file.sha256}", if (index == 0) FitVerdict.RUNS_WELL else FitVerdict.TIGHT,
                file.size, file.parameters, file.quant, file.measuredWordsPerSecond)
        }
        val chosen = mutableListOf<String>()

        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                Surface(color = OrbitTheme.colors.raised) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(OrbitTheme.space.l)) {
                        InstalledPhoneChoices(PhoneInventory(files = models, candidates = facts), "", "gguf:${fast.sha256}",
                            allowRemoval = true, onRemoved = {}, choose = { chosen += it })
                    }
                }
            }
        }
        compose.waitForIdle()
        val first = compose.onNodeWithText(fast.file).assertIsDisplayed().assertIsSelected()
        val second = compose.onNodeWithText(quality.file).assertIsDisplayed()
        capture(dark, scale)
        fun textBounds(value: String, unmerged: Boolean = false): Rect =
            compose.onNodeWithText(value, useUnmergedTree = unmerged).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        fun controlBounds(name: String) =
            compose.onNodeWithContentDescription(name).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val choiceBottom = listOf("Fastest", "Balanced", "Best quality").maxOf { textBounds(it).bottom }
        val firstCard = first.fetchSemanticsNode().boundsInRoot
        val secondCard = second.fetchSemanticsNode().boundsInRoot
        val firstSpeed = textBounds("Speed: Fast, 14 words/s", unmerged = true)
        val secondSpeed = textBounds("Speed: Steady, 6 words/s", unmerged = true)
        val firstTest = controlBounds("Test speed: ${fast.file}")
        val secondTest = controlBounds("Test speed: ${quality.file}")
        val density = ctx.resources.displayMetrics.density
        val sectionGap = 12.dp.value * density
        val detailsGap = 8.dp.value * density

        assertTrue("Priority choices must not touch the first model", firstCard.top - choiceBottom >= sectionGap - 1)
        assertTrue("Each model starts with its own row above its ratings", firstSpeed.top - firstCard.bottom >= detailsGap - 1)
        assertTrue("Each model starts with its own row above its ratings", secondSpeed.top - secondCard.bottom >= detailsGap - 1)
        assertTrue("The next model is visually separate from the preceding benchmark", secondCard.top - firstTest.bottom >= 2 * sectionGap - 1)
        for ((file, speed, fit, score, test) in listOf(
            RowFacts(fast, firstSpeed, "Runs well", 1, firstTest),
            RowFacts(quality, secondSpeed, "Tight", 4, secondTest)
        )) {
            val title = textBounds(file.file, unmerged = true)
            val rating = textBounds("Quality: $score/5 (estimated)")
            val memory = textBounds(fit)
            for (left in listOf(speed.left, rating.left, memory.left, test.left)) {
                assertTrue("Details are aligned with ${file.file}", abs(title.left - left) <= 1f)
            }
            assertTrue(speed.bottom < rating.top && rating.bottom <= memory.top && memory.bottom <= test.top)
        }

        // The layout still has independently actionable rows and the separate confirmed removal path.
        first.performClick()
        compose.onNodeWithContentDescription("Remove ${quality.file} from this phone?").performClick()
        compose.onNodeWithText("Remove ${quality.file} from this phone?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(listOf("gguf:${fast.sha256}"), chosen) }
    }

    private data class RowFacts(val file: InstalledModel, val speed: Rect, val fit: String, val score: Int, val test: Rect)

    /** Optional private evidence, captured before assertions so the identical test also records a failing baseline. */
    private fun capture(dark: Boolean, scale: Float) {
        val destination = System.getenv("ORBIT_CAPTURE_DIR") ?: return
        val root = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        compose.runOnIdle {
            val frame = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(frame))
            val output = File(destination, "on-phone-models").apply { mkdirs() }
            File(output, "rows-${if (dark) "night" else "paper"}-${(scale * 100).toInt()}.png").outputStream().use {
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            frame.recycle()
        }
    }
}
