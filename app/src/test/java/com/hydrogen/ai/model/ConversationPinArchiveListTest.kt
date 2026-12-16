package com.hydrogen.ai.model

import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pinned chats lead the drawer, archived chats leave it but stay searchable and say where they are. */
class ConversationPinArchiveListTest {

    private val day = 86_400_000L
    private val now = 100 * day + 12 * 3_600_000L

    private fun chat(
        id: String,
        updated: Long,
        pinned: Boolean = false,
        archived: Boolean = false,
        projectId: String? = null,
        text: String = "hello $id"
    ) = Conversation(
        id = id,
        title = "Chat $id",
        createdAtEpochMs = 1L,
        updatedAtEpochMs = updated,
        messages = listOf(
            ChatMessage(id = "m-$id", correlationId = "c-$id", role = MessageRole.USER, content = text, createdAtEpochMs = 1L)
        ),
        pinned = pinned,
        archived = archived,
        projectId = projectId
    )

    private fun mainSections(all: List<Conversation>) =
        ConversationListTools.drawerSections(ConversationListTools.forDrawer(all), now, ZoneOffset.UTC)

    @Test
    fun pinnedGroupComesFirstAboveTheDateGroups() {
        val all = listOf(chat("new", now), chat("old-pinned", now - 40 * day, pinned = true), chat("week", now - 3 * day))
        val sections = mainSections(all)
        assertEquals(ConversationListTools.PINNED_TITLE, sections.first().first)
        assertEquals(listOf("old-pinned"), sections.first().second.map { it.id })
        assertFalse(sections.drop(1).any { (_, chats) -> chats.any { it.pinned } })
        assertEquals(setOf("new", "week"), sections.drop(1).flatMap { it.second }.map { it.id }.toSet())
    }

    @Test
    fun archivedChatsAreHiddenFromTheMainListEvenWhenPinned() {
        val all = listOf(
            chat("a", now),
            chat("hidden", now, archived = true),
            chat("hidden-pinned", now, pinned = true, archived = true)
        )
        val ids = mainSections(all).flatMap { it.second }.map { it.id }
        assertEquals(listOf("a"), ids)
        // No pinned chats left in the list, so no empty Pinned group either.
        assertTrue(mainSections(all).none { it.first == ConversationListTools.PINNED_TITLE })
    }

    @Test
    fun archivedEntryListsOnlyArchivedChatsNewestFirst() {
        val all = listOf(chat("live", now), chat("old", now - 5 * day, archived = true), chat("recent", now - day, archived = true))
        assertEquals(listOf("recent", "old"), ConversationListTools.archived(all).map { it.id })
    }

    @Test
    fun unarchivingReturnsAChatToTheMainList() {
        val archived = chat("x", now, archived = true)
        assertTrue(mainSections(listOf(archived)).isEmpty())
        val restored = archived.copy(archived = false)
        assertEquals(listOf("x"), mainSections(listOf(restored)).flatMap { it.second }.map { it.id })
        assertTrue(ConversationListTools.archived(listOf(restored)).isEmpty())
    }

    @Test
    fun searchFindsArchivedChatsAndMarksThemArchived() {
        val all = listOf(
            chat("live", now, text = "Kyoto itinerary"),
            chat("gone", now - day, archived = true, text = "Kyoto temples"),
            chat("other", now, text = "Lisbon")
        )
        val results = ConversationListTools.filter(ConversationListTools.searchable(all), "kyoto")
        assertEquals(setOf("live", "gone"), results.map { it.id }.toSet())
        val labels = results.associate { it.id to ConversationListTools.searchLocationLabel(it, emptyMap()) }
        assertEquals(ConversationListTools.ARCHIVED_LABEL, labels["gone"])
        assertNull(labels["live"])
    }

    @Test
    fun searchLabelNamesTheProjectAndTheArchive() {
        val names = mapOf("p1" to "Travel")
        assertEquals("Travel", ConversationListTools.searchLocationLabel(chat("a", now, projectId = "p1"), names))
        assertEquals(
            "Travel, archived",
            ConversationListTools.searchLocationLabel(chat("b", now, projectId = "p1", archived = true), names)
        )
        // A project that no longer exists falls back to the archive mark, or nothing.
        assertEquals("Archived", ConversationListTools.searchLocationLabel(chat("c", now, projectId = "gone", archived = true), names))
        assertNull(ConversationListTools.searchLocationLabel(chat("d", now, projectId = "gone"), names))
    }
}
