package com.hydrogen.ai.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Path joining, pairing input cleanup and the small value types the PC companion uses. */
class CompanionModelsHelpersTest {

    // joinPath

    @Test fun joinPathAddsOneSlashBetweenParts() {
        assertEquals("/srv/repo/docs", CompanionPathHelper.joinPath("/srv/repo", "docs"))
        assertEquals("/srv/repo/docs", CompanionPathHelper.joinPath("/srv/repo/", "/docs/"))
        assertEquals("/srv/repo/docs", CompanionPathHelper.joinPath("/srv/repo///", "docs"))
    }

    @Test fun joinPathTrimsSpacesAroundBothParts() {
        assertEquals("/srv/repo/notes.txt", CompanionPathHelper.joinPath("  /srv/repo  ", "  notes.txt  "))
    }

    @Test fun joinPathWithABlankChildKeepsTheBase() {
        assertEquals("/srv/repo", CompanionPathHelper.joinPath(" /srv/repo ", "   "))
        assertEquals("/srv/repo", CompanionPathHelper.joinPath("/srv/repo", "/"))
        assertEquals("C:\\repo", CompanionPathHelper.joinPath("C:\\repo", "\\"))
    }

    @Test fun joinPathWithAnEmptyBaseIsJustTheChild() {
        assertEquals("a.txt", CompanionPathHelper.joinPath("", "a.txt"))
        assertEquals("a.txt", CompanionPathHelper.joinPath("   ", "a.txt"))
        assertEquals("a.txt", CompanionPathHelper.joinPath(" . ", "a.txt"))
    }

    @Test fun joinPathFromTheRootKeepsOneSlash() {
        assertEquals("/etc", CompanionPathHelper.joinPath("/", "etc"))
    }

    @Test fun joinPathUsesBackslashesOnlyForPurelyWindowsPaths() {
        assertEquals("C:\\repo\\src", CompanionPathHelper.joinPath("C:\\repo\\", "src"))
        assertEquals("C:\\data", CompanionPathHelper.joinPath("C:\\", "data"))
        assertEquals("C:\\repo/sub/x", CompanionPathHelper.joinPath("C:\\repo/sub", "x"))
    }

    // Pairing input

    @Test fun plainValuesAreOnlyTrimmed() {
        val parsed = CompanionPairingInputParser.normalize("  pair_plain ", " 123456 ")
        assertEquals(ParsedPairingInputs("pair_plain", "123456"), parsed)
    }

    @Test fun blankInputsStayBlank() {
        assertEquals(ParsedPairingInputs("", ""), CompanionPairingInputParser.normalize("", "   "))
    }

    @Test fun anExplicitCodeFieldWinsOverACodePastedWithTheId() {
        val parsed = CompanionPairingInputParser.normalize("pairingId=p1 pairingCode=111111-aa", "222222-bb")
        assertEquals("p1", parsed.pairingId)
        assertEquals("222222-bb", parsed.pairingCode)
    }

    @Test fun commasAndSemicolonsEndAToken() {
        val parsed = CompanionPairingInputParser.normalize("pairingId = p2, pairingCode=333;", "")
        assertEquals("p2", parsed.pairingId)
        assertEquals("333", parsed.pairingCode)
    }

    @Test fun keysAreMatchedInAnyCaseButValuesKeepTheirCase() {
        val parsed = CompanionPairingInputParser.normalize("PAIRINGID=AbC", "PairingCode=DeF-9")
        assertEquals("AbC", parsed.pairingId)
        assertEquals("DeF-9", parsed.pairingCode)
    }

    // Session equality

    private fun session(key: ByteArray = byteArrayOf(1, 2, 3), pairedAt: Long = 100L) = CompanionSession(
        baseUrl = "http://127.0.0.1:18812",
        deviceId = "device-1",
        deviceName = "Test phone",
        keyId = "key-1",
        sessionKeyBytes = key,
        encryptedTransport = CompanionDefaults.ENCRYPTED_TRANSPORT_ID,
        pairedAtEpochSec = pairedAt
    )

    @Test fun sessionsWithTheSameKeyBytesAreEqual() {
        val a = session(byteArrayOf(1, 2, 3))
        val b = session(byteArrayOf(1, 2, 3))
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
    }

    @Test fun sessionsDifferWhenTheKeyOrPairingTimeDiffers() {
        assertNotEquals(session(byteArrayOf(1, 2, 3)), session(byteArrayOf(1, 2, 4)))
        assertNotEquals(session(pairedAt = 100L), session(pairedAt = 101L))
        assertNotEquals(session(), session().copy(deviceName = "Other phone"))
        assertFalse(session().equals("not a session"))
    }

    // Approvals and actions

    @Test fun approvalsAreUserRequestsUnlessMarkedOtherwise() {
        val plain = CompanionApproval()
        assertEquals(CompanionApproval.ORIGIN_USER, plain.origin)
        assertEquals("PENDING", plain.status)
        assertNull(plain.reason)
        assertFalse(plain.isAssistantProposed)
    }

    @Test fun onlyTheExactAssistantOriginCountsAsProposed() {
        assertTrue(CompanionApproval(origin = "assistant-proposed").isAssistantProposed)
        assertFalse(CompanionApproval(origin = "Assistant-Proposed").isAssistantProposed)
        assertFalse(CompanionApproval(origin = "assistant").isAssistantProposed)
    }

    @Test fun workActionWireNamesMatchTheirEnumNames() {
        WorkActionType.entries.forEach { assertEquals(it.name, it.wireName) }
        assertEquals("List Directory", WorkActionType.LIST_DIRECTORY.displayName)
        assertEquals("Read File Preview", WorkActionType.READ_FILE_PREVIEW.displayName)
    }

    @Test fun aNewWorkTaskIsQueuedWithNoResult() {
        val task = WorkTask()
        assertEquals("QUEUED", task.status)
        assertEquals(0, task.progressPercent)
        assertNull(task.result)
        assertNull(task.error)
        assertTrue(WorkTaskResult().entries.isEmpty())
        assertFalse(WorkTaskResult().truncated)
    }
}
