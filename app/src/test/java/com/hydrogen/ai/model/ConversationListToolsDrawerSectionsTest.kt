package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

class ConversationListToolsDrawerSectionsTest {

    private val zone: ZoneId = ZoneId.of("UTC")
    private val now = 1_800_000_000_000L
    private val dayMs = 86_400_000L

    private fun chat(id: String, updatedAt: Long, pinned: Boolean = false) = Conversation(
        id = id,
        title = id,
        createdAtEpochMs = updatedAt,
        updatedAtEpochMs = updatedAt,
        messages = emptyList(),
        pinned = pinned
    )

    private fun ids(sections: List<Pair<String, List<Conversation>>>) =
        sections.map { (title, chats) -> title to chats.map { it.id } }

    @Test
    fun withoutPinnedChatsThereIsNoPinnedSection() {
        val sections = ConversationListTools.drawerSections(
            listOf(chat("a", now), chat("b", now - 2 * dayMs)),
            now,
            zone
        )

        assertEquals(listOf("Today" to listOf("a"), "Previous 7 days" to listOf("b")), ids(sections))
    }

    @Test
    fun pinnedChatsGoFirstInOneSectionAndAreNotRepeatedInDateGroups() {
        val sections = ConversationListTools.drawerSections(
            listOf(
                chat("old-pin", now - 40 * dayMs, pinned = true),
                chat("today", now),
                chat("new-pin", now - dayMs, pinned = true)
            ),
            now,
            zone
        )

        assertEquals(
            listOf(
                "Pinned" to listOf("old-pin", "new-pin"),
                "Today" to listOf("today")
            ),
            ids(sections)
        )
    }

    @Test
    fun pinnedChatsKeepTheOrderTheyWereGiven() {
        val sections = ConversationListTools.drawerSections(
            listOf(chat("z", now - 9 * dayMs, pinned = true), chat("a", now, pinned = true)),
            now,
            zone
        )

        assertEquals(listOf("Pinned" to listOf("z", "a")), ids(sections))
    }

    @Test
    fun everyChatAppearsExactlyOnce() {
        val chats = listOf(
            chat("p1", now, pinned = true),
            chat("t", now),
            chat("y", now - dayMs),
            chat("p2", now - 3 * dayMs, pinned = true),
            chat("o", now - 400 * dayMs)
        )

        val shown = ConversationListTools.drawerSections(chats, now, zone).flatMap { it.second.map { c -> c.id } }

        assertEquals(chats.map { it.id }.sorted(), shown.sorted())
    }

    @Test
    fun emptyInputGivesNoSections() {
        assertEquals(emptyList<Pair<String, List<Conversation>>>(), ConversationListTools.drawerSections(emptyList(), now, zone))
    }
}
