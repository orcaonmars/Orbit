package com.hydrogen.ai.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.hydrogen.ai.companion.CompanionDefaults
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.ui.CompanionPairingSheet
import com.hydrogen.ai.ui.CompanionUiState
import com.hydrogen.ai.ui.assertTextFits
import com.hydrogen.ai.ui.atLargeType
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import com.hydrogen.ai.ui.theme.LocalOrbitMotionTokens
import com.hydrogen.ai.ui.theme.OrbitMotionTokens
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w320dp-h568dp-mdpi")
class DeskConnectionsLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun show(dark: Boolean, content: @Composable () -> Unit) {
        compose.atLargeType {
            HydrogenAITheme(darkTheme = dark) {
                CompositionLocalProvider(LocalOrbitMotionTokens provides OrbitMotionTokens(reduced = true)) {
                    content()
                }
            }
        }
    }

    private fun press(text: String) {
        compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithText(text).performScrollTo().assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
    }

    @Test fun pairingAndProjectsOnlyOfferFilesForASavedFileLink() {
        val fileLink = mutableStateOf(false)
        val projects = mutableStateOf(false)
        var opens = 0
        val store = object : DeskStorage {
            override val generation = 0L
            override fun load(): DeskPair? = null
            override fun forget() = error("Unexpected forget")
            override fun save(pair: DeskPair, expectedGeneration: Long) = error("Unexpected write")
        }
        show(dark = true) {
            val scope = rememberCoroutineScope()
            val controller = remember { DeskController(scope, store) }
            LaunchedEffect(controller) { controller.load() }
            val files: (() -> Unit)? = if (fileLink.value) { { opens++ } } else null
            if (projects.value) DeskTasks(controller, DeskInfo("PC", "1", emptyList()), files)
            else DeskPairPanel(controller, active = true, onOpenPcFiles = files)
        }
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText("Pair with your PC").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Open PC files").assertDoesNotExist()
        compose.runOnIdle { fileLink.value = true }
        press("Open PC files")
        compose.runOnIdle { assertEquals(1, opens); projects.value = true }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Open PC files"))
        press("Open PC files")
        compose.runOnIdle { assertEquals(2, opens); fileLink.value = false }
        compose.onNodeWithText("Open PC files").assertDoesNotExist()
    }

    @Test fun rejectedAccessAllowsAReviewedRetryButNoAutomaticProbeOrFileRequest() {
        var attempts = 0
        val rejected = CompanionUiState(filePairingRejected = true, errorMessage = "Access was revoked.")
        show(dark = true) {
            CompanionPairingSheet(rejected, onDismiss = {},
                onCheckHealth = { _, _ -> error("Unexpected probe") },
                onPair = { _, _, _, _ -> attempts++ },
                onRevoke = { error("Unexpected revoke") }, onClearLocalSession = { error("Unexpected removal") },
                onRequestApproval = { _, _, _ -> error("Unexpected file request") })
        }
        compose.onNodeWithText("Access was revoked.").performScrollTo().assertIsDisplayed().assertTextFits()
        compose.onNodeWithText("Look at files on your PC").assertDoesNotExist()
        compose.onNodeWithText("Pairing ID").performScrollTo().performTextInput("test-id")
        compose.onNodeWithText("Pairing code").performScrollTo().performTextInput("123456")
        compose.runOnIdle { assertEquals(0, attempts) }
        press("Pair Orbit PC Companion")
        compose.runOnIdle { assertEquals(1, attempts) }
    }

    @Test fun replacingOrRemovingAFileLinkAlwaysTakesAnotherDeliberateStep() {
        val session = CompanionSession("http://127.0.0.1:18812", "device", "Phone", "test",
            ByteArray(32), CompanionDefaults.ENCRYPTED_TRANSPORT_ID, 1L)
        val state = mutableStateOf(CompanionUiState(session = session,
            health = CompanionHealthSnapshot(status = "paired", workEnabled = true)))
        var checks = 0
        var removals = 0
        show(dark = false) {
            CompanionPairingSheet(state.value, onDismiss = {},
                onCheckHealth = { url, _ -> assertEquals(session.baseUrl, url); checks++ },
                onPair = { _, _, _, _ -> error("Unexpected pairing") },
                onRevoke = { error("Unexpected revoke") }, onClearLocalSession = { removals++ },
                onRequestApproval = { _, _, _ -> error("Unexpected file request") })
        }
        compose.onNodeWithText("Look at files on your PC").performScrollTo().assertIsDisplayed().assertTextFits()
        compose.runOnIdle { state.value = state.value.copy(
            health = CompanionHealthSnapshot(status = "paired", workEnabled = false)) }
        compose.onNodeWithText("Look at files on your PC").assertDoesNotExist()
        press("Replace file pairing")
        compose.onNodeWithText("Pair Orbit PC Companion").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Look at files on your PC").assertDoesNotExist()
        press("Keep current pairing")
        compose.onNodeWithText("Remove from phone").assertDoesNotExist()
        press("End file access")
        press("Remove from phone")
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertEquals(0, removals); assertEquals(1, checks) }
        press("Remove from phone")
        compose.onNodeWithText("Remove").performClick()
        compose.runOnIdle { assertEquals(1, removals); state.value = CompanionUiState() }
        compose.onNodeWithText("PC files").assertDoesNotExist()
    }
}
