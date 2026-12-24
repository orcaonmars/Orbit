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

    private val english = String(Files.readAllBytes(Paths.get("src/main/res/values/strings.xml")), Charsets.UTF_8)

    private fun usesCopy(source: String, key: String, original: String) {
        assertTrue("Missing resource call for $key", source.contains("R.string.$key"))
        val declaration = """<string name="$key">"""
        val declared = english.substringAfter(declaration, "").substringBefore("</string>")
        assertTrue("Missing original English text for $key", declared.contains(original))
    }

    @Test fun projectSheetUsesOrbitSectionHeaderErrorAndTouchAffordances() {
        assertTrue(projectSource.contains("OrbitSectionHeader("))
        usesCopy(projectSource, "ui_enter_a_project_name", "Enter a project name.")
        assertTrue(projectSource.contains("heightIn(min = OrbitTheme.space.touch)"))
        assertTrue(projectSource.contains("heightIn(min = OrbitTheme.space.row)"))
    }

    @Test fun projectSheetPreservesDeleteAndDiscardConfirmations() {
        assertTrue(projectSource.contains("confirmDelete"))
        assertTrue(projectSource.contains("R.string.ui_delete_this_project"))
        assertTrue(projectSource.contains("confirmDiscard"))
        usesCopy(projectSource, "ui_chats_in_a_project_share_its_instructions_and_files", "only with this project\\'s chats")
    }

    @Test fun projectSheetHandlesFilePickerErrorsLoadingAndClearedNameValidation() {
        assertTrue(projectSource.contains("ActivityNotFoundException"))
        usesCopy(projectSource, "ui_no_file_picker_is_available_on_this_phone", "No file picker is available on this phone.")
        usesCopy(projectSource, "ui_reading_selected_files", "Reading selected files…")
        assertTrue(projectSource.contains("importError"))
        assertTrue(projectSource.contains("R.string.ui_dismiss_import_error"))
        assertTrue(projectSource.contains("val showNameError = !nameOk && (name.isNotEmpty() || project != null)"))
    }

    @Test fun memorySheetUsesOrbitSectionHeaderEmptyAndFullStates() {
        assertTrue(memorySource.contains("OrbitSectionHeader("))
        assertTrue(memorySource.contains("R.string.ui_add_a_note_above_to_keep_it_on_this"))
        usesCopy(memorySource, "ui_that_note_could_not_be_added_check_for_duplicates", "Check for duplicates.")
        assertTrue(memorySource.contains("heightIn(min = OrbitTheme.space.touch)"))
    }

    @Test fun memorySheetPreservesPrivacyToggleAndClearConfirmation() {
        assertTrue(memorySource.contains("Role.Switch"))
        assertTrue(memorySource.contains("R.string.ui_use_memory_in_chats"))
        assertTrue(memorySource.contains("confirmClear"))
        assertTrue(memorySource.contains("R.string.ui_forget_everything"))
    }
}
