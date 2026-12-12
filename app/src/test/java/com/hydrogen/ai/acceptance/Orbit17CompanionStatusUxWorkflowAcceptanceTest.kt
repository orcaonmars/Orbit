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

/**
 * Release acceptance flows for the companion status card shown alongside the chat list: the plain-language
 * status wording from [CompanionStatusText] is checked together with the scroll decisions from
 * [ChatScrollPolicy] that run while the user reads or refreshes it. All data is synthetic.
 */
class Orbit17CompanionStatusUxWorkflowAcceptanceTest {

    private val safeCaps = CompanionCapabilities(
        health = true,
        devicePairing = true,
        encryptedTransport = true,
        explicitApprovals = true,
        pathAllowlist = true
    )

    private fun health(
        status: String,
        roots: Int,
        workEnabled: Boolean,
        pairedPhones: Int,
        caps: CompanionCapabilities = safeCaps
    ) = CompanionHealthSnapshot(
        service = "hydrogen-windows-work-companion",
        version = "1.0.0",
        status = status,
        workEnabled = workEnabled,
        pairedDeviceCount = pairedPhones,
        allowlistRootCount = roots,
        capabilities = caps
    )

    private val session = CompanionSession(
        baseUrl = "http://192.168.50.20:18812",
        deviceId = "dev-accept-17",
        deviceName = "Synthetic Phone",
        keyId = "key-accept-17",
        sessionKeyBytes = byteArrayOf(0x11, 0x22, 0x33, 0x44),
        encryptedTransport = "x25519-hkdf-aesgcm",
        pairedAtEpochSec = 1_700_000_000L
    )

    @Test
    fun statusRefreshWhileReadingHistoryUpdatesTheCardWithoutPullingTheChatDown() {
        var following = true
        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = true, atEnd = false)

        val before = CompanionStatusText.summary(paired = true, health = null)
        val after = CompanionStatusText.summary(
            paired = true,
            health = health("paired", roots = 2, workEnabled = true, pairedPhones = 1)
        )

        assertEquals(listOf("Not checked yet. Tap Check connection."), before)
        assertEquals(
            listOf("Connected to your PC.", "Orbit can ask to look inside 2 shared folders, read-only."),
            after
        )
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
    }

    @Test
    fun returningToTheEndAfterAConnectionCheckResumesFollowingNewStatusLines() {
        var following = ChatScrollPolicy.afterUserScroll(true, towardHistory = true, atEnd = false)
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))

        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = false, atEnd = true)

        assertEquals("Paired with your PC", CompanionStatusText.headline(paired = true))
        assertEquals(
            "Orbit can ask to look inside 1 shared folder, read-only.",
            CompanionStatusText.summary(true, health("paired", roots = 1, workEnabled = true, pairedPhones = 1))[1]
        )
        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
    }

    @Test
    fun unreachableLanPcThenReachableUnpairedPcShowsPairingPromptAndSafetyNote() {
        val unreachable = CompanionStatusText.unreachable(loopback = false)
        assertEquals(
            "Can't reach your PC. Check that the Orbit PC Companion is running and the address is right, then tap Check connection.",
            unreachable
        )

        val reachable = health("unpaired", roots = 0, workEnabled = false, pairedPhones = 0)
        assertEquals("Not paired yet", CompanionStatusText.headline(paired = false))
        assertEquals(
            listOf("Your PC is reachable. Pair it below to connect."),
            CompanionStatusText.summary(paired = false, health = reachable)
        )
        assertEquals(
            "Encrypted end to end. Every request needs your approval on the PC.",
            CompanionStatusText.safetyNote(reachable)
        )
        assertNull(CompanionStatusText.safetyWarning(reachable))
    }

    @Test
    fun pcWithoutEncryptionShowsWarningAndTechnicalDetailsNameTheMissingProtection() {
        val unsafe = health(
            "paired",
            roots = 1,
            workEnabled = true,
            pairedPhones = 1,
            caps = safeCaps.copy(encryptedTransport = false)
        )

        assertNull(CompanionStatusText.safetyNote(unsafe))
        assertEquals(
            "This PC doesn't report encryption and per-request approval. Only pair with your own Orbit PC Companion.",
            CompanionStatusText.safetyWarning(unsafe)
        )
        val lines = CompanionStatusText.technicalLines(session = null, health = unsafe)
        assertEquals("Approval required: true", lines[2])
        assertEquals("Offers: pairing, approvals, folder allowlist", lines[3])
        assertEquals("Turned off: encryption, remote file read, remote commands, task management", lines[4])
    }

    @Test
    fun pcThatForgotThePhoneEmptiesTheSummaryWhileTechnicalDetailsKeepTheRawStatus() {
        val forgotten = health("unpaired", roots = 1, workEnabled = false, pairedPhones = 0)

        assertEquals("Paired with your PC", CompanionStatusText.headline(paired = true))
        assertEquals(emptyList<String>(), CompanionStatusText.summary(paired = true, health = forgotten))

        val lines = CompanionStatusText.technicalLines(session, forgotten)
        assertEquals("Service: hydrogen-windows-work-companion v1.0.0 (unpaired)", lines[0])
        assertEquals("Shared folders: 1, PC work: off, Paired phones: 0", lines[1])
        assertEquals("Approval required: true", lines[2])
        assertEquals("This phone: Synthetic Phone (dev-accept-17)", lines[5])
    }

    @Test
    fun fullTechnicalDetailsForAConnectedPhoneListHealthThenSessionWithoutKeyBytes() {
        val connected = health("paired", roots = 2, workEnabled = true, pairedPhones = 1)

        val lines = CompanionStatusText.technicalLines(session, connected)

        assertEquals(
            listOf(
                "Service: hydrogen-windows-work-companion v1.0.0 (paired)",
                "Shared folders: 2, PC work: on, Paired phones: 1",
                "Approval required: true",
                "Offers: pairing, encryption, approvals, folder allowlist",
                "Turned off: remote file read, remote commands, task management",
                "This phone: Synthetic Phone (dev-accept-17)",
                "Key ID: key-accept-17, x25519-hkdf-aesgcm",
                "Address: http://192.168.50.20:18812"
            ),
            lines
        )
        val all = lines.joinToString("\n")
        assertFalse(all.contains("17, 34, 51, 68"))
        assertFalse(all.contains("11223344"))
    }

    @Test
    fun approvalNotRequiredWarningPersistsAcrossRefreshesWhileTheUserStaysAttached() {
        val loose = health("paired", roots = 3, workEnabled = true, pairedPhones = 2).copy(approvalRequired = false)
        var following = true

        repeat(3) {
            following = ChatScrollPolicy.afterUserScroll(following, towardHistory = false, atEnd = true)
            assertNull(CompanionStatusText.safetyNote(loose))
            assertEquals(
                "This PC doesn't report encryption and per-request approval. Only pair with your own Orbit PC Companion.",
                CompanionStatusText.safetyWarning(loose)
            )
            assertEquals(
                "Orbit can ask to look inside 3 shared folders, read-only.",
                CompanionStatusText.summary(true, loose)[1]
            )
            assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
        }
    }

    @Test
    fun loopbackAddressAdviceAppearsWhileANewMessageStillScrollsToTheEnd() {
        val following = ChatScrollPolicy.afterUserScroll(true, towardHistory = true, atEnd = false)

        assertEquals(
            "Can't reach your PC. This address only works over USB. To connect over Wi-Fi, turn on Wi-Fi mode in the " +
                "Orbit PC Companion and tap Change address.",
            CompanionStatusText.unreachable(loopback = true)
        )
        assertNull(CompanionStatusText.safetyNote(null))
        assertNull(CompanionStatusText.safetyWarning(null))
        assertEquals(emptyList<String>(), CompanionStatusText.technicalLines(null, null))
        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = true, flippedVersion = false))
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = true, flippedVersion = true))
    }
}
