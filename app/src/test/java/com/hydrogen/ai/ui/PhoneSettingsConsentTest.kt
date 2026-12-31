package com.hydrogen.ai.ui

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.ondevice.PhoneAnswer
import com.hydrogen.ai.ondevice.PhoneDownload
import com.hydrogen.ai.ondevice.PhoneHardware
import com.hydrogen.ai.ondevice.PhoneModel
import com.hydrogen.ai.ondevice.PhoneModelStatus
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import kotlinx.coroutines.flow.emptyFlow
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
class PhoneSettingsConsentTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val prefs get() = context.getSharedPreferences("orbit_phone_load", Context.MODE_PRIVATE)
    private val key = "nano_diagnostics_consent_v1"
    private val model = object : PhoneModel {
        override suspend fun status(): PhoneModelStatus {
            assertTrue("The visible opt-in must be saved before opening the service", prefs.getBoolean(key, false))
            return PhoneModelStatus.AVAILABLE
        }
        override fun download() = emptyFlow<PhoneDownload>()
        override suspend fun answer(prompt: String): PhoneAnswer = error("A check never sends a question")
        override fun close() = Unit
    }

    @Test fun settingsCheckSavesConsentButOpeningSettingsDoesNot() {
        assertTrue(prefs.edit().remove(key).commit())
        compose.setContent { HydrogenAITheme {
            CompositionLocalProvider(LocalFirstPhoneFactory provides { _, _ -> model },
                LocalPhoneHardware provides { PhoneHardware(true, 8_000_000_000L) }) { PhoneModelSettingsGroup() }
        } }
        compose.onNodeWithText("Not available in this build.").assertDoesNotExist()
        assertFalse(prefs.contains(key))
        compose.onNodeWithText("Gemini Nano").performClick()
        compose.waitUntil(5_000) { prefs.getBoolean(key, false) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ready now, no download").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Ready now, no download").assertExists()
    }

    @Test fun firstRunCheckSavesTheSameGrantWithoutSendingAQuestion() {
        assertTrue(prefs.edit().remove(key).commit())
        compose.setContent { HydrogenAITheme { FirstPhoneAnswer(model, { error("No hosted request") }) {} } }
        assertFalse(prefs.contains(key))
        compose.onNodeWithText("Check this phone").performClick()
        compose.waitUntil(5_000) { prefs.getBoolean(key, false) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ready now, no download").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Ready now, no download").assertExists()
    }
}
