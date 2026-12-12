package com.hydrogen.ai.acceptance

import com.hydrogen.ai.companion.CompanionCapabilities
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionStatusText
import com.hydrogen.ai.ui.ChatScrollPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Acceptance contracts for the Orbit PC Companion status card wording and the chat scroll-follow policy.
 * Pure functions only, synthetic data only.
 */
class Orbit17CompanionStatusUxContractAcceptanceTest {

    private val protectedCaps = CompanionCapabilities(
        health = true,
        devicePairing = true,
        encryptedTransport = true,
        explicitApprovals = true,
        pathAllowlist = true
    )

    private val noCaps = CompanionCapabilities(
        health = true,
        devicePairing = false,
        encryptedTransport = false,
        explicitApprovals = false,
        pathAllowlist = false
    )

    private fun snapshot(
        status: String,
        workEnabled: Boolean,
        roots: Int,
        pairedPhones: Int = 0,
        caps: CompanionCapabilities = protectedCaps,
        approvalRequired: Boolean = true
    ): CompanionHealthSnapshot = CompanionHealthSnapshot(
        service = "synthetic-companion",
        version = "9.9.9",
        status = status,
        workEnabled = workEnabled,
        pairedDeviceCount = pairedPhones,
        allowlistRootCount = roots,
        capabilities = caps
    ).copy(approvalRequired = approvalRequired)

    private val safeNote = "Encrypted end to end. Every request needs your approval on the PC."
    private val unsafeWarning =
        "This PC doesn't report encryption and per-request approval. Only pair with your own Orbit PC Companion."

    @Test
    fun pairedCardMovesFromUncheckedToConnectedWithTwoSharedFolders() {
        assertEquals("Paired with your PC", CompanionStatusText.headline(paired = true))
        assertEquals(listOf("Not checked yet. Tap Check connection."), CompanionStatusText.summary(true, null))
        assertNull(CompanionStatusText.safetyNote(null))
        assertNull(CompanionStatusText.safetyWarning(null))

        val checked = snapshot(status = "paired", workEnabled = true, roots = 2, pairedPhones = 1)
        assertEquals(
            listOf("Connected to your PC.", "Orbit can ask to look inside 2 shared folders, read-only."),
            CompanionStatusText.summary(true, checked)
        )
        assertEquals(safeNote, CompanionStatusText.safetyNote(checked))
        assertNull(CompanionStatusText.safetyWarning(checked))
    }

    @Test
    fun unpairedReachablePcThenPairedWithoutSharedFoldersAsksToShareOne() {
        assertEquals("Not paired yet", CompanionStatusText.headline(paired = false))
        assertEquals(emptyList<String>(), CompanionStatusText.summary(false, null))

        val reachable = snapshot(status = "unpaired", workEnabled = false, roots = 0)
        assertEquals(
            listOf("Your PC is reachable. Pair it below to connect."),
            CompanionStatusText.summary(false, reachable)
        )

        val pairedNoFolders = snapshot(status = "paired", workEnabled = false, roots = 0, pairedPhones = 1)
        assertEquals("Paired with your PC", CompanionStatusText.headline(paired = true))
        assertEquals(
            listOf("Connected to your PC.", "No folders are shared yet. Share one in Orbit PC Companion on your PC."),
            CompanionStatusText.summary(true, pairedNoFolders)
        )
    }

    @Test
    fun pairedHealthStatusIsMatchedRegardlessOfLetterCase() {
        val expected = listOf("Connected to your PC.", "Orbit can ask to look inside 1 shared folder, read-only.")
        for (status in listOf("paired", "PAIRED", "Paired")) {
            val health = snapshot(status = status, workEnabled = true, roots = 1, pairedPhones = 1)
            assertEquals(status, expected, CompanionStatusText.summary(true, health))
        }
        val forgotten = snapshot(status = "revoked", workEnabled = false, roots = 1)
        assertEquals(emptyList<String>(), CompanionStatusText.summary(true, forgotten))
    }

    @Test
    fun losingAnyProtectionSwapsTheSafetyNoteForTheExactWarning() {
        val full = snapshot(status = "paired", workEnabled = true, roots = 1)
        assertEquals(safeNote, CompanionStatusText.safetyNote(full))
        assertNull(CompanionStatusText.safetyWarning(full))

        val degraded = listOf(
            "no encryption" to full.copy(capabilities = protectedCaps.copy(encryptedTransport = false)),
            "no approvals" to full.copy(capabilities = protectedCaps.copy(explicitApprovals = false)),
            "approval not required" to full.copy(approvalRequired = false),
            "nothing reported" to full.copy(capabilities = noCaps)
        )
        for ((label, health) in degraded) {
            assertNull(label, CompanionStatusText.safetyNote(health))
            assertEquals(label, unsafeWarning, CompanionStatusText.safetyWarning(health))
        }
    }

    @Test
    fun technicalLinesForHealthOnlyListEveryFeatureAsTurnedOff() {
        val health = snapshot(status = "unpaired", workEnabled = false, roots = 0, caps = noCaps)
        assertEquals(
            listOf(
                "Service: synthetic-companion v9.9.9 (unpaired)",
                "Shared folders: 0, PC work: off, Paired phones: 0",
                "Approval required: true",
                "Offers: none",
                "Turned off: pairing, encryption, approvals, folder allowlist, remote file read, " +
                    "remote commands, task management"
            ),
            CompanionStatusText.technicalLines(null, health)
        )
        assertEquals("Approval required: false", CompanionStatusText.technicalLines(null, health.copy(approvalRequired = false))[2])
    }

    @Test
    fun workTaskLifecycleRendersEachStepAndOnlyCompletionSaysDone() {
        val steps = listOf(
            CompanionStatusText.taskLine("PENDING", 0),
            CompanionStatusText.taskLine("QUEUED", 0),
            CompanionStatusText.taskLine("RUNNING", 10),
            CompanionStatusText.taskLine("RUNNING", 75),
            CompanionStatusText.taskLine("COMPLETED", 100)
        )
        assertEquals(
            listOf(
                "Pending on your PC",
                "Queued on your PC",
                "Running on your PC (10%)",
                "Running on your PC (75%)",
                "Done"
            ),
            steps
        )
        assertEquals("Didn't finish", CompanionStatusText.taskLine("FAILED", 60))
        assertEquals("Cancelled", CompanionStatusText.taskLine("CANCELLED", 30))
        steps.dropLast(1).forEach { assertFalse(it, it == "Done") }
    }

    @Test
    fun approvalLifecycleFromPendingThroughConsumedPointsToTheResult() {
        val waiting = CompanionStatusText.approvalLine("PENDING", waiting = true)
        assertTrue(waiting.startsWith("Waiting for explicit approval on your PC"))
        assertTrue(waiting.endsWith("nothing runs yet."))

        assertEquals(
            "Approved on your PC. Run it when you're ready.",
            CompanionStatusText.approvalLine("APPROVED", waiting = false)
        )
        assertEquals(
            "Approved and used. The task below has the result.",
            CompanionStatusText.approvalLine("CONSUMED", waiting = false)
        )
        assertEquals("Done", CompanionStatusText.taskLine("COMPLETED", 100))
        assertEquals(
            "Withdrawn on your PC. Nothing ran. You can request it again above.",
            CompanionStatusText.approvalLine("REVOKED", waiting = false)
        )
    }

    @Test
    fun unknownAndBlankStatusesFallBackToNormalizedPlainText() {
        assertEquals("Paused_by_user", CompanionStatusText.taskLine("  paused_by_user ", 0))
        assertEquals("Status unavailable", CompanionStatusText.taskLine("   ", 5))
        assertEquals(
            "Status on your PC: waiting_review.",
            CompanionStatusText.approvalLine(" Waiting_Review ", waiting = true)
        )
        assertEquals(
            "Status on your PC is unavailable. Tap Check connection.",
            CompanionStatusText.approvalLine("", waiting = true)
        )
    }

    @Test
    fun unreachableWordingDependsOnWhetherTheAddressIsLoopback() {
        assertEquals(
            "Can't reach your PC. This address only works over USB. To connect over Wi-Fi, turn on Wi-Fi mode in the " +
                "Orbit PC Companion and tap Change address.",
            CompanionStatusText.unreachable(loopback = true)
        )
        val lan = CompanionStatusText.unreachable(loopback = false)
        assertEquals(
            "Can't reach your PC. Check that the Orbit PC Companion is running and the address is right, then tap Check connection.",
            lan
        )
        assertFalse(lan.contains("Wi-Fi mode"))
    }

    @Test
    fun readingHistoryMidStreamThenReturningToEndReattachesFollow() {
        var following = true
        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))

        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = true, atEnd = false)
        assertFalse(following)
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))

        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = true, flippedVersion = false))
        assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))

        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = false, atEnd = true)
        assertTrue(following)
        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
    }

    @Test
    fun versionFlipSuppressesFollowForEveryStateAndLaterUpdatesFollowAgain() {
        for (following in listOf(true, false)) {
            for (sent in listOf(true, false)) {
                assertFalse(
                    "following=$following sent=$sent",
                    ChatScrollPolicy.shouldFollow(following, sentNewMessage = sent, flippedVersion = true)
                )
            }
        }
        val following = ChatScrollPolicy.afterUserScroll(true, towardHistory = false, atEnd = true)
        assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
    }
}
