package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatListGrouping
import com.hydrogen.ai.model.ChatListGrouping.Group
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ChatSearch
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class Orbit02ConversationSearchContractAcceptanceTest {

    private val utc: ZoneId = ZoneId.of("UTC")
    private val now: Long = ZonedDateTime.of(2026, 11, 20, 12, 0, 0, 0, utc).toInstant().toEpochMilli()
    private val sixHoursMs = 6L * 60L * 60L * 1000L

    private fun message(conversationId: String, index: Int, text: String, role: MessageRole = MessageRole.USER) =
        ChatMessage(
            id = "$conversationId-$index",
            correlationId = "c",
            role = role,
            content = text,
            createdAtEpochMs = 1L
        )

    private fun conv(id: String, title: String, updatedAt: Long, vararg texts: String) = Conversation(
        id = id,
        title = title,
        createdAtEpochMs = updatedAt,
        updatedAtEpochMs = updatedAt,
        messages = texts.mapIndexed { i, text -> message(id, i, text) }
    )

    private fun words(from: Int, until: Int) = (from until until).joinToString(" ") { "word$it" }

    @Test
    fun searchThenGroupLongHistoryKeepsNewestFirstAndOlderInInputOrder() {
        val history = (0 until 300).map { i ->
            val updated = if (i % 49 == 0 && i > 0) 0L else now - i * sixHoursMs
            val text = if (i % 7 == 0) "Notes about the Résumé draft $i" else "Ordinary message $i"
            conv("c$i", "Chat $i", updated, text)
        }

        val found = ConversationListTools.filter(ConversationListTools.searchable(history), "résumé")
        val expectedAll = (0 until 300).filter { it % 7 == 0 }.map { "c$it" }
        assertEquals(expectedAll, found.map { it.id })

        val undatedIndexes = (0 until 300).filter { it % 49 == 0 && it > 0 }
        val expectedUndated = undatedIndexes.map { "c$it" }
        val expectedDated = (0 until 300).filter { it % 7 == 0 && it !in undatedIndexes }.map { "c$it" }

        val groups = ChatListGrouping.group(found.map { it.id to it.updatedAtEpochMs }, now, utc)
        assertEquals(expectedDated + expectedUndated, groups.flatMap { it.conversationIds })
        assertEquals(Group("Today", listOf("c0")), groups.first())
        assertEquals(Group("Older", expectedUndated), groups.last())
        assertEquals(groups.map { it.title }.distinct(), groups.map { it.title })

        // Distinct timestamps fully determine dated order; only "Older" follows the (reversed) input order.
        val reversedGroups = ChatListGrouping.group(found.reversed().map { it.id to it.updatedAtEpochMs }, now, utc)
        assertEquals(groups.dropLast(1), reversedGroups.dropLast(1))
        assertEquals(Group("Older", expectedUndated.reversed()), reversedGroups.last())
    }

    @Test
    fun markdownExpansionLetterInLongMessageGetsBoundedSnippetWithExactHighlight() {
        val md = words(0, 30) + " **Straße** " + words(30, 60)

        assertTrue(ChatSearch.hasMatch(ChatSearch.plain(md), "STRASSE"))
        val snippet = ChatSearch.snippet(md, "strasse")
        assertNotNull(snippet)
        snippet!!
        assertTrue(snippet.startsWith(ChatSearch.ELLIPSIS))
        assertTrue(snippet.endsWith(ChatSearch.ELLIPSIS))
        assertFalse(snippet.contains("*"))

        val range = ChatSearch.snippetRanges(snippet, "strasse").single()
        assertEquals("Straße", snippet.substring(range))
    }

    @Test
    fun previewOverLongChatUsesNewestMatchingNonSystemMessage() {
        val messages = (0 until 50).map { i ->
            message("weekly", i, if (i % 10 == 0) "Café meeting note $i" else "Ordinary update $i")
        } + message("weekly", 50, "Café secret instruction", MessageRole.SYSTEM)
        val chat = Conversation(
            id = "weekly",
            title = "Weekly sync",
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            messages = messages
        )

        assertEquals(listOf(chat), ConversationListTools.filter(listOf(chat), "café"))
        val preview = ConversationListTools.preview(chat, "café")!!
        assertEquals("Café meeting note 40", preview.snippet)
        assertEquals(listOf(0..3), preview.snippetHighlights)
        assertEquals(emptyList<IntRange>(), preview.titleHighlights)
        assertEquals(5, preview.matchingMessages)
    }

    @Test
    fun hasMatchAgreesWithMatchRangesAcrossUnicodeCorpus() {
        val texts = listOf(
            "Résumé tips",
            "Straße map",
            "smørrebrød lunch",
            "ﬁle upload",
            "Œuvre list",
            "Don’t forget",
            "state–of—the‑art",
            "cafe\u0301 time",
            "go \uD83D\uDE80 now",
            "東京タワー",
            "Ünïcödé text"
        )
        val queries = listOf(
            "resume", "strasse", "smorrebrod", "file", "oeuvre", "don't",
            "state-of", "café", "\uD83D\uDE80", "タワー", "unicode"
        )

        for ((t, text) in texts.withIndex()) {
            for ((q, query) in queries.withIndex()) {
                val ranges = ChatSearch.matchRanges(text, query)
                val has = ChatSearch.hasMatch(text, query)
                assertEquals("text=$text query=$query", t == q, has)
                assertEquals("text=$text query=$query", has, ranges.isNotEmpty())
            }
            assertFalse(ChatSearch.hasMatch(text, "zzz"))
            assertEquals(emptyList<IntRange>(), ChatSearch.matchRanges(text, "zzz"))
        }
    }

    @Test
    fun searchScopeCoversArchivedAndProjectChatsThatDrawerHides() {
        val list = listOf(
            conv("plain", "Trip", now, "Kyoto café list"),
            conv("arch", "Old trip", now, "Kyoto café archived").copy(archived = true),
            conv("proj", "Project trip", now, "Kyoto café in project").copy(projectId = "p1"),
            conv("temp", "Temp", now, "Kyoto café temp").copy(temporary = true),
            conv("empty", "Kyoto café", now)
        )

        assertEquals(listOf("plain"), ConversationListTools.forDrawer(list, setOf("p1")).map { it.id })
        assertEquals(listOf("plain", "proj"), ConversationListTools.forDrawer(list).map { it.id })

        val searchable = ConversationListTools.searchable(list)
        assertEquals(listOf("plain", "arch", "proj"), searchable.map { it.id })
        assertEquals(
            listOf("plain", "arch", "proj"),
            ConversationListTools.filter(searchable, "KYOTO CAFÉ").map { it.id }
        )
    }

    @Test
    fun renameThenSearchHighlightsAccentedTitleWithoutSnippet() {
        val original = conv("r", "New chat", now, "see you there")
        val other = conv("o", "Lunch", now, "see you")

        assertEquals(emptyList<String>(), ConversationListTools.filter(listOf(original, other), "CAFÉ").map { it.id })

        val newTitle = ConversationListTools.normalizeTitle("  Café\n\tplans  ")
        assertEquals("Café plans", newTitle)
        val renamed = original.copy(title = newTitle!!)

        assertEquals(listOf("r"), ConversationListTools.filter(listOf(renamed, other), "CAFÉ").map { it.id })
        val preview = ConversationListTools.preview(renamed, "CAFÉ")!!
        assertNull(preview.snippet)
        assertEquals(emptyList<IntRange>(), preview.snippetHighlights)
        assertEquals(listOf(0..3), preview.titleHighlights)
        assertEquals(0, preview.matchingMessages)
    }

    @Test
    fun expandedAndPlainSpellingsInOneSnippetGetSeparateOrderedRanges() {
        val text = "Gross Straße and strasse here"
        val snippet = ChatSearch.snippet(text, "strasse")
        assertEquals(text, snippet)

        val ranges = ChatSearch.snippetRanges(snippet!!, "strasse")
        assertEquals(listOf(6..11, 17..23), ranges)
        assertEquals(listOf("Straße", "strasse"), ranges.map { snippet.substring(it) })
    }

    @Test
    fun markdownTableWithAccentsBecomesSearchablePlainText() {
        val md = "| Ciudad | Año |\n|---|---|\n| Málaga | 2026 |"
        val plain = ChatSearch.plain(md)

        assertEquals("Ciudad, Año Málaga, 2026", plain)
        assertTrue(ChatSearch.hasMatch(plain, "malaga"))
        assertTrue(ChatSearch.hasMatch(plain, "ano"))
        assertEquals(listOf(12..17), ChatSearch.matchRanges(plain, "MALAGA"))
        assertEquals(plain, ChatSearch.snippet(md, "malaga"))
    }

    @Test
    fun dotlessIAndCedillaFoldToAsciiQuery() {
        val text = "kapı açık mı"

        assertTrue(ChatSearch.hasMatch(text, "KAPI ACIK"))
        val range = ChatSearch.matchRanges(text, "KAPI ACIK").single()
        assertEquals(0..8, range)
        assertEquals("kapı açık", text.substring(range))
    }

    @Test
    fun repeatedSearchOverLongHistoryIsDeterministicAndOrderPreserving() {
        val history = (0 until 500).map { i ->
            conv("h$i", "Chat $i", now - i * sixHoursMs, if (i % 13 == 0) "Résumé tips $i" else "Other $i")
        }

        val forward = ConversationListTools.filter(history, "résumé")
        assertEquals((0 until 500).count { it % 13 == 0 }, forward.size)
        assertEquals(forward.reversed(), ConversationListTools.filter(history.reversed(), "résumé"))

        val previews = forward.map { ConversationListTools.preview(it, "résumé") }
        assertEquals(previews, forward.map { ConversationListTools.preview(it, "résumé") })
        for (preview in previews) {
            preview!!
            val snippet = preview.snippet!!
            assertEquals("Résumé", snippet.substring(preview.snippetHighlights.single()))
            assertEquals(1, preview.matchingMessages)
        }
    }
}
