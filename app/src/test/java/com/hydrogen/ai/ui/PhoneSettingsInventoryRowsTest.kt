package com.hydrogen.ai.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.hydrogen.ai.ondevice.PhoneHardware
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.io.IOException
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
class PhoneSettingsInventoryRowsTest {
    @get:Rule val compose = createComposeRule()
    private val row = ReadyPhoneFile("gguf:" + "ab".repeat(32), "tiny.gguf", 128)
    private var selected: String? = null

    private fun show(registry: PhoneSettingsRegistry) {
        compose.setContent { HydrogenAITheme {
            CompositionLocalProvider(LocalFirstPhoneFactory provides { _, _ -> null },
                LocalPhoneHardware provides { PhoneHardware(true, 8_000_000_000L) },
                LocalPhoneSettingsRegistry provides registry) {
                PhoneModelSettingsGroup { selected = it }
            }
        } }
    }

    private fun waitFor(text: String) = compose.waitUntil(5_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    @Test fun registeredModelIsVisibleAndSelectingItUsesTheExactDigest() {
        show(PhoneSettingsRegistry({ listOf(row) }, true))
        waitFor(row.title)
        compose.onNodeWithText(row.title).assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(row.id, selected) }
        compose.onNodeWithText("Not available in this build.").assertDoesNotExist()
        compose.onNodeWithText("Download model").assertDoesNotExist()
        compose.onNodeWithText("Browse Hugging Face").assertDoesNotExist()
    }

    @Test fun aBusyRuntimeStillShowsItsFileButCannotSwitch() {
        show(PhoneSettingsRegistry({ listOf(row) }, false))
        waitFor(row.title)
        compose.onNodeWithText(row.title).assertIsNotEnabled()
        assertNull(selected)
    }

    @Test fun aFailedRegistryReadIsNotAnEmptyInventory() {
        show(PhoneSettingsRegistry({ throw IOException("fixture") }, true))
        waitFor("Couldn’t read installed models. Reopen Settings to try again.")
        compose.onNodeWithText("No models installed").assertDoesNotExist()
    }
}
