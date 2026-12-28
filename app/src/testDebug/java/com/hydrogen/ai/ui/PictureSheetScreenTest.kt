package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.PictureJob
import com.hydrogen.ai.model.PictureModel
import com.hydrogen.ai.model.PictureShape
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h740dp-mdpi")
class PictureSheetScreenTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun until(ready: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        ready()
    }
    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "pictures").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun thePriceIsShownBeforeTheButtonWorks() {
        val models = PictureModel.entries.filter { it.service == ProviderPreset.OPENAI }
        val accepted = mutableListOf<PictureQuote>()
        compose.setContent {
            HydrogenAITheme(darkTheme = true) {
                PictureDialog(PictureSheet("", PictureJob(models.first().id, detail = "low"), models), { prompt, job ->
                    prompt.trim().takeIf { it.isNotEmpty() }?.let {
                        PictureQuote(it, job, models.first { model -> model.id == job.model }.estimateNanoUsd(it, job)!!, "OpenAI", "chat", 1_000_000_000, 1_010_000_000)
                    }
                }, { accepted += it }) {}
            }
        }
        until { shown("Make a picture") }
        compose.onNodeWithText("Make picture").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("A red kite over a harbour at dawn")
        until { shown("About $0.025, charged by OpenAI to your API key. Only this description is sent.") }
        compose.onNodeWithText("This chat has used about $1.00. This picture would reach its $1.01 cap.").assertExists()
        compose.onNodeWithText("Wide").performScrollTo().performClick()
        compose.onNodeWithText("High").performScrollTo().performClick()
        until { shown("About $0.042, charged by OpenAI to your API key. Only this description is sent.") }
        compose.onNodeWithText("High").assertIsSelected()
        keep("sheet")
        compose.onNodeWithText("Make picture").performClick()
        assertEquals(PictureJob(models.first().id, PictureShape.WIDE, "high"), accepted.single().job)
    }

    @Test
    @Config(qualifiers = "en-rUS-w680dp-h220dp-land-mdpi")
    fun aShortWindowStillHasRoomForThePromptPriceAndActions() {
        RuntimeEnvironment.setFontScale(2f)
        val models = PictureModel.entries.filter { it.service == ProviderPreset.OPENAI }
        val sheet = PictureSheet("A red kite", PictureJob(models.first().id, detail = "low"), models)
        val accepted = mutableListOf<PictureQuote>()
        compose.setContent {
            HydrogenAITheme {
                PictureDialog(sheet, { prompt, job ->
                    PictureQuote(prompt, job, 25_000_000, "OpenAI", "chat", 1_000_000_000, 1_010_000_000)
                }, { accepted += it }) {}
            }
        }
        compose.onNodeWithText("Make a picture").performScrollTo().assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Wide").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("About $0.025", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("This chat has used", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Not now").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Make picture").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(PictureShape.WIDE, accepted.single().job.shape)
    }

    @Test fun aTurnKeepsEditsButRecalculatesTheQuote() {
        val models = PictureModel.entries.filter { it.service == ProviderPreset.OPENAI }
        val sheet = PictureSheet("A kite", PictureJob(models.first().id, detail = "low"), models)
        val accepted = mutableListOf<PictureQuote>()
        var price = 25_000_000L
        val restore = StateRestorationTester(compose)
        restore.setContent {
            HydrogenAITheme {
                PictureDialog(sheet, { prompt, job ->
                    PictureQuote(prompt, job, price, "OpenAI", "chat", 0L, null)
                }, { accepted += it }) {}
            }
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("A blue kite over the harbour")
        compose.onNodeWithText("Wide").performScrollTo().performClick()
        compose.onNodeWithText("High").performScrollTo().performClick()
        price = 42_000_000L
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("A blue kite over the harbour").assertExists()
        compose.onNodeWithText("Wide").assertIsSelected()
        compose.onNodeWithText("High").assertIsSelected()
        compose.onNodeWithText("About $0.042", substring = true).assertExists()
        assertEquals(0, accepted.size)
        compose.onNodeWithText("Make picture").performClick()
        assertEquals(42_000_000L, accepted.single().nanoUsd)
        assertEquals("A blue kite over the harbour", accepted.single().prompt)
        assertEquals(PictureJob(models.first().id, PictureShape.WIDE, "high"), accepted.single().job)
    }

    @Test fun aNewPictureDoesNotInheritAnEarlierDraftOnRecreation() {
        val models = PictureModel.entries.filter { it.service == ProviderPreset.OPENAI }
        val first = PictureSheet("", PictureJob(models.first().id, detail = "low"), models)
        var open = first
        val restore = StateRestorationTester(compose)
        restore.setContent { HydrogenAITheme { PictureDialog(open, { _, _ -> null }, {}) {} } }
        compose.onNode(hasSetTextAction()).performTextReplacement("A blue kite")
        compose.onNodeWithText("Wide").performScrollTo().performClick()
        open = first.copy()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("A blue kite").assertDoesNotExist()
        compose.onNodeWithText("Square").assertIsSelected()
    }

    @Test fun aMadePictureIsShownLargeAndCanBeSaved() {
        val file = File(File(RuntimeEnvironment.getApplication().filesDir, "hydrogen_attachments").apply { mkdirs() }, "made.png")
        val picture = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 90, 60)) }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        compose.setContent {
            HydrogenAITheme(darkTheme = true) {
                androidx.compose.material3.Surface { MadePicture(listOf(AttachmentManifestItem("a", "orbit-picture.png", "image/png", file.length(), file.toURI().toString()))) }
            }
        }
        until { shown("Save picture") }
        compose.onNodeWithContentDescription("Picture made from your description").assertExists()
        compose.onNodeWithText("Illustration made by AI").assertExists()
        keep("made")
    }
}
