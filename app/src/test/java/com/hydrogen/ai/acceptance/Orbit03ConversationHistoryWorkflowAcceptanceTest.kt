package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.CodeHighlighter
import com.hydrogen.ai.model.CodeTokenKind
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.ConversationTitler
import com.hydrogen.ai.model.MarkdownParser
import com.hydrogen.ai.model.MdBlock
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit03ConversationHistoryWorkflowAcceptanceTest {

    private fun msg(
        id: String,
        role: MessageRole,
        content: String = "text $id",
        status: MessageStatus = MessageStatus.COMPLETED
    ) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = role,
        content = content,
        createdAtEpochMs = 10,
        status = status,
        hasSideEffectsInProgress = status != MessageStatus.COMPLETED
    )

    private fun chat(title: String, messages: List<ChatMessage>) = Conversation(
        id = "src",
        title = title,
        createdAtEpochMs = 1,
        updatedAtEpochMs = 2,
        messages = messages
    )

    private fun ids(prefix: String): () -> String {
        var n = 0
        return { "$prefix${n++}" }
    }

    private fun fourTurns(lastReply: String = "text a2") = listOf(
        msg("u1", MessageRole.USER),
        msg("a1", MessageRole.ASSISTANT),
        msg("u2", MessageRole.USER),
        msg("a2", MessageRole.ASSISTANT, lastReply)
    )

    @Test
    fun firstQuestionWithCodeTitlesTheChatAndTheBranchRendersTheSameCode() {
        val question = "File: Main.kt\n```kotlin\nval x = 1\n```\nwhy is x unused?"
        val title = ConversationTitler.titleFor(question)
        assertEquals("Why is x unused?", title)

        val source = chat(
            title,
            listOf(msg("u1", MessageRole.USER, question), msg("a1", MessageRole.ASSISTANT, "It is never read."))
        )
        val branch = ConversationBranch.branchAt(source, "a1", "b1", 50, ids("n"))!!
        assertEquals("Why is x unused? (branch)", branch.title)
        assertEquals(question, branch.messages[0].content)

        val blocks = MarkdownParser.parse(branch.messages[0].content)
        assertEquals(MarkdownParser.parse(question), blocks)
        assertEquals(3, blocks.size)
        val code = blocks[1] as MdBlock.CodeBlock
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1", code.code)
        assertTrue(code.closed)
        assertEquals(
            "why is x unused?",
            (blocks[2] as MdBlock.Paragraph).spans.joinToString("") { it.text }
        )

        val tokens = CodeHighlighter.tokenize(code.code, code.language)
        assertEquals(
            listOf("val"),
            tokens.filter { it.kind == CodeTokenKind.KEYWORD }.map { code.code.substring(it.start, it.end) }
        )
        assertEquals(
            listOf("1"),
            tokens.filter { it.kind == CodeTokenKind.NUMBER }.map { code.code.substring(it.start, it.end) }
        )
    }

    @Test
    fun branchingAtAReplyBeingRegeneratedKeepsNeitherTheStreamingNorTheHiddenOldReply() {
        val regenerating = MessageVersions.addVersion(
            fourTurns("first answer"),
            3,
            msg("a2b", MessageRole.ASSISTANT, "", MessageStatus.STREAMING)
        )
        val source = chat("Trip ideas", regenerating)

        var calls = 0
        val branch = ConversationBranch.branchAt(source, "a2b", "b1", 50) { "n${calls++}" }!!
        assertEquals(listOf("text u1", "text a1", "text u2"), branch.messages.map { it.content })
        assertEquals(6, calls)
        assertTrue(branch.messages.none { it.otherVersions.isNotEmpty() || it.hasSideEffectsInProgress })

        assertEquals(regenerating, source.messages)
        val back = MessageVersions.switchTo(source.messages, 3, 0)
        assertEquals("first answer", back[3].content)
        assertEquals(2, MessageVersions.count(back[3]))
        assertEquals(0, MessageVersions.position(back[3]))
    }

    @Test
    fun hiddenVersionContentStaysSearchableInTheSourceButIsNotCopiedIntoTheBranch() {
        val base = listOf(
            msg("u1", MessageRole.USER, "Plan the release"),
            msg("a1", MessageRole.ASSISTANT, "Sure"),
            msg("u2", MessageRole.USER, "Summarize notes-v1.txt"),
            msg("a2", MessageRole.ASSISTANT, "v1 summary")
        )
        val edited = MessageVersions.addVersion(base, 2, msg("u2b", MessageRole.USER, "Summarize notes-v2.txt")) +
            msg("a2b", MessageRole.ASSISTANT, "v2 summary")
        val source = chat(ConversationTitler.titleFor("Plan the release"), edited)

        assertTrue(source.messages.none { "notes-v1.txt" in it.content })
        assertTrue(MessageVersions.everyMessage(source.messages).any { "notes-v1.txt" in it.content })
        assertEquals(6, MessageVersions.everyMessage(source.messages).count())

        val branch = ConversationBranch.branchAt(source, "a2b", "b1", 50, ids("n"))!!
        assertEquals("Plan the release (branch)", branch.title)
        assertEquals(4, MessageVersions.everyMessage(branch.messages).count())
        assertTrue(
            MessageVersions.everyMessage(branch.messages)
                .none { "notes-v1.txt" in it.content || it.content == "v1 summary" }
        )

        val scrubbed = MessageVersions.mapEvery(source.messages) {
            it.copy(content = it.content.replace("notes-v1.txt", "removed file"))
        }
        val old = MessageVersions.switchTo(scrubbed, 2, 0)
        assertEquals("Summarize removed file", old[2].content)
        assertEquals("v1 summary", old[3].content)
        assertTrue(MessageVersions.everyMessage(scrubbed).none { "notes-v1.txt" in it.content })
    }

    @Test
    fun editingInsideABranchBuildsItsOwnVersionsAndLeavesTheSourceVersionsAlone() {
        val edited = MessageVersions.addVersion(fourTurns(), 2, msg("u2b", MessageRole.USER, "second try")) +
            msg("a2b", MessageRole.ASSISTANT, "second answer")
        val source = chat("Trip ideas", edited)

        val branch = ConversationBranch.branchAt(source, "a2b", "b1", 50, ids("n"))!!
        assertEquals(1, MessageVersions.count(branch.messages[2]))
        val branchQuestionId = branch.messages[2].id

        val branchEdited = MessageVersions.addVersion(branch.messages, 2, msg("u2c", MessageRole.USER, "third try")) +
            msg("a2c", MessageRole.ASSISTANT, "third answer")
        assertEquals(2, MessageVersions.count(branchEdited[2]))
        assertEquals(1, MessageVersions.position(branchEdited[2]))
        assertEquals(
            listOf("second try", "second answer"),
            branchEdited[2].otherVersions.single().messages.map { it.content }
        )

        assertEquals(edited, source.messages)
        assertEquals(2, MessageVersions.count(source.messages[2]))
        assertEquals(
            listOf("text u2", "text a2"),
            source.messages[2].otherVersions.single().messages.map { it.content }
        )

        val branchBack = MessageVersions.switchTo(branchEdited, 2, 0)
        assertEquals(listOf("text u1", "text a1", "second try", "second answer"), branchBack.map { it.content })
        assertEquals(branchQuestionId, branchBack[2].id)
        val sourceIds = MessageVersions.everyMessage(source.messages).map { it.id }.toSet()
        assertTrue(branchBack.none { it.id in sourceIds && it.id != "u2c" && it.id != "a2c" })
    }

    @Test
    fun branchKeepsTheSourceTitleEvenWhenTheFirstQuestionWasEdited() {
        val first = "how do I center a Box in Compose?"
        val title = ConversationTitler.titleFor(first)
        assertEquals("How do I center a Box in Compose?", title)

        val base = listOf(msg("u1", MessageRole.USER, first), msg("a1", MessageRole.ASSISTANT, "Use Alignment.Center."))
        val edited = MessageVersions.addVersion(base, 0, msg("u1b", MessageRole.USER, "debug my gradle build")) +
            msg("a1b", MessageRole.ASSISTANT, "Run with --info.")
        val source = chat(title, edited)

        val branch = ConversationBranch.branchAt(source, "a1b", "b1", 50, ids("n"))!!
        assertEquals("How do I center a Box in Compose? (branch)", branch.title)
        assertEquals(listOf("debug my gradle build", "Run with --info."), branch.messages.map { it.content })
        assertEquals("Debug my gradle build", ConversationTitler.titleFor(branch.messages[0].content))

        val original = MessageVersions.switchTo(source.messages, 0, 0)
        assertEquals(listOf(first, "Use Alignment.Center."), original.map { it.content })
        assertEquals(title, ConversationTitler.titleFor(original[0].content))
    }

    @Test
    fun switchingReplyVersionsChangesWhichCodeBlockIsRendered() {
        val oldReply = "```python\ndef f():\n    return None\n```"
        val base = listOf(
            msg("u1", MessageRole.USER, "write f in python"),
            msg("a1", MessageRole.ASSISTANT, oldReply)
        )
        val regenerated = MessageVersions.addVersion(base, 1, msg("a1b", MessageRole.ASSISTANT, "Use a lambda instead."))

        val shownNow = MarkdownParser.parse(regenerated[1].content).single() as MdBlock.Paragraph
        assertEquals("Use a lambda instead.", shownNow.spans.joinToString("") { it.text })

        val old = MessageVersions.switchTo(regenerated, 1, 0)
        val code = MarkdownParser.parse(old[1].content).single() as MdBlock.CodeBlock
        assertEquals("python", code.language)
        assertEquals("def f():\n    return None", code.code)
        assertTrue(code.closed)
        val keywords = CodeHighlighter.tokenize(code.code, code.language)
            .filter { it.kind == CodeTokenKind.KEYWORD }
            .map { code.code.substring(it.start, it.end) }
        assertEquals(listOf("def", "return", "None"), keywords)

        val branch = ConversationBranch.branchAt(chat("Write f", old), "a1", "b1", 50, ids("n"))!!
        assertEquals(oldReply, branch.messages[1].content)

        assertEquals(regenerated, MessageVersions.switchTo(old, 1, 1))
    }

    @Test
    fun titlerOutputFitsEveryBranchCounterUpToOneHundredWithASingleEllipsis() {
        val title = ConversationTitler.titleFor("supercalifragilisticexpialidociousandmorecharacters")
        assertEquals(ConversationTitler.MAX_CHARS, title.length)
        assertTrue(title.endsWith("\u2026"))

        var current = title
        for (n in 1..100) {
            current = ConversationBranch.branchTitle(current)
            val expected = if (n == 1) "$title (branch)" else "$title (branch $n)"
            assertEquals(expected, current)
            assertTrue(current.length <= ConversationBranch.MAX_TITLE)
            assertEquals(1, current.count { it == '\u2026' })
        }
    }

    @Test
    fun branchOfARegeneratedBranchCarriesOnlyTheViewedPathAndCountsTheTitleUp() {
        val regenerated = MessageVersions.addVersion(
            fourTurns("first answer"),
            3,
            msg("a2b", MessageRole.ASSISTANT, "second answer")
        )
        val source = chat("Trip ideas", regenerated)
        val branch1 = ConversationBranch.branchAt(source, "a2b", "b1", 50, ids("n"))!!
        assertEquals("Trip ideas (branch)", branch1.title)

        val branchRegenerated = MessageVersions.addVersion(
            branch1.messages,
            3,
            msg("a2c", MessageRole.ASSISTANT, "third answer")
        )
        val viewingOld = MessageVersions.switchTo(branchRegenerated, 3, 0)
        assertEquals("second answer", viewingOld[3].content)
        val branch1View = branch1.copy(messages = viewingOld)

        val branch2 = ConversationBranch.branchAt(branch1View, viewingOld[3].id, "b2", 60, ids("m"))!!
        assertEquals("Trip ideas (branch 2)", branch2.title)
        assertEquals(60L, branch2.createdAtEpochMs)
        assertEquals(
            listOf("text u1", "text a1", "text u2", "second answer"),
            branch2.messages.map { it.content }
        )
        assertTrue(branch2.messages.all { it.otherVersions.isEmpty() && it.versionIndex == 0 })

        val earlierIds = (MessageVersions.everyMessage(viewingOld) + MessageVersions.everyMessage(source.messages))
            .flatMap { sequenceOf(it.id, it.correlationId) }
            .toSet()
        assertTrue(branch2.messages.none { it.id in earlierIds || it.correlationId in earlierIds })

        assertEquals(viewingOld, branch1View.messages)
        assertEquals(2, MessageVersions.count(branch1View.messages[3]))
        assertEquals(regenerated, source.messages)
    }
}
