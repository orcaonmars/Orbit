package com.hydrogen.ai.ui

import com.hydrogen.ai.data.profile
import androidx.compose.ui.test.assertIsEnabled
import kotlinx.coroutines.flow.MutableStateFlow
import com.hydrogen.ai.ondevice.PhoneModelOffer
import com.hydrogen.ai.R
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hydrogen.ai.ondevice.PhoneHardware
import com.hydrogen.ai.ondevice.PhoneModelRequest
import com.hydrogen.ai.ondevice.PhoneOffers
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
class PhoneLocalModelOptionsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun noDownloadRequestBeforeConfirmationAndWifiIsDefault() {
        val requests = mutableListOf<PhoneModelRequest>()
        compose.setContent {
            HydrogenAITheme {
                CompositionLocalProvider(
                    LocalPhoneHardware provides { PhoneHardware(true, 8_000_000_000L) },
                    LocalPhoneModelActions provides PhoneModelActions(download = { requests += it },
                        estimateTokensPerSecond = { 2.5 }),
                ) { PhoneModelRecommendation() }
            }
        }
        compose.onNodeWithText("Qwen3.5 2B").assertExists()
        compose.onNodeWithText("Download model").performClick()
        compose.onNodeWithText("Download on this phone?").assertExists()
        compose.onNode(hasText("Wi-Fi only") and hasAnyAncestor(isDialog())).assertIsOn()
        assertTrue(requests.isEmpty())
        compose.onNodeWithText("Cancel").performClick()
        assertTrue(requests.isEmpty())

        compose.onNodeWithText("Download model").performClick()
        // The base card is behind the dialog, so select the dialog's confirmation.
        compose.onNode(hasText("Download model") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(listOf(PhoneModelRequest(PhoneOffers.TWO)), requests) }
    }

    @Test fun nothingIsOfferedWithoutADownload() {
        compose.setContent {
            HydrogenAITheme {
                CompositionLocalProvider(LocalPhoneHardware provides { PhoneHardware(true, 12_000_000_000L) }) {
                    PhoneModelRecommendation()
                }
            }
        }
        compose.onNodeWithText("Qwen3.5 4B").assertDoesNotExist()
        compose.onNodeWithText("Download model").assertDoesNotExist()
    }

    @Test fun retailMemorySelectsFourB() {
        compose.setContent {
            HydrogenAITheme {
                CompositionLocalProvider(LocalPhoneHardware provides {
                    android.app.ActivityManager.MemoryInfo().apply {
                        totalMem = 11_300_000_000L
                        advertisedMem = 12_000_000_000L
                    }.toPhoneHardware(arm64 = true)
                }, LocalPhoneModelActions provides PhoneModelActions(download = {})) { PhoneModelRecommendation() }
            }
        }
        compose.onNodeWithText("Qwen3.5 4B").assertExists()
        compose.onNodeWithText("Download model").assertIsEnabled()
    }

    @Test fun theCardFollowsTheDownloadUntilTheModelIsInUse() {
        val transfer = MutableStateFlow<PhoneModelTransfer>(PhoneModelTransfer.None)
        val cancelled = mutableListOf<PhoneModelOffer>()
        val chosen = mutableListOf<String>()
        compose.setContent {
            HydrogenAITheme {
                CompositionLocalProvider(
                    LocalPhoneHardware provides { PhoneHardware(true, 8_000_000_000L) },
                    LocalPhoneModelActions provides PhoneModelActions(download = {}, cancel = { cancelled += it },
                        transfer = { transfer }, select = { chosen += it }),
                ) { PhoneModelRecommendation() }
            }
        }
        transfer.value = PhoneModelTransfer.Waiting(R.string.model_transfer_waiting_wifi)
        compose.onNodeWithText("Waiting for Wi-Fi", substring = true).assertExists()
        compose.onNodeWithText("Download model").assertDoesNotExist()
        transfer.value = PhoneModelTransfer.Running(500_000_000L)
        compose.onNodeWithText("Downloaded 500 MB of", substring = true).assertExists()
        compose.onNodeWithText("Cancel download").performClick()
        compose.runOnIdle { assertEquals(listOf(PhoneOffers.TWO), cancelled) }
        transfer.value = PhoneModelTransfer.Failed(R.string.model_transfer_storage)
        compose.onNodeWithText("not enough free storage", substring = true).assertExists()
        compose.onNodeWithText("Download model").assertIsEnabled()
        transfer.value = PhoneModelTransfer.Ready("gguf:test")
        compose.runOnIdle { assertTrue("Finishing a download never switches the chat", chosen.isEmpty()) }
        compose.onNodeWithText("Use this model").performClick()
        compose.runOnIdle { assertEquals(listOf("gguf:test"), chosen) }
    }

    @Test fun settingsExposeOnlyRealOperations() {
        var browsed = false
        var pasted = false
        var imported = false
        compose.setContent {
            HydrogenAITheme {
                CompositionLocalProvider(
                    LocalPhoneHardware provides { PhoneHardware(true, 8_000_000_000L) },
                    LocalFirstPhoneFactory provides { _, _ -> null },
                    LocalPhoneModelActions provides PhoneModelActions(
                        installed = listOf(ReadyPhoneFile("digest", "Installed fixture", 10L)),
                        importFile = { imported = true }, pasteLink = { pasted = true }, browse = { browsed = true }
                    ),
                ) { Column(Modifier.verticalScroll(rememberScrollState())) { PhoneModelSettingsGroup() } }
            }
        }
        compose.onNodeWithText("Installed fixture").assertExists()
        compose.onNodeWithText("Import a GGUF file").performScrollTo().performClick()
        compose.onNodeWithText("Paste a Hugging Face link").performScrollTo().performClick()
        compose.onNodeWithText("Browse Hugging Face").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(imported && pasted && browsed) }
    }

    @Test fun hidesTheRecommendationOnUnsupportedHardware() {
        compose.setContent {
            HydrogenAITheme {
                CompositionLocalProvider(LocalPhoneHardware provides { PhoneHardware(false, 16_000_000_000L) },
                    LocalPhoneModelActions provides PhoneModelActions(download = {})) {
                    PhoneModelRecommendation()
                }
            }
        }
        compose.onNodeWithText("On this phone").assertDoesNotExist()
        compose.onNodeWithText("Download model").assertDoesNotExist()
    }

    @Test fun theWelcomeDownloadQueuesTheOfferedFile() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context, androidx.work.Configuration.Builder().build())
        compose.setContent {
            HydrogenAITheme {
                val actions = rememberPhoneModelActions(canSelect = true) {}
                CompositionLocalProvider(LocalPhoneHardware provides { PhoneHardware(true, 8_000_000_000L) },
                    LocalPhoneModelActions provides actions) { PhoneModelRecommendation() }
            }
        }
        compose.onNodeWithText("Download model").assertIsEnabled().performClick()
        compose.onNode(hasText("Download model") and hasAnyAncestor(isDialog())).performClick()
        val name = phoneDownloadName(context.profile, PhoneOffers.TWO)
        assertTrue(name.endsWith(PhoneOffers.TWO.sha256))
        compose.waitUntil(10_000) { androidx.work.WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get().size == 1 }
    }
}
