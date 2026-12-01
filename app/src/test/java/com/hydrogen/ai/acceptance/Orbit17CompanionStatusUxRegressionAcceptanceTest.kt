package com.hydrogen.ai.acceptance

import com.hydrogen.ai.companion.CompanionCapabilities
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.companion.CompanionStatusText
import com.hydrogen.ai.ui.ChatScrollPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit17CompanionStatusUxRegressionAcceptanceTest {

    private val protectedCaps = CompanionCapabilities(
        health = true,
        devicePairing = true,
        encryptedTransport = true,
        explicitApprovals = true,
        pathAllowlist = true
    )

    private fun snapshot(
        status: String,
        roots: Int,
        caps: CompanionCapabilities = protectedCaps
    ) = CompanionHealthSnapshot(
        service = "synthetic-companion",
        version = "1.0.0",
        status = status,
        workEnabled = status == "paired" && roots > 0,
        pairedDeviceCount = if (status == "paired") 1 else 0,
        allowlistRootCount = roots,
        capabilities = caps
    )

    private val syntheticSession = CompanionSession(
        baseUrl = "http://192.168.0.20:18812",
        deviceId = "device-synthetic-1",
        deviceName = "Test Phone",
        keyId = "key-synthetic-1",
        sessionKeyBytes = byteArrayOf(0x41, 0x41, 0x41, 0x41),
        encryptedTransport = "x25519-hkdf-aesgcm",
        pairedAtEpochSec = 1L
    )

    private val note = "Encrypted end to end. Every request needs your approval on the PC."
    private val warning =
        "This PC doesn't report encryption and per-request approval. Only pair with your own Orbit PC Companion."

    @Test
    fun pcWithoutPairingOrFolderAllowlistCapabilityKeepsSafetyNoteWhileTechnicalDetailsListThemTurnedOff() {
        val caps = protectedCaps.copy(devicePairing = false, pathAllowlist = false)
        val health = snapshot("paired", roots = 2, caps = caps)

        assertEquals(
            listOf("Connected to your PC.", "Orbit can ask to look inside 2 shared folders, read-only."),
            CompanionStatusText.summary(paired = true, health = health)
        )
        assertEquals(note, CompanionStatusText.safetyNote(health))
        assertNull(CompanionStatusText.safetyWarning(health))
        assertEquals(
            listOf(
                "Service: synthetic-companion v1.0.0 (paired)",
                "Shared folders: 2, PC work: on, Paired phones: 1",
                "Approval required: true",
                "Offers: encryption, approvals",
                "Turned off: pairing, folder allowlist, remote file read, remote commands, task management"
            ),
            CompanionStatusText.technicalLines(session = null, health = health)
        )
    }

    @Test
    fun forgottenPhoneStillGetsTheSafetyVerdictForTheReachablePc() {
        val forgotten = snapshot("unpaired", roots = 1)

        assertEquals("Paired with your PC", CompanionStatusText.headline(paired = true))
        assertEquals(emptyList<String>(), CompanionStatusText.summary(paired = true, health = forgotten))
        assertEquals(note, CompanionStatusText.safetyNote(forgotten))
        assertNull(CompanionStatusText.safetyWarning(forgotten))

        val unprotected = forgotten.copy(approvalRequired = false)
        assertEquals(emptyList<String>(), CompanionStatusText.summary(paired = true, health = unprotected))
        assertNull(CompanionStatusText.safetyNote(unprotected))
        assertEquals(warning, CompanionStatusText.safetyWarning(unprotected))
    }

    @Test
    fun approvalLineTreatsTaskOnlyStatusesAsUnknownWithoutClaimingApprovalOrThatNothingRan() {
        for (status in listOf("RUNNING", "COMPLETED", "QUEUED", "FAILED", "CANCELLED")) {
            val expected = "Status on your PC: ${status.lowercase()}."
            for (waiting in listOf(false, true)) {
                val line = CompanionStatusText.approvalLine(status, waiting)
                assertEquals(status, expected, line)
                assertFalse(line, line.contains("Approved"))
                assertFalse(line, line.contains("Nothing ran"))
            }
        }
    }

    @Test
    fun taskLineTreatsApprovalOnlyStatusesAsCapitalizedWordsAndIgnoresProgress() {
        val expected = mapOf("APPROVED" to "Approved", "CONSUMED" to "Consumed", "REVOKED" to "Revoked")
        for ((status, line) in expected) {
            for (progress in listOf(-5, 0, 55, 250)) {
                assertEquals("$status/$progress", line, CompanionStatusText.taskLine(status, progress))
            }
        }
        assertEquals("Revoked", CompanionStatusText.taskLine(" revoked ", 40))
        assertFalse(CompanionStatusText.taskLine("CONSUMED", 100).contains("Done"))
    }

    @Test
    fun pairedPhoneBeforeFirstCheckShowsOnlyTheCheckPromptAndSessionDetails() {
        assertEquals(
            listOf("Not checked yet. Tap Check connection."),
            CompanionStatusText.summary(paired = true, health = null)
        )
        assertNull(CompanionStatusText.safetyNote(null))
        assertNull(CompanionStatusText.safetyWarning(null))

        val lines = CompanionStatusText.technicalLines(syntheticSession, health = null)
        assertEquals(
            listOf(
                "This phone: Test Phone (device-synthetic-1)",
                "Key ID: key-synthetic-1, x25519-hkdf-aesgcm",
                "Address: http://192.168.0.20:18812"
            ),
            lines
        )
        val all = lines.joinToString("\n")
        assertFalse(all.contains("AAAA"))
        assertFalse(all.contains("65, 65"))

        assertEquals(emptyList<String>(), CompanionStatusText.summary(paired = false, health = null))
    }

    @Test
    fun sendingWhileDetachedFollowsOnceAndStreamingNeedsAReturnToTheEndToReattach() {
        var following = true
        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = true, atEnd = true)
        assertFalse(following)

        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = true, flippedVersion = false))
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))

        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = false, atEnd = false)
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))

        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = false, atEnd = true)
        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
    }
}
