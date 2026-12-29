package com.hydrogen.ai.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a finished PC task is written into the chat draft: directory listings and file headers. */
class CompanionDirectoryDraftTest {

    private val dot = "·"
    private val note = "\n...(preview truncated for chat draft)"

    private fun listing(
        entries: List<WorkDirectoryEntry>,
        directoryName: String? = "src",
        entryCount: Int? = entries.size,
        truncated: Boolean = false,
        targetName: String = "src",
        actionType: String = WorkActionType.LIST_DIRECTORY.wireName
    ) = WorkTask(
        taskId = "tsk_dir",
        actionType = actionType,
        targetName = targetName,
        status = "COMPLETED",
        result = WorkTaskResult(
            actionType = actionType,
            directoryName = directoryName,
            entryCount = entryCount,
            truncated = truncated,
            entries = entries
        )
    )

    @Test
    fun aDirectoryListsEachEntryWithItsKindAndSize() {
        val task = listing(
            listOf(
                WorkDirectoryEntry(name = "main", kind = "directory"),
                WorkDirectoryEntry(name = "build.gradle", kind = "file", sizeBytes = 120)
            )
        )

        assertEquals(
            "[PC Directory: src $dot 2 entries]\n- [directory] main\n- [file] build.gradle (120 B)",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }

    @Test
    fun missingNamesDoNotTurnAReportedCountIntoAnEmptyDirectory() {
        val task = listing(emptyList(), entryCount = 15, truncated = true)
        assertEquals(
            "[PC Directory: src $dot 15 entries, truncated]\n(entry names unavailable)",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }

    @Test
    fun anEmptyTruncatedListingFallsBackToTheWorkspaceName() {
        val task = listing(
            entries = emptyList(),
            directoryName = null,
            entryCount = null,
            truncated = true,
            targetName = "  "
        )

        assertEquals(
            "[PC Directory: . $dot 0 entries, truncated]\n(empty directory)",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }

    @Test
    fun theTaskTargetNamesTheDirectoryWhenTheResultDoesNot() {
        val task = listing(
            entries = listOf(WorkDirectoryEntry(name = "a.txt", kind = "file", sizeBytes = 0)),
            directoryName = null,
            entryCount = null,
            targetName = "docs"
        )

        assertEquals(
            "[PC Directory: docs $dot 1 entries]\n- [file] a.txt (0 B)",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }

    @Test
    fun theCompanionsEntryCountWinsOverTheEntriesSent() {
        val task = listing(
            entries = listOf(WorkDirectoryEntry(name = "x", kind = "other")),
            entryCount = 250,
            truncated = true
        )

        assertEquals(
            "[PC Directory: src $dot 250 entries, truncated]\n- [other] x",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }

    @Test
    fun entriesMakeItAListingEvenWithoutTheActionType() {
        val task = listing(
            entries = listOf(WorkDirectoryEntry(name = "readme", kind = "file")),
            actionType = ""
        )

        assertEquals(
            "[PC Directory: src $dot 1 entries]\n- [file] readme",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }

    @Test
    fun onlyTheFirstFiftyEntriesAreWritten() {
        val entries = (0 until 60).map { WorkDirectoryEntry(name = "f$it", kind = "file") }
        val draft = CompanionPathHelper.formatWorkResultForDraft(listing(entries, directoryName = "big"))!!

        val lines = draft.lines()
        assertEquals(51, lines.size)
        assertEquals("[PC Directory: big $dot 60 entries]", lines.first())
        assertEquals("- [file] f49", lines.last())
        assertFalse(draft.contains("f50"))
    }

    @Test
    fun aVeryLongListingIsCutAndMarked() {
        val entries = (0 until 50).map { WorkDirectoryEntry(name = "n".repeat(100) + it, kind = "file") }
        val draft = CompanionPathHelper.formatWorkResultForDraft(listing(entries))!!

        assertEquals(3_500 + note.length, draft.length)
        assertTrue(draft.startsWith("[PC Directory: src $dot 50 entries]\n- [file] "))
        assertTrue(draft.endsWith(note))
    }

    @Test
    fun aTaskWithoutAResultHasNoDraft() {
        val task = WorkTask(taskId = "tsk_none", status = "FAILED", error = "denied")
        assertNull(CompanionPathHelper.formatWorkResultForDraft(task))
    }

    @Test
    fun anEmptyFilePreviewHasNoDraft() {
        val task = WorkTask(
            taskId = "tsk_empty",
            actionType = WorkActionType.READ_FILE_PREVIEW.wireName,
            targetName = "empty.txt",
            result = WorkTaskResult(actionType = WorkActionType.READ_FILE_PREVIEW.wireName, previewText = "")
        )
        assertNull(CompanionPathHelper.formatWorkResultForDraft(task))
    }

    @Test
    fun aFileHeaderShowsTheByteRangeThatWasRead() {
        val task = WorkTask(
            taskId = "tsk_file",
            actionType = WorkActionType.READ_FILE_PREVIEW.wireName,
            targetName = "logs/a.txt",
            result = WorkTaskResult(
                actionType = WorkActionType.READ_FILE_PREVIEW.wireName,
                fileName = "a.txt",
                offsetBytes = 100,
                bytesRead = 5,
                totalSizeBytes = 1_000,
                previewText = "hello"
            )
        )

        assertEquals(
            "[PC File: a.txt $dot bytes 100..105 of 1000 B]\n```\nhello\n```",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }

    @Test
    fun aFileHeaderFallsBackToTheTargetAndZeroes() {
        val task = WorkTask(
            taskId = "tsk_file",
            actionType = WorkActionType.READ_FILE_PREVIEW.wireName,
            targetName = "notes.md",
            result = WorkTaskResult(
                actionType = WorkActionType.READ_FILE_PREVIEW.wireName,
                previewText = "hi"
            )
        )

        assertEquals(
            "[PC File: notes.md $dot bytes 0..0 of 0 B]\n```\nhi\n```",
            CompanionPathHelper.formatWorkResultForDraft(task)
        )
    }
}
