package com.hydrogen.ai.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.desktop.PcModel
import com.hydrogen.ai.desktop.PcModelFailure
import com.hydrogen.ai.desktop.PcModelIssue
import com.hydrogen.ai.desktop.PcModelList
import com.hydrogen.ai.model.PcServer
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The PC's models in the model menu. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class PcModelChoicesTest {
    @get:Rule val compose = createNamedComposeRule()

    private val chosen = mutableListOf<PcModel>()
    private var query by mutableStateOf("")
    private val gemma = PcModel(PcServer.OLLAMA, "gemma4:31b")
    private val models = PcModelList(PcServer.entries, listOf(PcModel(PcServer.LM_STUDIO, "openai/gpt-oss-20b"),
        PcModel(PcServer.LM_STUDIO, "qwen/qwen3.8-27b"), gemma))

    private fun show(large: Boolean = false, dark: Boolean = false, current: RelayConfig = RelayConfig(), source: PcModelSource) {
        val content = @androidx.compose.runtime.Composable {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(LocalPcModelSource provides source) {
                    Surface(color = OrbitTheme.colors.bg) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                            PcModelChoices(rememberPcModels(), query, current, enabled = true) { chosen += it }
                        }
                    }
                }
            }
        }
        if (large) compose.atLargeType(content) else compose.setContent(content)
        compose.waitForIdle()
    }

    private fun capture(name: String) {
        val folder = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "pc-models").apply { mkdirs() } } ?: return
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun choosesAModelUnderThePcsName() {
        show(current = RelayConfig(ProviderRoute.PC_MODEL, PcServer.OLLAMA.url, "gemma4:31b")) { "Studio PC" to models }
        compose.onNodeWithText("Models on Studio PC").assertExists()
        compose.onNode(hasText("gemma4:31b")).assertIsSelected()
        capture("menu-light")
        compose.onNodeWithText("qwen/qwen3.8-27b").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(PcModel(PcServer.LM_STUDIO, "qwen/qwen3.8-27b")), chosen) }
        compose.runOnIdle { query = "gemma" }
        compose.onNodeWithText("qwen/qwen3.8-27b").assertDoesNotExist()
        compose.onNodeWithText("gemma4:31b").assertExists()
    }

    @Test fun darkMenu() {
        show(dark = true, current = RelayConfig(ProviderRoute.PC_MODEL, PcServer.OLLAMA.url, "gemma4:31b")) { "Studio PC" to models }
        compose.onNodeWithText("Models on Studio PC").assertExists()
        capture("menu-dark")
    }

    @Test fun aLongListKeepsTheModelInUseInView() {
        val many = (1..12).map { PcModel(PcServer.OLLAMA, "model-$it") }
        show(current = RelayConfig(ProviderRoute.PC_MODEL, PcServer.OLLAMA.url, "model-12")) { "Studio PC" to PcModelList(PcServer.entries, many) }
        compose.onNodeWithText("model-12").assertExists()
        compose.onNodeWithText("model-9").assertDoesNotExist()
        compose.onNodeWithText("Show all 12 models").performScrollTo().performClick()
        compose.onNodeWithText("model-9").assertExists()
    }

    @Test fun saysHowToTurnItOnAndLooksAgain() {
        var asked = 0
        show(large = true) { if (asked++ == 0) throw PcModelFailure(PcModelIssue.TURNED_OFF) else "Studio PC" to models }
        val off = "Chatting with this PC’s models is off. On the PC, open Phone and turn on “Let paired phones chat with these models”."
        compose.onNodeWithText(off).performScrollTo().assertTextFits()
        capture("turned-off-large")
        compose.onNodeWithText("Look again").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("gemma4:31b").assertExists()
        assertEquals(2, asked)
    }

    @Test fun saysWhenNothingRunsOnThePc() {
        show { "Studio PC" to PcModelList(emptyList(), emptyList()) }
        compose.onNodeWithText("Open LM Studio or Ollama on your PC", substring = true).assertExists()
    }

    @Test fun showsNothingWithoutAPairedPc() {
        show { null }
        assertEquals(0, compose.onAllNodesWithText("PC", substring = true).fetchSemanticsNodes().size)
    }
}
