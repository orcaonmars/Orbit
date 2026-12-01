package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.AboutOrbit
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationMarkdownExporter
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.StartGreeting
import com.hydrogen.ai.model.StartIdea
import com.hydrogen.ai.model.StartIdeas
import com.hydrogen.ai.model.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Release acceptance for the onboarding path: a person opens a new chat, taps a start idea, finishes the draft,
 * sends it and later exports the chat; release notes and About copy survive the plain-text reflow used on screen.
 * All data is synthetic and every check runs on pure Kotlin objects.
 */
class Orbit15OnboardingWorkflowAcceptanceTest {

    private fun sent(id: String, content: String, status: MessageStatus = MessageStatus.COMPLETED) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = MessageRole.USER,
        content = content,
        createdAtEpochMs = 1L,
        modelId = MODEL,
        status = status,
        attachments = emptyList()
    )

    private fun chat(
        id: String,
        title: String,
        updated: Long,
        messages: List<ChatMessage>,
        temporary: Boolean = false
    ) = Conversation(
        id = id,
        title = title,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = updated,
        modelId = MODEL,
        messages = messages,
        temporary = temporary
    )

    private fun header(title: String) = "# $title\n\n_Exported from Orbit, model: ${MODEL}_\n"

    private fun idea(id: String): StartIdea = StartIdeas.ALL.first { it.id == id }

    @Test
    fun everyStartIdeaFinishedAndSentExportsAsTheTypedSentence() {
        for (idea in StartIdeas.ALL) {
            val conversation = chat("c-${idea.id}", idea.title, 2L, listOf(sent("u", idea.draft + "Porto  \n")))
            assertEquals(
                idea.id,
                header(idea.title) + "\n## You\n\n${idea.draft}Porto\n",
                ConversationMarkdownExporter.export(conversation)
            )
        }
    }

    @Test
    fun aTappedIdeaThatWasNeverSentLeavesNothingInTheExport() {
        val trip = idea("trip")
        val staged = chat("staged", trip.title, 10L, listOf(sent("u", trip.draft, MessageStatus.STAGED)))
        val untouched = chat("new", "New chat", 20L, emptyList())
        val temporary = chat("temp", trip.title, 30L, listOf(sent("t", trip.draft + "Porto")), temporary = true)

        assertEquals(header(trip.title), ConversationMarkdownExporter.export(staged))
        assertEquals("", ConversationMarkdownExporter.exportAll(listOf(staged, untouched, temporary)))

        val finished = chat("done", trip.title, 5L, listOf(sent("d", trip.draft + "Porto")))
        assertEquals(
            header(trip.title) + "\n## You\n\n${trip.draft}Porto\n",
            ConversationMarkdownExporter.exportAll(listOf(staged, finished, untouched, temporary))
        )
    }

    @Test
    fun ideasPickedForOneNewChatExportNewestFirstAndReproducibly() {
        val picked = StartIdeas.pick(2026L, 3)
        assertEquals(picked, StartIdeas.pick(2026L, 3))
        assertEquals(3, picked.map { it.title }.toSet().size)

        val chats = picked.mapIndexed { i, idea ->
            chat("c$i", idea.title, 100L + i, listOf(sent("u$i", idea.draft + "a quiet weekend")))
        }
        val expected = picked.reversed().joinToString("\n\n---\n\n") {
            header(it.title) + "\n## You\n\n${it.draft}a quiet weekend"
        } + "\n"

        val first = ConversationMarkdownExporter.exportAll(listOf(chats[1], chats[0], chats[2]))
        assertEquals(expected, first)
        assertEquals(first, ConversationMarkdownExporter.exportAll(listOf(chats[2], chats[1], chats[0])))
    }

    @Test
    fun releaseNotesAndAboutCopyHardWrappedAsPlainTextReflowBackToTheShownLines() {
        val shown = listOf(WhatsNew.TITLE, WhatsNew.SUBTITLE) +
            WhatsNew.ITEMS.flatMap { listOf(it.title, it.body) } +
            AboutOrbit.PROMISES + AboutOrbit.EARLY_NOTE + AboutOrbit.ORBIT_LICENSE_LINE
        val wrapped = shown.joinToString("\r\n\r\n") { line -> line.split(' ').joinToString("\r\n    ") }

        assertEquals(shown, AboutOrbit.reflow(wrapped))
    }

    @Test
    fun onboardingCopyUsedAsAChatTitleExportsWithoutMarkdownEscapes() {
        val lines = listOf(
            StartGreeting.greeting(9, "  Sam  "),
            StartGreeting.greeting(20, "Sam"),
            StartGreeting.greeting(2, "Sam"),
            WhatsNew.TITLE,
            AboutOrbit.WHATS_NEW,
            AboutOrbit.PRIVACY,
            AboutOrbit.LICENSES
        ) + StartGreeting.SUBLINES + StartIdeas.ALL.map { it.title } + WhatsNew.ITEMS.map { it.title }

        assertEquals("Good morning, Sam", lines[0])
        for (line in lines) {
            val conversation = chat("t", line, 2L, listOf(sent("u", "Hello")))
            assertEquals(line, header(line) + "\n## You\n\nHello\n", ConversationMarkdownExporter.export(conversation))
        }
    }

    @Test
    fun windowsTextPastedAfterAPasteDraftExportsWithUnixLineBreaks() {
        val pasteIdeas = StartIdeas.ALL.filter { it.draft.endsWith(":\n\n") }
        assertEquals(setOf("summarize", "writing", "reply"), pasteIdeas.map { it.id }.toSet())

        for (idea in pasteIdeas) {
            val conversation = chat("p", idea.title, 2L, listOf(sent("u", idea.draft + "First line\r\nSecond line\r\n")))
            val md = ConversationMarkdownExporter.export(conversation)
            assertEquals(idea.id, header(idea.title) + "\n## You\n\n${idea.draft}First line\nSecond line\n", md)
            assertFalse(idea.id, md.contains('\r'))
        }
    }

    @Test
    fun anUnclosedCodeFencePastedIntoFixMyWritingIsClosedInTheExport() {
        val writing = idea("writing")
        val pasted = "```kotlin\nval greeting = \"hi\""
        val conversation = chat("w", writing.title, 2L, listOf(sent("u", writing.draft + pasted)))

        val md = ConversationMarkdownExporter.export(conversation)

        assertEquals(header(writing.title) + "\n## You\n\n${writing.draft}$pasted\n```\n", md)
        assertTrue(md.endsWith("\n```\n"))
    }

    private companion object {
        const val MODEL = "local-model"
    }
}
