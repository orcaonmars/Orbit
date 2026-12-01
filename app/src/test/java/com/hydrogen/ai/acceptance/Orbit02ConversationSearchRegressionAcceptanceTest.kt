package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.ChatListGrouping
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ChatSearch
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class Orbit02ConversationSearchRegressionAcceptanceTest {

    private val e = ChatSearch.ELLIPSIS
    private val utc: ZoneId = ZoneId.of("UTC")
    private val now = Instant.parse("2026-11-20T12:00:00Z").toEpochMilli()
    private val rocket = "\uD83D\uDE80"

    private fun message(id: String, content: String, role: MessageRole = MessageRole.USER) = ChatMessage(
        id = id,
        correlationId = "c-$id",
        role = role,
        content = content,
        createdAtEpochMs = 1L
    )

    private fun chat(
        id: String,
        title: String,
        texts: List<String>,
        updatedAt: Long = 1L,
        createdAt: Long = updatedAt,
        projectId: String? = null
    ) = Conversation(
        id = id,
        title = title,
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = updatedAt,
        messages = texts.mapIndexed { i, text -> message("$id-$i", text) },
        projectId = projectId
    )

    private fun assertNoLoneSurrogate(value: String) {
        for (i in value.indices) {
            if (Character.isHighSurrogate(value[i])) {
                assertTrue("lone high surrogate at $i", i + 1 < value.length && Character.isLowSurrogate(value[i + 1]))
            }
            if (Character.isLowSurrogate(value[i])) {
                assertTrue("lone low surrogate at $i", i > 0 && Character.isHighSurrogate(value[i - 1]))
            }
        }
    }

    @Test
    fun previewOverEmojiWalledMatchKeepsWholeEmojiAndExactHighlight() {
        // TARGET sits at index 101 between two unbroken runs of 50 rockets, so both snippet edges
        // land on a low surrogate and both surrogate guards in the snippet code must step back or forward.
        val content = rocket.repeat(50) + "aTARGETb" + rocket.repeat(50)
        val conversation = chat("launch", "Launch log", listOf(content))

        val preview = ConversationListTools.preview(conversation, "target")!!

        val expectedSnippet = e + rocket.repeat(32) + "aTARGETb" + rocket.repeat(32) + e
        assertEquals(expectedSnippet, preview.snippet)
        assertNoLoneSurrogate(preview.snippet!!)
        assertEquals(listOf(66..71), preview.snippetHighlights)
        assertEquals("TARGET", preview.snippet!!.substring(preview.snippetHighlights.single()))
        assertEquals(emptyList<IntRange>(), preview.titleHighlights)
        assertEquals(1, preview.matchingMessages)

        assertEquals(listOf(3..4), ChatSearch.matchRanges("go $rocket now", rocket))
    }

    @Test
    fun markdownSymbolQueryWithDiaeresisFallsBackToRawTextAndHighlightsExactly() {
        // plain() removes '_', so the plain-text pass cannot match and the snippet must come from the
        // whitespace-collapsed original text. Folding still has to map the precomposed "ï" back to one char.
        val conversation = chat(
            "settings",
            "Settings",
            listOf("naive mode notes", "Le mode\n na\u00EFve_mode est actif")
        )
        val expected = ConversationListTools.SearchPreview(
            snippet = "Le mode na\u00EFve_mode est actif",
            snippetHighlights = listOf(8..17),
            titleHighlights = emptyList(),
            matchingMessages = 1
        )

        assertEquals(expected, ConversationListTools.preview(conversation, "na\u00EFve_mode"))
        assertEquals(expected, ConversationListTools.preview(conversation, "NA\u00CFVE_MODE"))
        assertEquals(listOf(conversation), ConversationListTools.filter(listOf(conversation), " NA\u00CFVE_MODE "))
    }

    @Test
    fun turkishDottedCapitalIFoldsToAsciiInTitleAndMessageHighlights() {
        val title = "\u0130stanbul gezisi"
        val conversation = chat("trip", title, listOf("Plan for istanbul in May"))

        assertEquals(listOf(conversation), ConversationListTools.filter(listOf(conversation), "ISTANBUL"))
        assertEquals(
            ConversationListTools.SearchPreview(
                snippet = "Plan for istanbul in May",
                snippetHighlights = listOf(9..16),
                titleHighlights = listOf(0..7),
                matchingMessages = 1
            ),
            ConversationListTools.preview(conversation, "ISTANBUL")
        )
        assertTrue(ChatSearch.hasMatch(title, "istanbul"))
        assertEquals(listOf(12..16), ChatSearch.matchRanges("\u0130STANBUL ve \u0130zmir", "izmir"))
    }

    @Test
    fun hangulComposedAndConjoiningJamoSpellingsMatchWholeSyllables() {
        val composedText = "\uD55C\uAD6D\uC5B4 \uC218\uC5C5" // 한국어 수업
        val composedQuery = "\uD55C\uAD6D" // 한국
        val jamoQuery = "\u1112\u1161\u11AB\u1100\u116E\u11A8" // 한국 as conjoining jamo
        val jamoText = "$jamoQuery class"

        assertEquals(listOf(0..1), ChatSearch.matchRanges(composedText, jamoQuery))
        assertEquals(listOf(0..5), ChatSearch.matchRanges(jamoText, composedQuery))
        assertTrue(ChatSearch.hasMatch(composedText, jamoQuery))
        assertTrue(ChatSearch.hasMatch(jamoText, composedQuery))
    }

    @Test
    fun arabicAndHebrewPointingIsIgnoredAndTrailingMarksAreHighlighted() {
        val vowelledKataba = "\u0643\u064E\u062A\u064E\u0628\u064E"
        val bareKataba = "\u0643\u062A\u0628"
        // Text vowelled, query bare: the final fatha is highlighted with its letter.
        assertEquals(listOf(0..5), ChatSearch.matchRanges("$vowelledKataba \u0627\u0644\u062F\u0631\u0633", bareKataba))
        // Text bare, query vowelled: the query's marks fold away.
        assertEquals(listOf(0..2), ChatSearch.matchRanges("$bareKataba \u062C\u062F\u064A\u062F", vowelledKataba))
        assertTrue(ChatSearch.hasMatch(vowelledKataba, bareKataba))
        assertTrue(ChatSearch.hasMatch(bareKataba, vowelledKataba))

        val pointedShalom = "\u05E9\u05B8\u05C1\u05DC\u05D5\u05B9\u05DD"
        assertEquals(listOf(0..6), ChatSearch.matchRanges(pointedShalom, "\u05E9\u05DC\u05D5\u05DD"))
        assertTrue(ChatSearch.hasMatch(pointedShalom, "\u05E9\u05DC\u05D5\u05DD"))
    }

    @Test
    fun cyrillicYoFoldsToYeAcrossLongHistoryWithDeterministicHits() {
        val filler = "Обычное сообщение без совпадений. ".repeat(10)
        val history = (0 until 400).map { i ->
            if (i % 37 == 0) "$filler\u0401лка $i" else "${filler}Сосна $i"
        }
        val expectedHits = (0 until 400).filter { it % 37 == 0 }

        fun search(query: String) = history.indices.filter { ChatSearch.hasMatch(ChatSearch.plain(history[it]), query) }

        assertEquals(expectedHits, search("ЕЛКА"))
        assertEquals(search("ЕЛКА"), search("ёлка"))

        val snippet = ChatSearch.snippet(history[370], "ЕЛКА")!!
        assertEquals("\u0401лка", snippet.substring(ChatSearch.snippetRanges(snippet, "ЕЛКА").single()))

        assertEquals(
            listOf(0..3, 7..10, 14..17),
            ChatSearch.matchRanges("\u0401лка и \u0451лка и елка", "ЕЛКА")
        )
    }

    @Test
    fun searchResultsAtCutoffAndWithBrokenTimestampsGroupWithOlderInSearchOrder() {
        val atCutoff = 946_684_800_000L // 2000-01-01T00:00Z
        val todayStamp = Instant.parse("2026-11-20T09:00:00Z").toEpochMilli()
        val conversations = listOf(
            chat("zero", "Backup restore A", listOf("restored"), updatedAt = 0L),
            chat("unrelated-old", "Unrelated", listOf("nothing"), updatedAt = -5L),
            chat("at-cutoff", "Backup restore B", listOf("restored"), updatedAt = atCutoff),
            chat("just-before-cutoff", "Backup restore C", listOf("restored"), updatedAt = atCutoff - 1),
            chat("unrelated-today", "Unrelated", listOf("nothing"), updatedAt = todayStamp),
            chat("negative-one", "Backup restore D", listOf("restored"), updatedAt = -1L),
            chat("today-backup", "Backup restore E", listOf("restored"), updatedAt = todayStamp)
        )

        val found = ConversationListTools.filter(ConversationListTools.searchable(conversations), "BACKUP")
        val groups = ChatListGrouping.group(found.map { it.id to it.updatedAtEpochMs }, now, utc)

        // A timestamp sort of "Older" would give just-before-cutoff, zero, negative-one instead.
        assertEquals(
            listOf(
                ChatListGrouping.Group("Today", listOf("today-backup")),
                ChatListGrouping.Group("2000", listOf("at-cutoff")),
                ChatListGrouping.Group("Older", listOf("zero", "just-before-cutoff", "negative-one"))
            ),
            groups
        )
    }

    @Test
    fun projectTieBreakOnUnicodeIdsUsesUtf16OrderAcrossInputPermutations() {
        val stamp = now - 3_600_000L
        // UTF-16 order puts the rocket (high surrogate D83D) before fullwidth z (FF5A);
        // code point order would put it after.
        val expected = listOf("Z", "z", "\u00E9", rocket, "\uFF5A")
        val tied = listOf("\uFF5A", "z", rocket, "Z", "\u00E9").map { id ->
            chat(id, "Notes $id", listOf("text $id"), updatedAt = stamp, projectId = "p")
        }
        val outsider = chat("a", "Notes a", listOf("text a"), updatedAt = stamp)
        val systemOnly = Conversation(
            id = "b",
            title = "System",
            createdAtEpochMs = stamp,
            updatedAtEpochMs = stamp,
            messages = listOf(message("b-0", "hidden", MessageRole.SYSTEM)),
            projectId = "p"
        )
        val all = tied + outsider + systemOnly

        for (shift in all.indices) {
            val rotated = all.drop(shift) + all.take(shift)
            assertEquals(expected, ConversationListTools.inProject(rotated, "p").map { it.id })
        }
        assertEquals(expected, ConversationListTools.inProject(all.reversed(), "p").map { it.id })

        val ordered = ConversationListTools.inProject(all, "p")
        assertEquals(
            listOf(ChatListGrouping.Group("Today", expected)),
            ChatListGrouping.group(ordered.map { it.id to it.updatedAtEpochMs }, now, utc)
        )
    }
}
