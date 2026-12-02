package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationListToolsTest {

    @Test
    fun unicodeSeparatedRenamePreservesSearchAndWorkflowState() {
        val timestamp = 1_800_000_000_000L
        val zone = java.time.ZoneId.of("UTC")
        val first = conv("a", "Résumé plan", "ordinary message")
            .copy(createdAtEpochMs = timestamp, updatedAtEpochMs = timestamp, projectId = "p")
        val draft = conv("b", "Before", "Use **cafe\u0301** notes")
        val second = draft.copy(
            createdAtEpochMs = timestamp,
            updatedAtEpochMs = timestamp,
            projectId = "p",
            messages = (0 until 500).map { i ->
                draft.messages.single().copy(
                    id = "b-$i",
                    content = if (i == 499) draft.messages.single().content else "ordinary message $i"
                )
            }
        )
        val untouched = conv("empty", "New chat").copy(projectId = "p")
        val temporary = conv("temp", "Résumé plan", "resume plan").copy(projectId = "p", temporary = true)
        val initial = listOf(second, untouched, temporary, first)
        assertEquals(emptyList<Conversation>(), ConversationListTools.searchable(emptyList()))
        assertEquals(emptyList<ChatListGrouping.Group>(), ChatListGrouping.group(emptyList(), timestamp, zone))
        assertEquals(listOf("a", "b"), ConversationListTools.inProject(initial, "p").map { it.id })
        assertEquals(emptyList<Conversation>(), ConversationListTools.forDrawer(initial, setOf("p")))

        val cancelledTitle = ConversationListTools.normalizeTitle(" \n\t ")
        assertNull(cancelledTitle)
        val interrupted = initial.map {
            if (it.id == "b" && cancelledTitle != null) it.copy(title = cancelledTitle) else it
        }
        assertEquals(initial, interrupted)
        val title = ConversationListTools.normalizeTitle("  Résumé\u2028\u2029\u00A0plan  ")!!
        assertEquals("Résumé plan", title)
        assertEquals(title, ConversationListTools.normalizeTitle(title))
        val renamed = interrupted.map { if (it.id == "b") it.copy(title = title) else it }
        val ordered = ConversationListTools.inProject(renamed, "p")
        assertEquals(listOf("a", "b"), ordered.map { it.id })
        assertEquals(ordered, ConversationListTools.inProject(renamed.asReversed(), "p"))
        for (query in listOf("resume", "  RESUME PLAN  ", "", "resume plan", "resume plan")) {
            assertEquals(ordered, ConversationListTools.filter(ordered, query))
        }
        assertNull(ConversationListTools.preview(ordered.last(), ""))
        ordered.forEach {
            val preview = ConversationListTools.preview(it, "resume plan")!!
            assertNull(preview.snippet)
            assertEquals(listOf(0..10), preview.titleHighlights)
            assertEquals(0, preview.matchingMessages)
        }

        val matches = ConversationListTools.filter(ordered, "CAFÉ")
        assertEquals(listOf("b"), matches.map { it.id })
        val preview = ConversationListTools.preview(matches.single(), "CAFÉ")!!
        assertEquals("Use cafe\u0301 notes", preview.snippet)
        assertEquals(listOf(4..8), preview.snippetHighlights)
        assertEquals(1, preview.matchingMessages)
        val archived = renamed.map { if (it.id == "b") it.copy(archived = true) else it }
        assertEquals(listOf("a"), ConversationListTools.inProject(archived, "p").map { it.id })
        assertEquals(listOf("b"), ConversationListTools.archived(archived).map { it.id })
        val restored = archived.map { if (it.id == "b") it.copy(archived = false) else it }
        assertEquals(renamed, restored)
        val finalResults = ConversationListTools.filter(ConversationListTools.inProject(restored, "p"), "resume plan")
        val items = finalResults.map { it.id to it.updatedAtEpochMs }
        assertEquals(
            listOf(ChatListGrouping.Group("Today", listOf("a", "b"))),
            ChatListGrouping.group(items, timestamp, zone)
        )
        assertEquals(
            listOf(ChatListGrouping.Group("Yesterday", listOf("a", "b"))),
            ChatListGrouping.group(items, timestamp + 86_400_000L, zone)
        )
        assertEquals(second.copy(title = "Résumé plan"), finalResults.single { it.id == "b" })
        assertEquals(second, initial.single { it.id == "b" })
    }

    @Test
    fun renamedDuplicateTitlesKeepIdentityAndRejectQueriesThatFoldToEmpty() {
        val timestamp = 1_800_000_000_000L
        val first = conv("a", "Résumé", "cafe\u0301")
            .copy(createdAtEpochMs = timestamp, updatedAtEpochMs = timestamp, projectId = "p")
        val second = conv("b", "Other", "cafe\u0301")
            .copy(createdAtEpochMs = timestamp, updatedAtEpochMs = timestamp, projectId = "p")
        val input = listOf(second, first)
        val query = " RÉSUMÉ "
        assertEquals(listOf("a"), ConversationListTools.filter(input, query).map { it.id })

        val title = ConversationListTools.normalizeTitle("  Résumé\n ")!!
        val renamed = input.map { if (it.id == "b") it.copy(title = title) else it }
        val ordered = ConversationListTools.inProject(renamed, "p")
        assertEquals(listOf("a", "b"), ordered.map { it.id })
        assertEquals(ordered, ConversationListTools.inProject(renamed.asReversed(), "p"))
        val results = ConversationListTools.filter(ordered, query)
        assertEquals(listOf("a", "b"), results.map { it.id })
        assertEquals(listOf("Résumé", "Résumé"), results.map { it.title })
        results.forEach {
            assertEquals(listOf(0..5), ConversationListTools.preview(it, query)!!.titleHighlights)
        }
        val grouped = ChatListGrouping.group(
            results.map { it.id to it.updatedAtEpochMs },
            timestamp,
            java.time.ZoneId.of("UTC")
        )
        assertEquals(listOf("a", "b"), grouped.single().conversationIds)
        val selectedId = grouped.single().conversationIds[1]
        assertEquals(second.copy(title = title), results.single { it.id == selectedId })

        val accentOnly = "\u0301"
        results.forEach {
            assertNull(ConversationListTools.preview(it, accentOnly))
        }
        assertEquals(emptyList<Conversation>(), ConversationListTools.filter(results, accentOnly))
        assertEquals(listOf("a", "b"), ConversationListTools.filter(results, "CAFÉ").map { it.id })
    }

    private fun conv(id: String, title: String, vararg texts: String) = Conversation(
        id = id,
        title = title,
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
        messages = texts.mapIndexed { i, text ->
            ChatMessage(
                id = "$id-$i",
                correlationId = "c",
                role = MessageRole.USER,
                content = text,
                createdAtEpochMs = 1L
            )
        }
    )

    @Test
    fun acuteAccentApostropheMatchesInFilterAndPreview() {
        val text = "l\u00B4été"
        val conversation = conv("acute", "Chat", text)
        val query = "l'ete"
        assertEquals(listOf(conversation), ConversationListTools.filter(listOf(conversation), query))
        val preview = ConversationListTools.preview(conversation, query)!!
        assertEquals(text, preview.snippet)
        assertEquals(listOf(0..4), preview.snippetHighlights)
        assertEquals(1, preview.matchingMessages)
    }

    @Test
    fun filterUsesTheSameAccentInsensitiveMatchesAsPreview() {
        val titleOnly = conv("title", "Résumé", "ordinary message")
        val messageOnly = conv("message", "Chat", "Use **résumé** tips")
        val list = listOf(titleOnly, messageOnly)

        assertEquals(list, ConversationListTools.filter(list, "resume"))
        val titlePreview = ConversationListTools.preview(titleOnly, "resume")!!
        assertEquals(listOf(0..5), titlePreview.titleHighlights)
        assertNull(titlePreview.snippet)
        val messagePreview = ConversationListTools.preview(messageOnly, "resume")!!
        assertEquals("Use résumé tips", messagePreview.snippet)
        assertEquals(listOf(4..9), messagePreview.snippetHighlights)
        assertEquals(1, messagePreview.matchingMessages)
    }

    @Test
    fun drawerLeavesOutEmptyNewChatsAndTemporaryChats() {
        val list = listOf(
            conv("saved", "Trip to Kyoto", "where to eat"),
            conv("empty", "New chat"),
            conv("temp", "Secret", "just between us").copy(temporary = true)
        )

        assertEquals(listOf("saved"), ConversationListTools.forDrawer(list).map { it.id })
    }

    @Test
    fun filterMatchesTitleOrMessageTextCaseInsensitively() {
        val list = listOf(
            conv("a", "Trip to Kyoto", "where to eat"),
            conv("b", "Kotlin help", "How do I use Flow?"),
            conv("c", "New Chat")
        )

        assertEquals(list, ConversationListTools.filter(list, "   "))
        assertEquals(listOf("a"), ConversationListTools.filter(list, "kyoto").map { it.id })
        assertEquals(listOf("b"), ConversationListTools.filter(list, " FLOW ").map { it.id })
        assertEquals(emptyList<String>(), ConversationListTools.filter(list, "zzz").map { it.id })
    }

    @Test
    fun hiddenSystemMessagesAreNotSearchResults() {
        val source = conv("hidden", "Chat", "private instruction", "visible reply")
        val c = source.copy(messages = source.messages.mapIndexed { i, m ->
            if (i == 0) m.copy(role = MessageRole.SYSTEM) else m
        })
        assertEquals(emptyList<Conversation>(), ConversationListTools.filter(listOf(c), "private instruction"))
        assertNull(ConversationListTools.preview(c, "private instruction"))
        assertEquals(listOf(c), ConversationListTools.filter(listOf(c), "visible reply"))
        val systemOnly = c.copy(messages = c.messages.take(1))
        assertEquals(emptyList<Conversation>(), ConversationListTools.searchable(listOf(systemOnly)))
    }

    @Test
    fun filterFindsTextAcrossMarkdownSymbols() {
        val list = listOf(conv("a", "Chat", "say hello **world** now"), conv("b", "Other", "hello there"))
        assertEquals(listOf("a"), ConversationListTools.filter(list, "hello world").map { it.id })
    }

    @Test
    fun previewUsesNewestMatchingMessageAndHighlightsBoth() {
        val c = conv("a", "Orbit notes", "first orbit mention", "nothing here", "latest Orbit mention")
        val p = ConversationListTools.preview(c, "orbit")!!
        assertEquals("latest Orbit mention", p.snippet)
        assertEquals(listOf(7..11), p.snippetHighlights)
        assertEquals(listOf(0..4), p.titleHighlights)
        assertEquals(2, p.matchingMessages)
    }

    @Test
    fun previewForTitleOnlyMatchHasNoSnippet() {
        val p = ConversationListTools.preview(conv("a", "Trip to Kyoto", "where to eat"), "kyoto")!!
        assertNull(p.snippet)
        assertEquals(emptyList<IntRange>(), p.snippetHighlights)
        assertEquals(listOf(8..12), p.titleHighlights)
        assertEquals(0, p.matchingMessages)
    }

    @Test
    fun previewSkipsASnippetThatOnlyRepeatsTheTitle() {
        val text = "Hello there, this is a big text test"
        val p = ConversationListTools.preview(conv("a", text, text), "big")!!
        assertNull(p.snippet)
        assertEquals(listOf(23..25), p.titleHighlights)
        assertEquals(1, p.matchingMessages)
    }

    @Test
    fun previewFallsBackToAnOlderMessageWhenTheNewestOnlyRepeatsTheTitle() {
        val c = conv("a", "Plan a trip", "plan a trip to kyoto in spring", "Plan a trip")
        val p = ConversationListTools.preview(c, "trip")!!
        assertEquals("plan a trip to kyoto in spring", p.snippet)
        assertEquals(2, p.matchingMessages)
    }

    @Test
    fun previewIsNullForBlankQueryOrNoMatch() {
        val c = conv("a", "Chat", "text")
        assertNull(ConversationListTools.preview(c, "  "))
        assertNull(ConversationListTools.preview(c, "zzz"))
    }

    @Test
    fun archivedAndProjectListsSortNewestFirstWithDeterministicTieBreaks() {
        fun at(c: Conversation, updated: Long, created: Long) = c.copy(updatedAtEpochMs = updated, createdAtEpochMs = created)
        val list = listOf(
            at(conv("p-b", "B", "x").copy(projectId = "p1"), updated = 5, created = 1),
            at(conv("other", "O", "x").copy(projectId = "p2"), updated = 99, created = 99),
            at(conv("p-a", "A", "x").copy(projectId = "p1"), updated = 5, created = 1),
            at(conv("p-archived", "Z", "x").copy(projectId = "p1", archived = true), updated = 50, created = 1),
            at(conv("p-c", "C", "x").copy(projectId = "p1"), updated = 5, created = 3),
            at(conv("p-empty", "E").copy(projectId = "p1"), updated = 100, created = 100),
            at(conv("p-d", "D", "x").copy(projectId = "p1"), updated = 9, created = 1),
            at(conv("arch-z", "Z", "x").copy(archived = true), updated = 7, created = 2),
            at(conv("arch-y", "Y", "x").copy(archived = true), updated = 7, created = 2)
        )
        val expectedProject = listOf("p-d", "p-c", "p-a", "p-b")
        assertEquals(expectedProject, ConversationListTools.inProject(list, "p1").map { it.id })
        assertEquals(expectedProject, ConversationListTools.inProject(list.asReversed(), "p1").map { it.id })
        val expectedArchived = listOf("p-archived", "arch-y", "arch-z")
        assertEquals(expectedArchived, ConversationListTools.archived(list).map { it.id })
        assertEquals(expectedArchived, ConversationListTools.archived(list.asReversed()).map { it.id })
    }

    @Test
    fun normalizeTitleCollapsesWhitespaceCapsLengthAndRejectsBlank() {
        assertEquals("Weekly plan", ConversationListTools.normalizeTitle("  Weekly\n  plan \t"))
        assertNull(ConversationListTools.normalizeTitle(" \n\t "))
        val long = ConversationListTools.normalizeTitle("x".repeat(200))
        assertEquals(ConversationListTools.MAX_TITLE_LENGTH, long?.length)
    }

    @Test
    fun normalizeTitleDoesNotSplitEmojiAtLengthCap() {
        val emoji = "\uD83D\uDE80"
        val title = ConversationListTools.normalizeTitle("x".repeat(ConversationListTools.MAX_TITLE_LENGTH - 1) + emoji)!!
        assertTrue(title.length <= ConversationListTools.MAX_TITLE_LENGTH)
        assertEquals(ConversationListTools.MAX_TITLE_LENGTH - 1, title.length)
        for (index in title.indices) {
            if (Character.isHighSurrogate(title[index])) {
                assertTrue(index + 1 < title.length && Character.isLowSurrogate(title[index + 1]))
            }
        }
    }
}
