package com.hydrogen.ai.behavior

import com.hydrogen.ai.model.ChatListGrouping
import com.hydrogen.ai.model.ChatListGrouping.Group
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ChatSearch
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationBranch
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageVersions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class ConversationSearchWorkflowTest {

    private val utc: ZoneId = ZoneId.of("UTC")
    private val now: Long = ZonedDateTime.of(2026, 11, 30, 12, 0, 0, 0, utc).toInstant().toEpochMilli()
    private val hourMs = 3_600_000L
    private val dayMs = 24 * hourMs

    private fun message(id: String, content: String, role: MessageRole = MessageRole.USER) =
        ChatMessage(id = id, correlationId = "c-$id", role = role, content = content, createdAtEpochMs = 1L)

    private fun chat(
        id: String,
        title: String,
        messages: List<ChatMessage>,
        updatedAt: Long = now,
        createdAt: Long = 1L,
        projectId: String? = null
    ) = Conversation(
        id = id,
        title = title,
        createdAtEpochMs = createdAt,
        updatedAtEpochMs = updatedAt,
        messages = messages,
        projectId = projectId
    )

    private fun idSource(): () -> String {
        var n = 0
        return { "copy-${n++}" }
    }

    private fun editedFoodTour(): List<ChatMessage> {
        val original = listOf(
            message("u1", "Where should we eat in Kraków?"),
            message("a1", "Try pierogi near the Rynek.", MessageRole.ASSISTANT)
        )
        return MessageVersions.addVersion(original, 0, message("u1b", "Where should we eat in Gdańsk?")) +
            message("a1b", "Try fish by the Motława.", MessageRole.ASSISTANT)
    }

    @Test
    fun editedMessageIsFoundInItsEarlierVersionAndNormallyAfterSwitchingBack() {
        val edited = editedFoodTour()
        val conversation = chat("trip", "Food tour", edited)

        assertTrue(MessageVersions.everyMessage(edited).any { it.content == "Where should we eat in Kraków?" })
        assertEquals(listOf(conversation), ConversationListTools.filter(listOf(conversation), "Kraków"))
        assertEquals("Where should we eat in Kraków?", ConversationListTools.preview(conversation, "Kraków")!!.snippet)

        val shownPreview = ConversationListTools.preview(conversation, "gdańsk")!!
        assertEquals("Where should we eat in Gdańsk?", shownPreview.snippet)
        assertEquals(listOf(23..28), shownPreview.snippetHighlights)
        assertEquals(1, shownPreview.matchingMessages)

        val switched = conversation.copy(messages = MessageVersions.switchTo(edited, 0, 0))
        assertEquals(listOf("u1", "a1"), switched.messages.map { it.id })
        assertEquals(4, MessageVersions.everyMessage(switched.messages).count())
        assertEquals(listOf("trip"), ConversationListTools.filter(listOf(switched), "Kraków").map { it.id })
        assertEquals("Where should we eat in Gdańsk?", ConversationListTools.preview(switched, "Gdańsk")!!.snippet)

        val oldPreview = ConversationListTools.preview(switched, "kraków")!!
        assertEquals("Where should we eat in Kraków?", oldPreview.snippet)
        assertEquals("Kraków", oldPreview.snippet!!.substring(oldPreview.snippetHighlights.single()))
        assertEquals(1, oldPreview.matchingMessages)
    }

    @Test
    fun branchFromEditedChatCarriesOnlyShownTextIntoSearchAndLandsInToday() {
        val source = chat(
            "src",
            "Food tour",
            editedFoodTour() + message("u2", "And dessert in Gdańsk?") +
                message("a2", "Pączki from a bakery.", MessageRole.ASSISTANT),
            updatedAt = now - 3 * dayMs
        )
        val branch = ConversationBranch.branchAt(source, "a1b", "branch", now, idSource())!!
        assertEquals("Food tour (branch)", branch.title)
        assertTrue(MessageVersions.everyMessage(branch.messages).none { it.content.contains("Kraków") })

        val both = listOf(source, branch)
        val found = ConversationListTools.filter(both, "gdańsk")
        assertEquals(listOf("src", "branch"), found.map { it.id })
        assertEquals(listOf("src"), ConversationListTools.filter(both, "pączki").map { it.id })
        // The branch carries only shown text. The source still holds the version from before the edit.
        assertEquals(listOf("src"), ConversationListTools.filter(both, "kraków").map { it.id })

        val sourcePreview = ConversationListTools.preview(source, "gdańsk")!!
        assertEquals("And dessert in Gdańsk?", sourcePreview.snippet)
        assertEquals(2, sourcePreview.matchingMessages)
        val branchPreview = ConversationListTools.preview(branch, "gdańsk")!!
        assertEquals("Where should we eat in Gdańsk?", branchPreview.snippet)
        assertEquals(1, branchPreview.matchingMessages)

        val groups = ChatListGrouping.group(found.map { it.id to it.updatedAtEpochMs }, now, utc)
        assertEquals(
            listOf(Group("Today", listOf("branch")), Group("Previous 7 days", listOf("src"))),
            groups
        )
    }

    @Test
    fun projectTieBreaksDecideGroupedOrderIndependentOfInputOrder() {
        val today = now - 2 * hourMs
        val yesterday = now - dayMs - 3 * hourMs
        val muller = listOf(message("m", "Notiz für Müller"))
        val list = listOf(
            chat("α-tie", "Alpha", muller, updatedAt = today, createdAt = 100L, projectId = "p1"),
            chat("other-project", "Other", muller, updatedAt = today, createdAt = 100L, projectId = "p2"),
            chat("yesterday-ü", "Gestern", muller, updatedAt = yesterday, createdAt = 50L, projectId = "p1"),
            chat("β-tie", "Beta", listOf(message("s", "Notiz für Schmidt")), updatedAt = today, createdAt = 100L, projectId = "p1"),
            chat("no-project", "Loose", muller, updatedAt = today, createdAt = 100L),
            chat("z-tie", "Zed", muller, updatedAt = today, createdAt = 100L, projectId = "p1"),
            chat("newer-created", "Newer", muller, updatedAt = today, createdAt = 200L, projectId = "p1")
        )

        fun groupedSearch(input: List<Conversation>): List<Group> {
            val inProject = ConversationListTools.inProject(input, "p1")
            val found = ConversationListTools.filter(inProject, "MÜLLER")
            return ChatListGrouping.group(found.map { it.id to it.updatedAtEpochMs }, now, utc)
        }

        assertEquals(
            listOf("newer-created", "z-tie", "α-tie", "β-tie", "yesterday-ü"),
            ConversationListTools.inProject(list, "p1").map { it.id }
        )
        val expected = listOf(
            Group("Today", listOf("newer-created", "z-tie", "α-tie")),
            Group("Yesterday", listOf("yesterday-ü"))
        )
        assertEquals(expected, groupedSearch(list))
        assertEquals(expected, groupedSearch(list.reversed()))
    }

    @Test
    fun branchGenerationsAreFoundByTitleAndListedNewestFirst() {
        val newId = idSource()
        val source = chat(
            "source",
            "Café ☕ ideas",
            listOf(
                message("s-u", "Ideas for the café menu"),
                message("s-a", "Add crème brûlée", MessageRole.ASSISTANT)
            ),
            updatedAt = now - 2 * dayMs
        )
        val b1 = ConversationBranch.branchAt(source, "s-a", "b1", now - 3 * hourMs, newId)!!
        val b2 = ConversationBranch.branchAt(b1, b1.messages.last().id, "b2", now - 2 * hourMs, newId)!!
        val b3 = ConversationBranch.branchAt(b2, b2.messages.last().id, "b3", now - hourMs, newId)!!
        assertEquals(
            listOf("Café ☕ ideas (branch)", "Café ☕ ideas (branch 2)", "Café ☕ ideas (branch 3)"),
            listOf(b1.title, b2.title, b3.title)
        )

        val all = listOf(source, b1, b2, b3)
        val branches = ConversationListTools.filter(all, "(branch")
        assertEquals(listOf("b1", "b2", "b3"), branches.map { it.id })
        assertEquals(
            listOf(Group("Today", listOf("b3", "b2", "b1"))),
            ChatListGrouping.group(branches.map { it.id to it.updatedAtEpochMs }, now, utc)
        )

        val cafe = ConversationListTools.filter(all, "café")
        assertEquals(
            listOf(Group("Today", listOf("b3", "b2", "b1")), Group("Previous 7 days", listOf("source"))),
            ChatListGrouping.group(cafe.map { it.id to it.updatedAtEpochMs }, now, utc)
        )

        val preview = ConversationListTools.preview(b3, "brûlée")!!
        assertEquals("Add crème brûlée", preview.snippet)
        assertEquals("brûlée", preview.snippet!!.substring(preview.snippetHighlights.single()))
        assertEquals(emptyList<IntRange>(), preview.titleHighlights)
        assertEquals(1, preview.matchingMessages)
    }

    @Test
    fun groupedLongHistorySearchKeepsNewestFirstSequenceInEveryZone() {
        val history = (0 until 240).map { i ->
            val text = if (i % 6 == 0) "Μάθημα Ελληνικά $i" else "Lesson $i"
            chat("g$i", "Chat $i", listOf(message("g$i-m", text)), updatedAt = now - i * 7 * hourMs)
        }
        val found = ConversationListTools.filter(history, "ελληνικά")
        val expectedIds = (0 until 240 step 6).map { "g$it" }
        assertEquals(expectedIds, found.map { it.id })

        val items = found.map { it.id to it.updatedAtEpochMs }
        for (zone in listOf(utc, ZoneId.of("Asia/Tokyo"), ZoneId.of("America/Los_Angeles"))) {
            val groups = ChatListGrouping.group(items, now, zone)
            assertEquals("zone $zone", expectedIds, groups.flatMap { it.conversationIds })
            assertEquals("zone $zone", groups.size, groups.map { it.title }.toSet().size)
            assertEquals("zone $zone", groups, ChatListGrouping.group(items, now, zone))
        }
    }

    @Test
    fun everyFilteredChatGetsPreviewWhoseHighlightsCoverQueryText() {
        val chats = (0 until 120).map { i ->
            when (i % 4) {
                0 -> chat("c$i", "Chat $i", listOf(message("c$i-m", "Spotkanie w **Łódź** jutro ($i)")))
                1 -> chat("c$i", "Chat $i", listOf(message("c$i-m", "Notes \uD83D\uDE80 about ŁÓDŹ trains ($i)")))
                2 -> chat("c$i", "Chat $i", listOf(message("c$i-m", "nothing relevant here ($i)")))
                else -> chat("c$i", "Łódź weekend", listOf(message("c$i-m", "packing list ($i)")))
            }
        }
        val query = "łódź"
        val found = ConversationListTools.filter(chats, query)
        assertEquals((0 until 120).filter { it % 4 != 2 }.map { "c$it" }, found.map { it.id })
        assertEquals(found, ConversationListTools.filter(chats, query))

        for (conversation in found) {
            val index = conversation.id.removePrefix("c").toInt()
            val preview = ConversationListTools.preview(conversation, query)
            assertNotNull(conversation.id, preview)
            assertEquals(preview, ConversationListTools.preview(conversation, query))
            if (index % 4 == 3) {
                assertNull(preview!!.snippet)
                assertEquals(listOf(0..3), preview.titleHighlights)
                assertEquals(0, preview.matchingMessages)
            } else {
                val snippet = preview!!.snippet!!
                val highlighted = snippet.substring(preview.snippetHighlights.single())
                assertTrue(conversation.id, highlighted.equals(query, ignoreCase = true))
                assertTrue(conversation.id, ChatSearch.hasMatch(highlighted, query))
                assertEquals(1, preview.matchingMessages)
            }
        }
        val sample = ConversationListTools.preview(found.first(), query)!!
        assertEquals("Spotkanie w Łódź jutro (0)", sample.snippet)
        assertEquals(listOf(12..15), sample.snippetHighlights)
    }

    @Test
    fun copiedSystemPromptAndSystemMessagesNeverBecomeSearchHits() {
        val source = Conversation(
            id = "src",
            title = "Powitanie",
            createdAtEpochMs = 1L,
            updatedAtEpochMs = 2L,
            messages = listOf(
                message("sys", "sekretna instrukcja", MessageRole.SYSTEM),
                message("u", "Cześć!"),
                message("a", "Dzień dobry, jak mogę pomóc?", MessageRole.ASSISTANT)
            ),
            systemPrompt = "Mów krótko, sekret \uD83D\uDD12"
        )
        val branch = ConversationBranch.branchAt(source, "a", "b", 3L, idSource())!!
        assertEquals(source.systemPrompt, branch.systemPrompt)
        assertEquals(MessageRole.SYSTEM, branch.messages.first().role)

        val both = listOf(source, branch)
        assertEquals(both, ConversationListTools.searchable(both))
        assertEquals(emptyList<Conversation>(), ConversationListTools.filter(both, "sekret"))
        assertNull(ConversationListTools.preview(source, "sekret"))
        assertNull(ConversationListTools.preview(branch, "sekret"))

        assertEquals(listOf("src", "b"), ConversationListTools.filter(both, "dzień dobry").map { it.id })
        val preview = ConversationListTools.preview(branch, "DZIEŃ")!!
        assertEquals("Dzień dobry, jak mogę pomóc?", preview.snippet)
        assertEquals("Dzień", preview.snippet!!.substring(preview.snippetHighlights.single()))
        assertEquals(1, preview.matchingMessages)
    }
}
