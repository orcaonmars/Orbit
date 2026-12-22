package com.hydrogen.ai.model

import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchTest {
    private fun msg(text: String, role: MessageRole = MessageRole.USER) = ChatMessage("m", "turn", role, text, 1L)
    private fun chat(id: String, vararg messages: ChatMessage) = Conversation(id, id, 1L, 2L, messages = messages.toList())
    private val project = Project(id = "p", name = "Résumé workshop", instructions = "not search material")
    private val attachment = AttachmentManifestItem("a", "Field notes.pdf", "application/pdf", 8L, "content://private-store/a")

    @Test fun projectNamesMatchFoldersAndTheirFiledOrArchivedChatsOnce() {
        val filed = chat("filed", msg("Plan a workshop")).copy(projectId = project.id)
        val archived = chat("old", msg("Something else")).copy(projectId = project.id, archived = true)
        val orphan = chat("orphan", msg("Unrelated")).copy(projectId = "missing")
        val plain = chat("resume", msg("Workshop dates"))
        val chats = listOf(archived, orphan, plain, filed, filed.copy(id = "temporary", temporary = true), chat("workshop"))
        val results = ConversationListTools.searchLibrary(chats, listOf(project), "  workshop ")
        assertEquals(listOf(project), results.projects)
        assertEquals(listOf(archived, plain, filed), results.chats)
        assertNull(results.previews[archived.id])
        assertEquals("Plan a workshop", results.previews[filed.id]?.snippet)
        assertEquals(listOf(archived, plain, filed), ConversationListTools.searchLibrary(chats, listOf(project), "resume").chats)
        assertTrue(ConversationListTools.searchLibrary(chats, listOf(project), "search material").chats.isEmpty())
        assertEquals(listOf(project), ConversationListTools.searchLibrary(emptyList(), listOf(project), "RESUME").projects)
        assertTrue(ConversationListTools.searchLibrary(chats, emptyList(), " ").chats.isEmpty())
    }

    @Test fun aFreshSnapshotKeepsIdenticalHitsButNeverShowsReplacedOrDeletedText() {
        val first = chat("one", msg("rain"))
        val other = chat("two", msg("rain"))
        val results = ConversationListTools.searchLibrary(listOf(first, other), emptyList(), "rain")
        val rebuilt = first.copy()
        assertSame(rebuilt, results.currentChats(listOf(rebuilt)).single())
        assertTrue(results.currentChats(listOf(first.copy(messages = listOf(msg("sun"))))).isEmpty())
        assertTrue(results.currentChats(listOf(first.copy(temporary = true))).isEmpty())
    }

    @Test fun anEarlierVersionIsFoundOnlyWhenNothingShownMatches() {
        val question = msg("Name a tree").copy(id = "q")
        val old = msg("A redwood", MessageRole.ASSISTANT).copy(id = "old")
        val shown = MessageVersions.addVersion(listOf(question, old), 1, msg("An oak", MessageRole.ASSISTANT).copy(id = "new"))
        val chat = chat("Log", *shown.toTypedArray())

        val hit = ConversationListTools.searchLibrary(listOf(chat), emptyList(), "redwood")
        assertEquals(listOf(chat), hit.chats)
        assertEquals("A redwood", hit.previews.getValue(chat.id).snippet)
        assertEquals(1, hit.previews.getValue(chat.id).matchingMessages)
        assertEquals("An oak", ConversationListTools.preview(chat, "a")?.snippet)
        assertTrue(ConversationListTools.searchLibrary(listOf(chat), emptyList(), "birch").chats.isEmpty())
    }

    @Test fun attachmentAndMarkdownResultsAlsoOpenInsideTheChat() {
        val message = msg("See the **field** notes").copy(attachments = listOf(attachment))
        val chat = chat("Log", message, msg("Last entry"))
        val hit = ConversationListTools.searchLibrary(listOf(chat), emptyList(), "Field notes.pdf")
        assertEquals(listOf(chat), hit.chats)
        val preview = hit.previews.getValue(chat.id)
        assertEquals(1, preview.matchingMessages)
        assertTrue(preview.snippet.orEmpty().contains(attachment.displayName))
        assertFalse(preview.snippet.orEmpty().contains(attachment.localUri))
        assertEquals(listOf(0), ChatFind.matches(chat.messages, "Field notes.pdf"))
        assertTrue(ConversationListTools.searchLibrary(listOf(chat), emptyList(), "private-store").chats.isEmpty())
        val styled = msg("red**wood**")
        assertEquals(listOf(0), ChatFind.matches(listOf(styled), "redwood"))
        assertEquals("redwood", ChatFind.preview(styled, "redwood"))
    }

    @Test fun hiddenInstructionsStagedDraftsAndActionBlocksNeverSurfaceInResultsOrSnippets() {
        val proposal = msg("Visible answer.\n```orbit-pc\nprivate detail\n```", MessageRole.ASSISTANT)
        val draft = msg("private draft").copy(status = MessageStatus.STAGED)
        val history = listOf(msg("private prompt", MessageRole.SYSTEM), draft, proposal)
        val chat = chat("Saved", *history.toTypedArray()).copy(systemPrompt = "private note")
        assertEquals(emptyList<Int>(), ChatFind.matches(history, "private"))
        assertTrue(ConversationListTools.searchLibrary(listOf(chat, chat("private", draft)), emptyList(), "private").chats.isEmpty())
        val shown = ConversationListTools.preview(chat, "Visible")
        assertEquals("Visible answer.", shown?.snippet)
        assertFalse(ChatFind.preview(proposal, "Visible").contains("private"))
    }

    @Test fun openingAResultPrefersItsLatestExactPhraseOverScatteredWords() {
        val messages = listOf(msg("redwood trail"), msg("redwood **trail** map"), msg("trail by the redwood"))
        val found = ChatFind.matches(messages, "redwood trail")
        assertEquals(listOf(0, 1, 2), found)
        assertEquals(1, ChatFind.drawerPosition(messages, found, "redwood trail"))
        assertEquals(0, ChatFind.drawerPosition(messages, emptyList(), "no match"))
    }

    @Test fun aLongQueryNeverLeavesHalfAnEmojiAtTheLimit() {
        val prefix = "a".repeat(ChatFind.MAX_QUERY_LENGTH - 1)
        assertEquals(prefix, ChatFind.boundQuery(prefix + "🌙 next"))
        assertEquals(prefix + "b", ChatFind.boundQuery(prefix + "b🌙"))
        assertEquals("🌙", ChatFind.boundQuery("🌙"))
    }

    @Test fun aNewSearchCanInterruptTheScanOfOneLongChat() {
        var checks = 0
        val chat = chat("big", *Array(1000) { msg("Planning") })
        val error = runCatching {
            ConversationListTools.searchLibrary(listOf(chat), emptyList(), "planning") {
                if (++checks == 12) throw CancellationException()
            }
        }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertEquals(12, checks)
    }
}
