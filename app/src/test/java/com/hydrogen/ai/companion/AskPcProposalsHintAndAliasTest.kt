package com.hydrogen.ai.companion

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.SystemPromptPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AskPcProposalsHintAndAliasTest {

    private fun block(body: String, open: String = "```orbit-pc", close: String = "```") =
        "Sure.\n\n$open\n$body\n$close\n"

    private fun message(id: String, role: MessageRole, content: String) =
        ChatMessage(id = id, correlationId = id, role = role, content = content, createdAtEpochMs = 5L)

    @Test
    fun hintIsOnWhilePairedUnlessThePcSaysWorkIsOff() {
        assertTrue(AskPcProposals.hintEnabled(paired = true, workEnabled = true))
        assertTrue(AskPcProposals.hintEnabled(paired = true, workEnabled = null))
        assertFalse(AskPcProposals.hintEnabled(paired = true, workEnabled = false))
        assertFalse(AskPcProposals.hintEnabled(paired = false, workEnabled = true))
        assertFalse(AskPcProposals.hintEnabled(paired = false, workEnabled = null))
    }

    @Test
    fun withSystemHintAppendsAfterTrimmedInstructions() {
        assertEquals("Be brief.", AskPcProposals.withSystemHint("Be brief.", enabled = false))
        assertEquals(AskPcProposals.SYSTEM_HINT, AskPcProposals.withSystemHint("", enabled = true))
        assertEquals(AskPcProposals.SYSTEM_HINT, AskPcProposals.withSystemHint("  \n\t", enabled = true))
        assertEquals(
            "Be brief.\n\n" + AskPcProposals.SYSTEM_HINT,
            AskPcProposals.withSystemHint("Be brief.\n\n  ", enabled = true)
        )
    }

    @Test
    fun applySystemHintDisabledReturnsTheSameList() {
        val messages = listOf(message("u1", MessageRole.USER, "hi"))
        assertSame(messages, AskPcProposals.applySystemHint(messages, enabled = false, createdAtEpochMs = 9L))
    }

    @Test
    fun applySystemHintCreatesALeadingSystemMessage() {
        val user = message("u1", MessageRole.USER, "hi")
        val result = AskPcProposals.applySystemHint(listOf(user), enabled = true, createdAtEpochMs = 42L)
        assertEquals(2, result.size)
        val system = result[0]
        assertEquals(SystemPromptPolicy.MESSAGE_ID, system.id)
        assertEquals(SystemPromptPolicy.MESSAGE_ID, system.correlationId)
        assertEquals(MessageRole.SYSTEM, system.role)
        assertEquals(AskPcProposals.SYSTEM_HINT, system.content)
        assertEquals(42L, system.createdAtEpochMs)
        assertSame(user, result[1])

        val onlyHint = AskPcProposals.applySystemHint(emptyList(), enabled = true, createdAtEpochMs = 1L)
        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID), onlyHint.map { it.id })
    }

    @Test
    fun applySystemHintExtendsTheExistingSystemMessageInPlace() {
        val system = message(SystemPromptPolicy.MESSAGE_ID, MessageRole.SYSTEM, "Be kind.  ")
        val user = message("u1", MessageRole.USER, "hi")
        val result = AskPcProposals.applySystemHint(listOf(system, user), enabled = true, createdAtEpochMs = 99L)
        assertEquals(listOf(SystemPromptPolicy.MESSAGE_ID, "u1"), result.map { it.id })
        assertEquals("Be kind.\n\n" + AskPcProposals.SYSTEM_HINT, result[0].content)
        assertEquals(5L, result[0].createdAtEpochMs)
        assertEquals("hi", result[1].content)
    }

    @Test
    fun actionAliasesMapToTheTwoReadOnlyActions() {
        for (alias in listOf("preview", "read", "read_file", "READ-FILE", "read-file-preview", "Read_File_Preview")) {
            val p = AskPcProposals.parse(block("action: $alias\npath: C:\\Notes\\a.txt"))
            assertEquals("alias $alias", WorkActionType.READ_FILE_PREVIEW, p?.actionType)
            assertEquals("Preview a file", p!!.actionLabel)
        }
        for (alias in listOf("list", "LIST_FOLDER", "list-directory", "list_directory")) {
            val p = AskPcProposals.parse(block("action: $alias\npath: C:\\Notes"))
            assertEquals("alias $alias", WorkActionType.LIST_DIRECTORY, p?.actionType)
            assertEquals("List a folder", p!!.actionLabel)
        }
        assertNull(AskPcProposals.parse(block("action: list folder\npath: C:\\Notes")))
    }

    @Test
    fun unknownKeysAreIgnoredButAKeylessLineRejectsTheBlock() {
        val p = AskPcProposals.parse(block("note: ignore me\naction: list\n\npath: D:\\Docs\nreason: Check: the plan"))!!
        assertEquals("D:\\Docs", p.targetPath)
        assertEquals("Check: the plan", p.reason)
        assertNull(AskPcProposals.parse(block(": orphan\naction: list\npath: D:\\Docs")))
    }

    @Test
    fun fenceVariants() {
        val body = "action: list\npath: D:\\Docs"
        assertEquals("D:\\Docs", AskPcProposals.parse(block(body, open = "```ORBIT-PC"))?.targetPath)
        assertEquals("D:\\Docs", AskPcProposals.parse(block(body, open = "``` orbit-pc "))?.targetPath)
        assertEquals("D:\\Docs", AskPcProposals.parse(block(body, open = "````orbit-pc", close = "````"))?.targetPath)
        assertEquals("D:\\Docs", AskPcProposals.parse(block(body, close = "`````"))?.targetPath)
        // A closing fence shorter than the opening one leaves the block open.
        assertNull(AskPcProposals.parse("````orbit-pc\n$body\n```"))
    }

    @Test
    fun tildeFenceIsAnOrdinaryFenceNotAProposal() {
        val content = "Example:\n~~~orbit-pc\naction: list\npath: D:\\Docs\n~~~\n"
        assertNull(AskPcProposals.parse(content))
        assertEquals(content, AskPcProposals.displayText(content))
    }

    @Test
    fun closingFenceWithTrailingTextDoesNotClose() {
        val content = "Hi.\n\n```orbit-pc\naction: list\npath: D:\\Docs\n``` end"
        assertNull(AskPcProposals.parse(content))
        assertEquals("Hi.", AskPcProposals.displayText(content))
    }

    @Test
    fun cleanPathNormalisesAndBoundsLength() {
        assertEquals("C:\\Work\\sample", AskPcProposals.cleanPath(" C:/Work/sample/ "))
        assertEquals("C:\\a\\b", AskPcProposals.cleanPath("C:\\a/b"))
        assertEquals("d:\\a.txt", AskPcProposals.cleanPath("`d:\\a.txt`"))
        assertEquals("C:\\", AskPcProposals.cleanPath("C:\\\\"))
        assertNull(AskPcProposals.cleanPath("C:"))
        assertNull(AskPcProposals.cleanPath("\"\""))
        assertNull(AskPcProposals.cleanPath("\"C:\\a"))
        assertNull(AskPcProposals.cleanPath("C:\\ a"))
        assertNull(AskPcProposals.cleanPath("C:\\a \\b"))
        val atLimit = "C:\\" + "a".repeat(AskPcProposals.MAX_PATH_LENGTH - 3)
        assertEquals(atLimit, AskPcProposals.cleanPath(atLimit))
        assertNull(AskPcProposals.cleanPath(atLimit + "a"))
    }

    @Test
    fun targetNameUsesTheLastSegment() {
        assertEquals("Work", AskPcProposal(WorkActionType.LIST_DIRECTORY, "D:\\Work\\", null).targetName)
        assertEquals("D:\\", AskPcProposal(WorkActionType.LIST_DIRECTORY, "D:\\", null).targetName)
        assertEquals("List D:\\", AskPcProposal(WorkActionType.LIST_DIRECTORY, "D:\\", null).summary)
    }
}
