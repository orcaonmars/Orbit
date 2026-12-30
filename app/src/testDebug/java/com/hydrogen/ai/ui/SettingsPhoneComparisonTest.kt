package com.hydrogen.ai.ui

import android.content.Context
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
}
