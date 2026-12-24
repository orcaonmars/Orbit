package com.hydrogen.ai.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.desktop.DeskCard
import com.hydrogen.ai.desktop.DeskDraft
import com.hydrogen.ai.desktop.DeskDraftField
import com.hydrogen.ai.ui.CompanionUiState
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.ui.CompanionPairingSheet
import com.hydrogen.ai.ui.FirstRunExample
import com.hydrogen.ai.ui.PersonaEditorDialog
import com.hydrogen.ai.ui.RelaySettingsSheet
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The forms people fill in, drawn with [OrbitTextField] and [OrbitButton]. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h800dp-xhdpi")
class FormLooksTest {
    @get:Rule val compose = createNamedComposeRule()

    private fun keep(name: String) {
        val out = System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "forms").apply { mkdirs() } } ?: return
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            File(out, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun looks(name: String, visible: String, dark: Boolean, scale: Float, content: @Composable () -> Unit) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent { HydrogenAITheme(darkTheme = dark) { content() } }
        compose.waitForIdle()
        keep("$name-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}")
        compose.onNodeWithText(visible).assertIsDisplayed()
    }

    private fun service(dark: Boolean, scale: Float) = looks("service", "Server URL", dark, scale) {
        val config = RelayConfig()
        RelaySettingsSheet(
            relayConfig = config, hasToken = false, maskedTokenLabel = "", capabilities = config.capabilities(),
            readiness = ProviderReadiness(), isCheckingHealth = false, onDismiss = {},
            onSave = { _, _, _, _, _, _, _, _, _, _, _, _ -> }, onCheckHealth = {}, initialPreset = ProviderPreset.CUSTOM
        )
    }
    @Test fun serviceDark() = service(true, 1f)
    @Test fun serviceLight() = service(false, 1f)
    @Test fun serviceDarkLarger() = service(true, 1.3f)
    @Test fun serviceLightLarger() = service(false, 1.3f)

    private fun pairing(dark: Boolean, scale: Float) = looks("pairing", "PC files", dark, scale) {
        CompanionPairingSheet(CompanionUiState(filePairingRejected = true), {}, { _, _ -> }, { _, _, _, _ -> }, {}, {})
    }
    @Test fun pairingDark() = pairing(true, 1f)
    @Test fun pairingLight() = pairing(false, 1f)
    @Test fun pairingDarkLarger() = pairing(true, 1.3f)
    @Test fun pairingLightLarger() = pairing(false, 1.3f)

    private fun assistant(dark: Boolean, scale: Float) = looks("assistant", "Name", dark, scale) {
        PersonaEditorDialog(null, {}, { null })
    }
    @Test fun assistantDark() = assistant(true, 1f)
    @Test fun assistantLight() = assistant(false, 1f)
    @Test fun assistantDarkLarger() = assistant(true, 1.3f)
    @Test fun assistantLightLarger() = assistant(false, 1.3f)

    private fun example(dark: Boolean, scale: Float) = looks("example", "Example answer", dark, scale) { FirstRunExample({}, {}) }
    @Test fun exampleDark() = example(true, 1f)
    @Test fun exampleLight() = example(false, 1f)
    @Test fun exampleDarkLarger() = example(true, 1.3f)
    @Test fun exampleLightLarger() = example(false, 1.3f)

    private fun desktopTask(dark: Boolean, scale: Float) = looks("desktop-task", DeskDraft.Plan.label, dark, scale) {
        val session = remember { Any() }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(OrbitTheme.space.m), Arrangement.spacedBy(OrbitTheme.space.m)) {
                DeskCard { DeskDraftField(session, DeskDraft.Plan, "task", "", true) {} }
                DeskCard { DeskDraftField(session, DeskDraft.Guidance, "task", "Keep the tests", true) {} }
            }
        }
    }
    @Test fun desktopTaskDark() = desktopTask(true, 1f)
    @Test fun desktopTaskLight() = desktopTask(false, 1f)
    @Test fun desktopTaskDarkLarger() = desktopTask(true, 1.3f)
    @Test fun desktopTaskLightLarger() = desktopTask(false, 1.3f)

    @Test fun aFieldKeepsItsNameAndReadsOutOnlyItsError() {
        var value by mutableStateOf("")
        var wrong by mutableStateOf(false)
        compose.setContent {
            HydrogenAITheme {
                Column {
                    OrbitTextField(value, { value = it }, "Server address", isError = wrong,
                        supportingText = if (wrong) "Start with https://" else "Where your models run")
                }
            }
        }
        compose.onNodeWithText("Server address").assertHeightIsAtLeast(48.dp).performTextInput("orbit")
        compose.runOnIdle { assertEquals("orbit", value) }
        // Typed text must not replace the field's name.
        compose.onNodeWithText("Server address").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        val live = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        compose.onNodeWithText("Where your models run", useUnmergedTree = true).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
        compose.runOnIdle { wrong = true }
        compose.onNodeWithText("Server address").assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Start with https://"))
        compose.onNodeWithText("Start with https://", useUnmergedTree = true).assert(live)
    }
}
