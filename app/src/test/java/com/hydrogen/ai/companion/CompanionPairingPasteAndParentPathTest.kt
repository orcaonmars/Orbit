package com.hydrogen.ai.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pasting the Companion dashboard's pairing text, and walking up from a folder on the PC. */
class CompanionPairingPasteAndParentPathTest {

    // Pairing text copied from the dashboard

    @Test
    fun bothDashboardLinesPastedIntoTheIdFieldFillBothValues() {
        val parsed = CompanionPairingInputParser.normalize("Pairing ID: pair_abc\nPairing code: 123-456", "")
        assertEquals(ParsedPairingInputs("pair_abc", "123-456"), parsed)
    }

    @Test
    fun windowsLineEndingsInThePastedTextAreHandled() {
        val parsed = CompanionPairingInputParser.normalize("Pairing ID: pair_abc\r\nPairing code: 111222\r\n", "")
        assertEquals(ParsedPairingInputs("pair_abc", "111222"), parsed)
    }

    @Test
    fun aTypedCodeWinsOverTheDashboardCodePastedWithTheId() {
        val parsed = CompanionPairingInputParser.normalize("Pairing ID: pair_abc\nPairing code: 123-456", " 999-000 ")
        assertEquals(ParsedPairingInputs("pair_abc", "999-000"), parsed)
    }

    @Test
    fun dashboardLabelsAreRemovedFromEachField() {
        val parsed = CompanionPairingInputParser.normalize("Pairing ID: pair_x", "Pairing code: 987654")
        assertEquals(ParsedPairingInputs("pair_x", "987654"), parsed)
    }

    @Test
    fun labelsAreMatchedWithoutCaseOrSpacing() {
        val parsed = CompanionPairingInputParser.normalize("pairing id:pair_z", "PAIRINGCODE: 42")
        assertEquals(ParsedPairingInputs("pair_z", "42"), parsed)
    }

    @Test
    fun aCodeTypedWithAnInnerSpaceIsKeptWhole() {
        val parsed = CompanionPairingInputParser.normalize("pair_1", " 123 456 ")
        assertEquals(ParsedPairingInputs("pair_1", "123 456"), parsed)
    }

    // Parent folder

    @Test
    fun blankPathsHaveNoParent() {
        assertNull(CompanionPathHelper.parentPath(""))
        assertNull(CompanionPathHelper.parentPath("   "))
    }

    @Test
    fun aBareDriveHasNoParent() {
        assertNull(CompanionPathHelper.parentPath("C:"))
    }

    @Test
    fun aWindowsFolderGoesUpOneLevel() {
        assertEquals("C:\\repo", CompanionPathHelper.parentPath("C:\\repo\\src"))
        assertEquals("C:\\repo", CompanionPathHelper.parentPath("C:\\repo\\src\\"))
        assertEquals("a", CompanionPathHelper.parentPath("a\\b"))
    }

    @Test
    fun aWindowsPathStartingWithASeparatorStopsAtTheTop() {
        assertNull(CompanionPathHelper.parentPath("\\share"))
    }

    @Test
    fun trailingSlashesAndSpacesAreIgnored() {
        assertEquals("/a", CompanionPathHelper.parentPath("/a/b/"))
        assertEquals("apps", CompanionPathHelper.parentPath("  apps/android  "))
        assertEquals(".", CompanionPathHelper.parentPath("apps/"))
    }

    @Test
    fun goingUpUndoesJoiningAChild() {
        val base = "projects/app"
        assertEquals(base, CompanionPathHelper.parentPath(CompanionPathHelper.joinPath(base, "src")))
        val windowsBase = "D:\\work\\app"
        assertEquals(windowsBase, CompanionPathHelper.parentPath(CompanionPathHelper.joinPath(windowsBase, "src")))
    }
}
