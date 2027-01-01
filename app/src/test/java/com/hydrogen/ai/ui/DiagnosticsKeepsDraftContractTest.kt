package com.hydrogen.ai.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsKeepsDraftContractTest {
    private val screen = File("src/main/java/com/hydrogen/ai/ui/ChatScreen.kt").readText()

    @Test
    fun diagnosticsOpensOverTheProviderSheetInsteadOfClosingIt() {
        // The provider form keeps its unsaved fields in its own state; closing the sheet would discard them.
        assertTrue(screen.contains("onOpenDiagnostics = { showDiagnostics = true }"))
        val diagnostics = screen.substringAfter("if (showDiagnostics) {").substringBefore("if (showCompanionSheet")
        assertFalse(diagnostics.contains("showSettings"))
        assertTrue(screen.indexOf("if (showDiagnostics) {") > screen.indexOf("RelaySettingsSheet("))
    }
}
