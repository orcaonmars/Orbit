package com.hydrogen.ai.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionDraftTruncationTest {

    private fun fileTask(preview: String) = WorkTask(
        taskId = "tsk_long",
        actionType = WorkActionType.READ_FILE_PREVIEW.wireName,
        targetName = "notes.txt",
        status = "COMPLETED",
        result = WorkTaskResult(
            actionType = WorkActionType.READ_FILE_PREVIEW.wireName,
            fileName = "notes.txt",
            offsetBytes = 0,
            bytesRead = preview.length,
            totalSizeBytes = preview.length.toLong(),
            isBinary = false,
            previewText = preview
        )
    )

    @Test
    fun longFilePreviewKeepsItsCodeFenceClosedBeforeTheNote() {
        val draft = CompanionPathHelper.formatWorkResultForDraft(fileTask("x".repeat(5_000)))
        assertNotNull(draft)
        val text = draft!!
        assertTrue(text.endsWith("\n```\n...(preview truncated for chat draft)"))
        val fences = text.lineSequence().count { it == "```" }
        assertEquals(2, fences)
    }

    @Test
    fun longFilePreviewNeverEndsOnHalfAnEmoji() {
        // Place an emoji so its high surrogate would be the last kept character.
        val header = "[PC File: notes.txt · bytes 0..5000 of 5000 B]"
        val room = 3_500 - header.length - 9
        val preview = "a".repeat(room - 1) + "😀" + "b".repeat(5_000 - room - 1)
        val draft = CompanionPathHelper.formatWorkResultForDraft(fileTask(preview))!!
        val body = draft.substringAfter("```\n").substringBefore("\n```")
        assertTrue(body.isNotEmpty())
        assertTrue(!body.last().isHighSurrogate())
    }

    @Test
    fun shortFilePreviewIsUnchanged() {
        val draft = CompanionPathHelper.formatWorkResultForDraft(fileTask("hello"))
        assertEquals("[PC File: notes.txt · bytes 0..5 of 5 B]\n```\nhello\n```", draft)
    }
}
