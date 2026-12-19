package com.hydrogen.ai.ui

import java.nio.file.Files
import java.nio.file.Paths
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regression source-contract checks for Projects and Memory management sheets. */
class ProjectsMemorySheetContractTest {
    private val projectSource = String(
        Files.readAllBytes(Paths.get("src/main/java/com/hydrogen/ai/ui/ProjectSheet.kt")),
        Charsets.UTF_8
    )
    private val memorySource = String(
        Files.readAllBytes(Paths.get("src/main/java/com/hydrogen/ai/ui/MemorySheet.kt")),
        Charsets.UTF_8
    )

    @Test fun projectSheetUsesOrbitSectionHeaderErrorAndTouchAffordances() {
        assertTrue(projectSource.contains("OrbitSectionHeader("))
        assertTrue(projectSource.contains("Enter a project name."))
        assertTrue(projectSource.contains("heightIn(min = OrbitTheme.space.touch)"))
        assertTrue(projectSource.contains("heightIn(min = OrbitTheme.space.row)"))
    }

    @Test fun projectSheetPreservesDeleteAndDiscardConfirmations() {
        assertTrue(projectSource.contains("confirmDelete"))
        assertTrue(projectSource.contains("R.string.ui_delete_this_project"))
        assertTrue(projectSource.contains("confirmDiscard"))
        assertTrue(projectSource.contains("stay on this phone"))
    }

    @Test fun projectSheetHandlesFilePickerErrorsLoadingAndClearedNameValidation() {
        assertTrue(projectSource.contains("ActivityNotFoundException"))
        assertTrue(projectSource.contains("No file picker is available on this phone."))
        assertTrue(projectSource.contains("Reading selected files…"))
        assertTrue(projectSource.contains("importError"))
        assertTrue(projectSource.contains("R.string.ui_dismiss_import_error"))
        assertTrue(projectSource.contains("val showNameError = !nameOk && (name.isNotEmpty() || project != null)"))
    }

    @Test fun memorySheetUsesOrbitSectionHeaderEmptyAndFullStates() {
        assertTrue(memorySource.contains("OrbitSectionHeader("))
        assertTrue(memorySource.contains("R.string.ui_add_a_note_above_to_keep_it_on_this"))
        assertTrue(memorySource.contains("Check for duplicates."))
        assertTrue(memorySource.contains("heightIn(min = OrbitTheme.space.touch)"))
    }

    @Test fun memorySheetPreservesPrivacyToggleAndClearConfirmation() {
        assertTrue(memorySource.contains("Role.Switch"))
        assertTrue(memorySource.contains("R.string.ui_use_memory_in_chats"))
        assertTrue(memorySource.contains("confirmClear"))
        assertTrue(memorySource.contains("R.string.ui_forget_everything"))
    }
}
