package com.hydrogen.ai.ui

import com.hydrogen.ai.companion.CompanionApproval
import com.hydrogen.ai.companion.CompanionDefaults
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.companion.WorkTask
import com.hydrogen.ai.companion.WorkTaskResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskPcCardModelTest {

    private val session = CompanionSession(
        baseUrl = "http://127.0.0.1:18812",
        deviceId = "dev",
        deviceName = "Phone",
        keyId = "key",
        sessionKeyBytes = ByteArray(32),
        encryptedTransport = "x25519-hkdf-aes256gcm",
        pairedAtEpochSec = 1L
    )
    private val paired = CompanionUiState(session = session)
    private val msg = "m1"

    private fun sent(status: String, polling: Boolean = false) = paired.copy(
        activeApproval = CompanionApproval(approvalId = "apr_1", status = status, origin = "assistant-proposed"),
        isPollingApproval = polling,
        askPcSends = mapOf(msg to AskPcSend(approvalId = "apr_1"))
    )

    @Test fun knownClientRefusalsHaveResourceCopyAndPeerDiagnosticsStayOpaque() {
        assertEquals(PcCardText.Resource(com.hydrogen.ai.R.string.ui_couldn_t_reach_your_pc_check_that_your_pc),
            pcErrorCopy(com.hydrogen.ai.companion.AskPcProposals.Refusal.OFFLINE.english))
        assertEquals(PcCardText.Raw("Other computer's diagnostic"),
            pcErrorCopy("Other computer's diagnostic"))
    }

    @Test
    fun `unpaired phone cannot request files using a desktop task connection`() {
        val m = AskPcCard.model(CompanionUiState(), msg)
        assertEquals(AskPcCardAction.OPEN_COMPANION, m.action)
        assertEquals(com.hydrogen.ai.R.string.ui_open_orbit_desktop, m.actionLabel)
        assertEquals(PcCardText.Resource(com.hydrogen.ai.R.string.ui_this_request_needs_pc_files_under_orbit_desktop_desktop), m.status)
        assertFalse(CompanionUiState().canManagePcFiles)
    }

    @Test
    fun rejectedFileLinksOfferRecoveryNotASendOrRun() {
        val rejected = CompanionUiState(filePairingRejected = true)
        assertTrue(rejected.canManagePcFiles)
        assertFalse(rejected.isPaired)
        val stale = sent("APPROVED").copy(health = CompanionHealthSnapshot(status = "unpaired"))
        for (state in listOf(rejected, stale)) {
            val model = AskPcCard.model(state, msg)
            assertEquals(AskPcCardAction.OPEN_COMPANION, model.action)
            assertEquals(com.hydrogen.ai.R.string.ui_reconnect_pc_files, model.actionLabel)
        }
    }

    @Test
    fun `paired with unknown health offers Send`() {
        val m = AskPcCard.model(paired, msg)
        assertEquals(AskPcCardAction.SEND, m.action)
        assertEquals(com.hydrogen.ai.R.string.ui_send_to_pc, m.actionLabel)
        assertTrue(m.actionEnabled)
    }

    @Test
    fun `no shared folders points to the companion`() {
        val m = AskPcCard.model(paired.copy(health = CompanionHealthSnapshot(status = "paired", workEnabled = false)), msg)
        assertEquals(AskPcCardAction.OPEN_COMPANION, m.action)
    }

    @Test fun checkingFilesTemporarilyHidesSendAndUseApproval() {
        for (state in listOf(paired, sent("PENDING"), sent("APPROVED"))) {
            val card = AskPcCard.model(state.copy(isCheckingHealth = true), msg)
            assertTrue(card.showProgress)
            assertNull(card.action)
        }
    }

    @Test
    fun `send is disabled while another request is busy`() {
        val m = AskPcCard.model(paired.copy(isRunningWorkTask = true), msg)
        assertEquals(AskPcCardAction.SEND, m.action)
        assertFalse(m.actionEnabled)
    }

    @Test
    fun `sending, then waiting for the PC owner`() {
        val sending = AskPcCard.model(paired.copy(askPcSends = mapOf(msg to AskPcSend(sending = true))), msg)
        assertTrue(sending.showProgress)
        assertNull(sending.action)
        val waiting = AskPcCard.model(sent("PENDING", polling = true), msg)
        assertTrue(waiting.showProgress)
        assertNull(waiting.action)
        val stopped = AskPcCard.model(sent("PENDING"), msg)
        assertEquals(AskPcCardAction.CHECK_APPROVAL, stopped.action)
    }

    @Test
    fun `only an approval from the PC offers Run`() {
        assertEquals(AskPcCardAction.RUN, AskPcCard.model(sent("APPROVED"), msg).action)
        for (status in listOf("PENDING", "DENIED", "REVOKED")) {
            assertTrue(status, AskPcCard.model(sent(status), msg).action != AskPcCardAction.RUN)
        }
        assertEquals(AskPcCardAction.SEND_AGAIN, AskPcCard.model(sent("EXPIRED"), msg).action)
    }

    @Test
    fun `an error offers a retry`() {
        val m = AskPcCard.model(paired.copy(askPcSends = mapOf(msg to AskPcSend(errorMessage = "Busy"))), msg)
        assertEquals(PcCardText.Raw("Busy"), m.status)
        assertTrue(m.isError)
        assertEquals(AskPcCardAction.SEND, m.action)
        assertEquals(com.hydrogen.ai.R.string.reply_try_again, m.actionLabel)
    }

    @Test
    fun `a newer request elsewhere leaves this card pointing at the companion`() {
        val state = sent("PENDING").copy(activeApproval = CompanionApproval(approvalId = "apr_other", status = "PENDING"))
        assertEquals(AskPcCardAction.OPEN_COMPANION, AskPcCard.model(state, msg).action)
        // Other cards are untouched by this card's send.
        assertEquals(AskPcCardAction.SEND, AskPcCard.model(sent("PENDING"), "m2").action)
    }

    @Test
    fun `task progress, result and failure`() {
        val consumed = sent("CONSUMED")
        val running = consumed.copy(activeTask = WorkTask(taskId = "t", approvalId = "apr_1", status = "RUNNING"), isRunningWorkTask = true)
        assertTrue(AskPcCard.model(running, msg).showProgress)
        assertEquals(
            AskPcCardAction.CHECK_TASK,
            AskPcCard.model(running.copy(isRunningWorkTask = false), msg).action
        )
        val done = consumed.copy(
            activeTask = WorkTask(
                taskId = "t",
                approvalId = "apr_1",
                status = "COMPLETED",
                result = WorkTaskResult(actionType = "READ_FILE_PREVIEW", fileName = "plan.txt", previewText = "hi", bytesRead = 2)
            )
        )
        assertEquals(AskPcCardAction.ADD_RESULT, AskPcCard.model(done, msg).action)
        val binary = done.copy(activeTask = done.activeTask!!.copy(result = WorkTaskResult(actionType = "READ_FILE_PREVIEW", isBinary = true)))
        assertNull(AskPcCard.model(binary, msg).action)
        val failed = consumed.copy(activeTask = WorkTask(taskId = "t", approvalId = "apr_1", status = "FAILED", error = "File not found"))
        val f = AskPcCard.model(failed, msg)
        assertTrue(f.isError)
        assertEquals(PcCardText.Resource(com.hydrogen.ai.R.string.ui_it_didn_t_finish_on_your_pc, "File not found"), f.status)
    }

    @Test
    fun `unpairing after sending says so`() {
        val m = AskPcCard.model(sent("PENDING").copy(session = null), msg)
        assertEquals(PcCardText.Resource(com.hydrogen.ai.R.string.ui_this_phone_is_no_longer_paired_with_your_pc), m.status)
        assertEquals(AskPcCardAction.OPEN_COMPANION, m.action)
    }

    @Test
    fun `base url validation rejects malformed endpoints and accepts valid ones`() {
        assertNull(CompanionPairingSheetHelper.validateBaseUrl("http://127.0.0.1:18812"))
        assertNull(CompanionPairingSheetHelper.validateBaseUrl("  https://pc.local:18812/  "))
        assertNull(CompanionPairingSheetHelper.validateBaseUrl("http://[::1]:18812"))

        assertEquals("Enter your PC's address.", CompanionPairingSheetHelper.validateBaseUrl("   "))
        assertEquals("Address cannot contain spaces.", CompanionPairingSheetHelper.validateBaseUrl("http://192.168.1.5 :18812"))
        assertEquals("Address must start with http:// or https://.", CompanionPairingSheetHelper.validateBaseUrl("ftp://192.168.1.5:18812"))
        assertEquals("Address must include a host or IP address.", CompanionPairingSheetHelper.validateBaseUrl("http://"))
        assertEquals("Port must be a number between 1 and 65535.", CompanionPairingSheetHelper.validateBaseUrl("http://127.0.0.1:99999"))
        assertEquals("Port must be a number between 1 and 65535.", CompanionPairingSheetHelper.validateBaseUrl("http://127.0.0.1:abc"))
    }

    @Test
    fun companionAcceptsTheAddressShownInItsWifiInstructions() {
        val sheet = CompanionPairingSheetHelper
        assertNull(sheet.validateBaseUrl("192.168.1.20"))
        assertNull(sheet.validateBaseUrl(" 192.168.1.5:18812 "))
        assertEquals("http://192.168.1.20:18812", sheet.normalizeBaseUrl("192.168.1.20"))
        assertEquals("http://192.168.1.5:19000", sheet.normalizeBaseUrl("192.168.1.5:19000"))
        assertTrue(sheet.canSubmitPairing(false, "192.168.1.20", "test-id", "123456"))
        assertFalse(sheet.canSubmitPairing(false, "192.168.1.20:65536", "test-id", "123456"))
        assertFalse(sheet.canSubmitPairing(false, "http://example.org", "test-id", "123456"))
        assertFalse(sheet.canSubmitPairing(false, "192.168.1.999", "test-id", "123456"))
    }

    @Test
    fun `device name and base url normalization trims and falls back safely`() {
        assertEquals("http://127.0.0.1:18812", CompanionPairingSheetHelper.normalizeBaseUrl("  http://127.0.0.1:18812  "))
        assertEquals("Pixel 9", CompanionPairingSheetHelper.normalizeDeviceName("  Pixel 9  "))
        assertEquals(CompanionDefaults.DEFAULT_DEVICE_NAME, CompanionPairingSheetHelper.normalizeDeviceName("   "))
    }

    @Test
    fun `editing the address hides results for a different PC`() {
        val checked = paired.copy(
            config = paired.config.copy(baseUrl = "http://192.168.1.20:18812"),
            health = CompanionHealthSnapshot(status = "paired"),
            statusMessage = "Connection checked."
        )
        assertEquals(checked, CompanionPairingSheetHelper.statusForAddress(checked, " 192.168.1.20/ "))
        val edited = CompanionPairingSheetHelper.statusForAddress(checked, "192.168.1.21")
        assertNull(edited.health)
        assertNull(edited.statusMessage)
        assertEquals(checked.session, edited.session)
        val failed = checked.copy(errorMessage = "Can't reach your PC.")
        assertNull(CompanionPairingSheetHelper.statusForAddress(failed, "").errorMessage)
    }

    @Test
    fun `connection hints show progress without turning all errors into connection failures`() {
        assertEquals(
            "Checking connection to your PC…",
            CompanionPairingSheetHelper.connectionStatusHint(CompanionUiState(isCheckingHealth = true))
        )
        assertEquals(
            "Completing encrypted pairing with your PC…",
            CompanionPairingSheetHelper.connectionStatusHint(CompanionUiState(isPairing = true))
        )
        assertEquals(
            "Unpairing from your PC…",
            CompanionPairingSheetHelper.connectionStatusHint(paired.copy(isRevoking = true))
        )
        assertNull(CompanionPairingSheetHelper.connectionStatusHint(paired.copy(errorMessage = "Approval expired.")))
        assertNull(CompanionPairingSheetHelper.connectionStatusHint(CompanionUiState(errorMessage = "Wrong code.")))
        assertNull(CompanionPairingSheetHelper.connectionStatusHint(paired))
    }

    @Test
    fun `canSubmitPairing requires valid address, non-busy state, and pairing credentials`() {
        assertTrue(
            CompanionPairingSheetHelper.canSubmitPairing(
                pairingBusy = false,
                baseUrl = "http://127.0.0.1:18812",
                pairingId = "pair_123",
                pairingCode = "987654"
            )
        )
        assertFalse(
            CompanionPairingSheetHelper.canSubmitPairing(
                pairingBusy = true,
                baseUrl = "http://127.0.0.1:18812",
                pairingId = "pair_123",
                pairingCode = "987654"
            )
        )
        assertFalse(
            CompanionPairingSheetHelper.canSubmitPairing(
                pairingBusy = false,
                baseUrl = "not-a-url",
                pairingId = "pair_123",
                pairingCode = "987654"
            )
        )
        assertFalse(
            CompanionPairingSheetHelper.canSubmitPairing(
                pairingBusy = false,
                baseUrl = "http://127.0.0.1:18812",
                pairingId = "pair_123",
                pairingCode = "   "
            )
        )
    }
}
