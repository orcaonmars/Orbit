package com.hydrogen.ai.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import com.hydrogen.ai.ui.CompareModelsDialog
import com.hydrogen.ai.ui.ImportPromptPackDialog
import com.hydrogen.ai.ui.ModelListUiState
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.voice.VoiceModeDialog
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Dialogs with a form, a list and a choice, all drawn by the one [OrbitDialog]. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// At 360 dp a text field in any Material dialog never comes to rest under Robolectric.
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h568dp-xhdpi")
class DialogLooksTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun show(dark: Boolean, scale: Float, content: @Composable () -> Unit) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent { HydrogenAITheme(darkTheme = dark) { content() } }
        compose.waitForIdle()
    }

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "dialogs").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun looks(name: String, title: String, buttons: List<String>, dark: Boolean, scale: Float, content: @Composable () -> Unit) {
        show(dark, scale, content)
        keep("$name-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}")
        compose.onNode(isDialog()).assertExists()
        compose.onNodeWithText(title).assertIsDisplayed()
        buttons.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
    }

    private fun compare(dark: Boolean, scale: Float) = looks("compare", "Ask another model", listOf("Ask", "Cancel"), dark, scale) {
        CompareModelsDialog(ModelListUiState(modelIds = listOf("museum-small", "museum-large")), emptySet(), {}, {}, {})
    }
    @Test fun compareDark() = compare(true, 1f)
    @Test fun compareLight() = compare(false, 1f)
    @Test fun compareDarkLarger() = compare(true, 1.3f)
    @Test fun compareLightLarger() = compare(false, 1.3f)

    private fun voice(dark: Boolean, scale: Float) = looks("voice", "Voice chat", listOf("Cancel"), dark, scale) {
        VoiceModeDialog("Your phone turns speech into text.", {}, {})
    }
    @Test fun voiceDark() = voice(true, 1f)
    @Test fun voiceLight() = voice(false, 1f)
    @Test fun voiceDarkLarger() = voice(true, 1.3f)
    @Test fun voiceLightLarger() = voice(false, 1.3f)

    private fun pack(dark: Boolean, scale: Float) = looks("pack", "Import a prompt pack", listOf("Import", "Cancel"), dark, scale) {
        ImportPromptPackDialog({}, {})
    }
    @Test fun packDark() = pack(true, 1f)
    @Test fun packLight() = pack(false, 1f)
    @Test fun packDarkLarger() = pack(true, 1.3f)
    @Test fun packLightLarger() = pack(false, 1.3f)
}
