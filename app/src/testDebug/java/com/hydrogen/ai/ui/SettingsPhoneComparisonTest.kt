package com.hydrogen.ai.ui

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.model.ProviderReadiness
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.offline.ModelPriority
import com.hydrogen.ai.model.offline.InstalledModel
import com.hydrogen.ai.model.offline.ModelStore
import java.io.File
import java.security.MessageDigest
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w411dp-h891dp-mdpi")
class SettingsPhoneComparisonTest {
    @get:Rule val compose = createComposeRule()

    @Test fun compareFromProviderSettingsBeforeInstallingAnythingAndKeepTheProviderUnchanged() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val priority = PhoneModelPriorityStore(ctx)
        priority.write(ModelPriority.BALANCED)
        var saves = 0
        var dismisses = 0
        val config = RelayConfig()
        compose.setContent {
            HydrogenAITheme {
                RelaySettingsSheet(relayConfig = config, hasToken = false, maskedTokenLabel = "",
                    capabilities = config.capabilities(), readiness = ProviderReadiness(),
                    isCheckingHealth = false, startWithCatalog = true, onDismiss = { dismisses++ },
                    onSave = { _, _, _, _, _, _, _, _, _, _, _, _ -> saves++ }, onCheckHealth = {})
            }
        }
        fun open() = compose.onNodeWithText("Compare on-phone models").performScrollTo().performClick()
        open()
        compose.onNodeWithText("Balanced").assertIsSelected()
        compose.onNodeWithText("Best quality").performClick()
        compose.onNodeWithContentDescription("Close").performClick()
        open()
        compose.onNodeWithText("Best quality").assertIsSelected()
        compose.runOnIdle {
            assertEquals(ModelPriority.QUALITY, priority.read())
            assertEquals(0, saves)
            assertEquals(0, dismisses)
        }
    }

    @Test fun anOpenComparisonRefreshesSavedWordSpeedWhenTheReplyFinishes() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val modelStore = ModelStore(ctx.filesDir)
        // The registered file and measurement are synthetic; no model execution or network call is needed.
        val payload = "fixture-only-model-for-rate-refresh".toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        val model = InstalledModel("", "rate-refresh.gguf", digest, payload.size.toLong(), "MIT", "Q4_K_M", 2_000_000_000L)
        val folder = File(ctx.filesDir, ModelStore.FOLDER).apply { mkdirs() }
        File(folder, "$digest.gguf").writeBytes(payload)
        modelStore.put(model)
        val busy = mutableStateOf(true)
        try {
            compose.setContent {
                HydrogenAITheme { PhoneModelComparison("gguf:$digest", busy.value) {} }
            }
            compose.onNodeWithText("Compare on-phone models").performClick()
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Estimate")).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Measured on this phone").assertDoesNotExist()
            // Represents the successful reply's registry update, before ChatUiState.isSending becomes false.
            assertTrue(modelStore.recordWordsPerSecond(digest, 6.0))
            compose.runOnIdle { busy.value = false }
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Speed: Steady, 6 words/s") and hasText("Measured on this phone"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Estimate").assertDoesNotExist()
        } finally {
            modelStore.remove(model)
        }
    }
}
