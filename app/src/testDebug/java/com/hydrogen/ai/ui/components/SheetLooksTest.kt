package com.hydrogen.ai.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import com.hydrogen.ai.model.AppearancePrefs
import com.hydrogen.ai.model.MemoryItem
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.ui.AppearanceSheet
import com.hydrogen.ai.ui.DiagnosticsSheet
import com.hydrogen.ai.ui.MemorySheet
import com.hydrogen.ai.ui.RelaySettingsSheet
import com.hydrogen.ai.ui.createNamedComposeRule
import com.hydrogen.ai.ui.theme.AppearanceController
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.OrbitTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every sheet has one surface, corner, edge and handle, from [OrbitSheet]. ORBIT_CAPTURE_DIR keeps the pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w320dp-h700dp-xhdpi")
class SheetLooksTest {
    @get:Rule val compose = createNamedComposeRule()

    private var raised = 0

    private fun looks(name: String, title: String, dark: Boolean, scale: Float, sheet: @Composable () -> Unit) {
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            HydrogenAITheme(darkTheme = dark) {
                raised = OrbitTheme.colors.raised.toArgb()
                sheet()
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText(title).assertIsDisplayed()
        val view = (compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().root as ViewRootForTest).view.rootView
        val top = compose.onNodeWithText(title).fetchSemanticsNode().boundsInRoot.top.toInt()
        compose.runOnIdle {
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(picture))
            System.getenv("ORBIT_CAPTURE_DIR")?.let { File(it, "sheets").apply { mkdirs() } }?.let { out ->
                File(out, "$name-${if (dark) "dark" else "light"}-${(scale * 100).toInt()}.png").outputStream()
                    .use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            // Beside the title, inside the sheet's margin: the sheet itself.
            assertEquals("$name is on the raised surface", raised, picture.getPixel(12, top + 8))
            // The handle is a 32 dp wide mark in the middle, so 24 dp to its side there is only the sheet.
            val middle = picture.width / 2
            assertTrue("$name has a handle", (0 until top).any { y ->
                picture.getPixel(middle, y) != raised && picture.getPixel(middle - 48, y) == raised
            })
        }
    }

    private fun appearance(dark: Boolean, scale: Float) = looks("appearance", "Appearance", dark, scale) {
        AppearanceSheet(AppearanceController(AppearancePrefs()) {}) {}
    }
    @Test fun appearanceDark() = appearance(true, 1f)
    @Test fun appearanceLight() = appearance(false, 1f)
    @Test fun appearanceDarkLarger() = appearance(true, 1.3f)
    @Test fun appearanceLightLarger() = appearance(false, 1.3f)

    private fun diagnostics(dark: Boolean, scale: Float) = looks("diagnostics", "Connection diagnostics", dark, scale) {
        DiagnosticsSheet(emptyList(), {}, {})
    }
    @Test fun diagnosticsDark() = diagnostics(true, 1f)
    @Test fun diagnosticsLight() = diagnostics(false, 1f)
    @Test fun diagnosticsDarkLarger() = diagnostics(true, 1.3f)
    @Test fun diagnosticsLightLarger() = diagnostics(false, 1.3f)

    private fun providers(dark: Boolean, scale: Float) = looks("providers", "Choose a provider", dark, scale) {
        val config = RelayConfig()
        RelaySettingsSheet(
            relayConfig = config, hasToken = false, maskedTokenLabel = "", capabilities = config.capabilities(),
            readiness = ProviderReadiness(), isCheckingHealth = false, onDismiss = {},
            onSave = { _, _, _, _, _, _, _, _, _, _, _, _ -> }, onCheckHealth = {}, startWithCatalog = true
        )
    }
    @Test fun providersDark() = providers(true, 1f)
    @Test fun providersLight() = providers(false, 1f)
    @Test fun providersDarkLarger() = providers(true, 1.3f)
    @Test fun providersLightLarger() = providers(false, 1.3f)

    private fun memory(dark: Boolean, scale: Float) = looks("memory", "Memory", dark, scale) {
        MemorySheet(listOf(MemoryItem("1", "I cook for two.", 1L)), true, {}, { true }, { _, _ -> true }, {}, { _, _ -> }, {}, {})
    }
    @Test fun memoryDark() = memory(true, 1f)
    @Test fun memoryLight() = memory(false, 1f)
    @Test fun memoryDarkLarger() = memory(true, 1.3f)
    @Test fun memoryLightLarger() = memory(false, 1.3f)
}
