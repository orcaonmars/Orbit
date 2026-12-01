package com.hydrogen.ai.acceptance

import com.hydrogen.ai.companion.CompanionCapabilities
import com.hydrogen.ai.companion.CompanionHealthSnapshot
import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.companion.CompanionStatusText
import com.hydrogen.ai.ui.ChatScrollPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit17CompanionStatusUxBoundaryAcceptanceTest {

    private val safeCaps = CompanionCapabilities(
        health = true,
        devicePairing = true,
        encryptedTransport = true,
        explicitApprovals = true,
        pathAllowlist = true
    )

    private fun snapshot(
        service: String = "synthetic-companion",
        version: String = "9.9.9",
        status: String = "paired",
        workEnabled: Boolean = true,
        pairedDevices: Int = 1,
        roots: Int = 1,
        caps: CompanionCapabilities = safeCaps
    ) = CompanionHealthSnapshot(
        service = service,
        version = version,
        status = status,
        workEnabled = workEnabled,
        pairedDeviceCount = pairedDevices,
        allowlistRootCount = roots,
        capabilities = caps
    )

    private val unicodeSession = CompanionSession(
        baseUrl = "http://192.168.1.20:18812",
        deviceId = "dév-ñ-1",
        deviceName = "Test 的 Pixel 🚀",
        keyId = "kéy-Ω",
        sessionKeyBytes = byteArrayOf(1, 2, 3, 4),
        encryptedTransport = "x25519-hkdf-aesgcm",
        pairedAtEpochSec = 0L
    )

    @Test
    fun runningProgressClampsIntExtremesAndKeepsInteriorValues() {
        assertEquals("Running on your PC (0%)", CompanionStatusText.taskLine("RUNNING", Int.MIN_VALUE))
        assertEquals("Running on your PC (100%)", CompanionStatusText.taskLine("RUNNING", Int.MAX_VALUE))
        assertEquals("Running on your PC (1%)", CompanionStatusText.taskLine("RUNNING", 1))
        assertEquals("Running on your PC (99%)", CompanionStatusText.taskLine("RUNNING", 99))
    }

    @Test
    fun progressIsIgnoredForEveryNonRunningTaskStatus() {
        for (p in listOf(Int.MIN_VALUE, -1, 0, 100, Int.MAX_VALUE)) {
            assertEquals("Done", CompanionStatusText.taskLine("COMPLETED", p))
            assertEquals("Queued on your PC", CompanionStatusText.taskLine("QUEUED", p))
            assertEquals("Pending on your PC", CompanionStatusText.taskLine("PENDING", p))
            assertEquals("Didn't finish", CompanionStatusText.taskLine("FAILED", p))
            assertEquals("Cancelled", CompanionStatusText.taskLine("CANCELLED", p))
            assertFalse(CompanionStatusText.taskLine("FAILED", p).contains("%"))
        }
    }

    @Test
    fun unicodeUnknownStatusesAreCaseFoldedWithRootLocaleRules() {
        assertEquals("Strasse", CompanionStatusText.taskLine("straße", 0))
        assertEquals("Ünknown", CompanionStatusText.taskLine("ünknown", 0))
        assertEquals("🚀go", CompanionStatusText.taskLine("🚀GO", 0))
        assertEquals("Status on your PC: strasse.", CompanionStatusText.approvalLine("straße", waiting = false))
        assertEquals("Status on your PC: ünknown.", CompanionStatusText.approvalLine("ÜNKNOWN", waiting = true))
    }

    @Test
    fun tabsAndLineBreaksAroundStatusesAreTrimmed() {
        assertEquals("Running on your PC (40%)", CompanionStatusText.taskLine("\trunning\n", 40))
        assertEquals(
            CompanionStatusText.approvalLine("REVOKED", waiting = false),
            CompanionStatusText.approvalLine("\r\nrevoked\t", waiting = false)
        )
        assertEquals(
            "Status on your PC is unavailable. Tap Check connection.",
            CompanionStatusText.approvalLine("\t\n", waiting = true)
        )
        assertEquals("Status unavailable", CompanionStatusText.taskLine("\t \n", 5))
    }

    @Test
    fun waitingFlagOnlyChangesThePendingApprovalLine() {
        for (status in listOf("APPROVED", "CONSUMED", "DENIED", "EXPIRED", "DISCONNECTED", "REVOKED", "", "ODD")) {
            assertEquals(
                status,
                CompanionStatusText.approvalLine(status, waiting = false),
                CompanionStatusText.approvalLine(status, waiting = true)
            )
        }
        assertNotEquals(
            CompanionStatusText.approvalLine("PENDING", waiting = false),
            CompanionStatusText.approvalLine("PENDING", waiting = true)
        )
    }

    @Test
    fun pairedSummaryPluralizesLargeFolderTotals() {
        assertEquals(
            listOf("Connected to your PC.", "Orbit can ask to look inside 2 shared folders, read-only."),
            CompanionStatusText.summary(paired = true, health = snapshot(roots = 2))
        )
        assertEquals(
            listOf("Connected to your PC.", "Orbit can ask to look inside 2147483647 shared folders, read-only."),
            CompanionStatusText.summary(paired = true, health = snapshot(roots = Int.MAX_VALUE))
        )
    }

    @Test
    fun unpairedSummaryIgnoresEveryHealthDetail() {
        val unusual = snapshot(
            status = "paired",
            workEnabled = true,
            roots = 5,
            caps = safeCaps.copy(encryptedTransport = false)
        )
        assertEquals(
            listOf("Your PC is reachable. Pair it below to connect."),
            CompanionStatusText.summary(paired = false, health = unusual)
        )
    }

    @Test
    fun technicalLinesForSessionOnlyKeepUnicodeFieldsVerbatim() {
        assertEquals(
            listOf(
                "This phone: Test 的 Pixel 🚀 (dév-ñ-1)",
                "Key ID: kéy-Ω, x25519-hkdf-aesgcm",
                "Address: http://192.168.1.20:18812"
            ),
            CompanionStatusText.technicalLines(unicodeSession, null)
        )
    }

    @Test
    fun technicalLinesShowEmptyHealthFieldsAsIsAndPutHealthBeforeSession() {
        val empty = snapshot(service = "", version = "", status = "", workEnabled = false, pairedDevices = 0, roots = 0)
        val lines = CompanionStatusText.technicalLines(unicodeSession, empty)
        assertEquals(8, lines.size)
        assertEquals("Service:  v ()", lines[0])
        assertEquals("Shared folders: 0, PC work: off, Paired phones: 0", lines[1])
        assertEquals("Approval required: true", lines[2])
        assertEquals("Offers: pairing, encryption, approvals, folder allowlist", lines[3])
        assertTrue(lines[4].startsWith("Turned off: "))
        assertEquals("This phone: Test 的 Pixel 🚀 (dév-ñ-1)", lines[5])
        assertEquals("Address: http://192.168.1.20:18812", lines[7])
    }

    @Test
    fun afterUserScrollMatchesTheFullTruthTable() {
        assertFalse(ChatScrollPolicy.afterUserScroll(true, towardHistory = true, atEnd = false))
        assertFalse(ChatScrollPolicy.afterUserScroll(false, towardHistory = true, atEnd = false))
        assertFalse(ChatScrollPolicy.afterUserScroll(true, towardHistory = true, atEnd = true))
        assertFalse(ChatScrollPolicy.afterUserScroll(false, towardHistory = true, atEnd = true))
        assertTrue(ChatScrollPolicy.afterUserScroll(true, towardHistory = false, atEnd = true))
        assertTrue(ChatScrollPolicy.afterUserScroll(false, towardHistory = false, atEnd = true))
        assertTrue(ChatScrollPolicy.afterUserScroll(true, towardHistory = false, atEnd = false))
        assertFalse(ChatScrollPolicy.afterUserScroll(false, towardHistory = false, atEnd = false))
    }

    @Test
    fun attachmentStateSurvivesManyNonHistoryScrollsAwayFromTheEnd() {
        var following = true
        repeat(10_000) {
            following = ChatScrollPolicy.afterUserScroll(following, towardHistory = false, atEnd = false)
            assertTrue(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
        }
        following = ChatScrollPolicy.afterUserScroll(following, towardHistory = true, atEnd = false)
        repeat(10_000) {
            following = ChatScrollPolicy.afterUserScroll(following, towardHistory = false, atEnd = false)
            assertFalse(ChatScrollPolicy.shouldFollow(following, sentNewMessage = false, flippedVersion = false))
        }
    }
}
