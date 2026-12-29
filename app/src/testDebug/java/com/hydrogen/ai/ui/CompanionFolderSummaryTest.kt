package com.hydrogen.ai.ui

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.hydrogen.ai.companion.WorkTaskResult
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CompanionFolderSummaryTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Application>().resources

    @Test
    fun emptyFoldersOnlySuggestUpWhenThereIsAParent() {
        val empty = WorkTaskResult(entryCount = 0)
        assertEquals("This folder is empty. Tap Up to select the parent folder.",
            companionEmptyFolderHint(resources, empty, hasParent = true))
        assertEquals("This folder is empty. Enter another folder path below.",
            companionEmptyFolderHint(resources, empty, hasParent = false))
        for (partial in listOf(empty.copy(entryCount = 2), empty.copy(truncated = true))) {
            assertEquals("The PC sent no names. Request the folder list again.",
                companionEmptyFolderHint(resources, partial, hasParent = true))
        }
    }

    @Test
    fun countsOneEntryInTheSingular() {
        assertEquals("Folder: notes, 0 entries", companionFolderSummary(resources, "notes", 0, truncated = false))
        assertEquals("Folder: notes, 1 entry", companionFolderSummary(resources, "notes", 1, truncated = false))
        assertEquals("Folder: notes, 2 entries", companionFolderSummary(resources, "notes", 2, truncated = false))
    }

    @Test
    fun keepsTheFallbackNameAndTruncationNote() {
        assertEquals("Folder: Shared folder, 1 entry (truncated)",
            companionFolderSummary(resources, null, 1, truncated = true))
    }

    @Test
    @Config(qualifiers = "zh-rCN")
    fun readsNaturallyInChinese() {
        assertEquals("这个文件夹是空的。点按“向上”选择上一级文件夹。",
            companionEmptyFolderHint(resources, WorkTaskResult(), hasParent = true))
        assertEquals("文件夹：共享文件夹，1 项（已截断）", companionFolderSummary(resources, null, 1, truncated = true))
    }
}
