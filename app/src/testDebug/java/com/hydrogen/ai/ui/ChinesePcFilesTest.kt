package com.hydrogen.ai.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import com.hydrogen.ai.companion.CompanionApproval
import com.hydrogen.ai.companion.CompanionDefaults
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionResult
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.companion.CompanionStatusText
import com.hydrogen.ai.companion.HttpCompanionClient
import com.hydrogen.ai.companion.WorkActionType
import com.hydrogen.ai.companion.WorkTask
import com.hydrogen.ai.desktop.deskProblemCopy
import com.hydrogen.ai.ui.theme.HydrogenAITheme
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Sharing PC files with the phone set to Chinese. What Orbit says itself must not stay in English. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "zh-rCN-w360dp-h1600dp-mdpi")
class ChinesePcFilesTest {
    @get:Rule val compose = createNamedComposeRule()

    private val session = CompanionSession("http://127.0.0.1:18812", "device", "Phone", "test",
        ByteArray(32), CompanionDefaults.ENCRYPTED_TRANSPORT_ID, 1L)
    private val paired = CompanionUiState(session = session,
        health = CompanionHealthSnapshot(status = "paired", workEnabled = true))
    private val state = mutableStateOf(paired)

    private fun show() {
        compose.setContent {
            HydrogenAITheme(darkTheme = false) {
                CompanionPairingSheet(state.value, {}, { _, _ -> }, { _, _, _, _ -> }, {}, {})
            }
        }
    }

    private fun neverInEnglish(vararg words: String) {
        compose.waitForIdle()
        for (english in words) compose.onAllNodesWithText(english, substring = true).assertCountEquals(0)
    }

    /** What the phone says about an address on the Wi-Fi where nothing answers. */
    private val wifiProblem by lazy {
        val closed = ServerSocket(0).use { it.localPort }
        val client = HttpCompanionClient(lanDialAddress = { byteArrayOf(127, 0, 0, 1) })
        (runBlocking { client.checkHealth("http://192.168.1.20:$closed") } as CompanionResult.Failure).userMessage
    }

    @Test fun aPcThatCannotBeReachedOrTrustedIsExplainedInChinese() {
        show()
        for (problem in listOf(
            CompanionStatusText.unreachable(loopback = true),
            CompanionStatusText.unreachable(loopback = false),
            wifiProblem,
            "Update file sharing on your PC and pair again with a new code. Nothing was saved.",
            "This PC couldn't prove it showed you that code. Nothing was saved. Check the address and pair again with a new code.",
            "This phone is unpaired on your PC. Choose Pair again to use a new code."
        )) {
            compose.runOnIdle { state.value = paired.copy(errorMessage = problem) }
            neverInEnglish(problem)
            // The page for a new code says it too.
            compose.runOnIdle { state.value = CompanionUiState(filePairingRejected = true, errorMessage = problem) }
            neverInEnglish(problem)
        }
        assertTrue(wifiProblem.contains("192.168.1.20"))
        compose.runOnIdle { state.value = paired.copy(errorMessage = wifiProblem) }
        compose.waitForIdle()
        assertTrue(compose.onAllNodes(hasText("192.168.1.20", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun checkingAndAskingForAFileIsInChinese() {
        val waiting = CompanionApproval("apr_1", WorkActionType.LIST_DIRECTORY.wireName, "Notes", origin = CompanionApproval.ORIGIN_ASSISTANT_PROPOSED,
            reason = "synthetic reason")
        state.value = paired.copy(activeApproval = waiting,
            activeTask = WorkTask(taskId = "tsk_1", actionType = WorkActionType.READ_FILE_PREVIEW.wireName, status = "RUNNING"))
        show()
        neverInEnglish("List Directory", "Read File Preview", "Suggested by Orbit")
        for (status in listOf(
            "Pairing checked.",
            "Waiting for explicit approval on your PC (apr_1)…",
            "Approval apr_1 APPROVED on Windows PC. Ready to run.",
            "Approval apr_1: CONSUMED.",
            "Stopped waiting for approval apr_1. Tap Check Once or Wait to check again.",
            "Starting approved Read File Preview task...",
            "Staged List Directory for 'C:\\Notes'. Request PC approval when ready.",
            "Staged next chunk for C:\\a.txt from byte 4096. Request PC approval to read it.",
            "Work task tsk_1 is still active; tap Refresh Task or Cancel Task.",
            "Work task tsk_1: CANCELLED."
        )) {
            compose.runOnIdle { state.value = state.value.copy(statusMessage = status, errorMessage = null) }
            neverInEnglish(status)
        }
        for (error in listOf("Approval apr_1 was DENIED on your PC. Request it again if you still need it.",
            "Your PC stopped accepting file requests from this phone (device_revoked). Use a new code from that PC to reconnect.")) {
            compose.runOnIdle { state.value = state.value.copy(statusMessage = null, errorMessage = error) }
            neverInEnglish(error)
        }
        // The PC's own words stay as it sent them.
        compose.runOnIdle { state.value = state.value.copy(errorMessage = "Disk D: is offline") }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithText("Disk D: is offline").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun aPairingCodeThatRunsOutOnScreenSaysSoInChinese() {
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals("配对码已过期。请在电脑上显示新的配对码。", deskProblemCopy(resources, "That code expired. Show a new code on your PC."))
    }
}
