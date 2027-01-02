package com.hydrogen.ai.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.ProviderPreset
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h740dp-mdpi")
class FirstPcChoiceTest {
    @get:Rule val compose = createNamedComposeRule()

    @Test fun desktopKeepsTheExistingPairingRouteAndNeverOpensAServer() {
        var pairs = 0
        compose.setContent {
            EmptyChatPlaceholder(configured = false, onOpenSettings = { error("Unexpected settings") },
                onSetupProvider = { error("Unexpected server") }, onOpenDesktop = { pairs++ }, onUsePrompt = {})
        }
        compose.runOnIdle { assertEquals(0, pairs) }
        compose.onNodeWithText("A model on your PC").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("The sheet only lists the three ways", 0, pairs) }
        compose.onNodeWithText("Pagoda Desktop").performClick()
        compose.runOnIdle { assertEquals(1, pairs) }
    }

    @Test fun lmStudioOnAPhoneOpensOnlyAnEditableKeylessDraft() =
        server("LM Studio", ProviderPreset.LM_STUDIO, LocalServerPresets.DEVICE_HOST, 1234)

    @Test fun ollamaOnAnEmulatorUsesOnlyItsHostAlias() =
        server("Ollama", ProviderPreset.OLLAMA, LocalServerPresets.EMULATOR_HOST, 11434)

    private fun server(title: String, wanted: ProviderPreset, host: String, port: Int) {
        val previous = LocalServerPresets.pcHost
        val selected = mutableStateOf<ProviderPreset?>(null)
        val config = RelayConfig()
        var effects = 0
        try {
            LocalServerPresets.pcHost = host
            compose.setContent {
                val preset = selected.value
                if (preset == null) {
                    EmptyChatPlaceholder(configured = false, onOpenSettings = { error("Unexpected settings") },
                        onOpenDesktop = { error("Unexpected pairing") }, onUsePrompt = {}, onSetupProvider = { selected.value = it })
                } else {
                    RelaySettingsSheet(relayConfig = config, hasToken = false, maskedTokenLabel = "",
                        capabilities = config.capabilities(), readiness = ProviderReadiness(), isCheckingHealth = false,
                        onDismiss = { selected.value = null }, initialPreset = preset,
                        onSave = { _, _, _, _, _, _, _, _, _, _, _, _ -> effects++ }, onCheckHealth = { effects++ },
                        onBrowseModels = { _, _, _, _ -> effects++; ModelListUiState() })
                }
            }
            compose.onNodeWithText("A model on your PC").performScrollTo().performClick()
            compose.onNodeWithText(title).performScrollTo().performClick()
            compose.runOnIdle { assertEquals(wanted, selected.value) }
            val address = compose.onNode(hasText("http://$host:$port") and hasSetTextAction())
            address.performScrollTo().assertIsDisplayed()
            val lan = "http://192.168.1.23:$port"
            address.performTextReplacement(lan)
            compose.onNode(hasText(lan) and hasSetTextAction()).assertExists()
            compose.onNodeWithText("Not sent over Wi-Fi", substring = true).assertExists()
            compose.runOnIdle { assertEquals(0, effects) }
        } finally { LocalServerPresets.pcHost = previous }
    }

    @Test fun theWelcomeScreenHasOneMainButtonAndThreeRows() {
        compose.setContent {
            EmptyChatPlaceholder(configured = false, onOpenSettings = {}, onSetupProvider = {}, onOpenDesktop = {}, onUsePrompt = {})
        }
        val choices = listOf("OpenRouter free models", "A model on your PC", "More providers")
        for (row in choices) compose.onNodeWithText(row).assertExists()
        for (older in listOf("LM Studio", "Ollama", "Pagoda Desktop")) compose.onNodeWithText(older).assertDoesNotExist()
        val ways = compose.onAllNodes(hasClickAction()).fetchSemanticsNodes().map { node ->
            node.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.joinToString(" ")
        }
        assertEquals(4, ways.count { way -> choices.any(way::contains) || "Gemini" in way })
    }
}
