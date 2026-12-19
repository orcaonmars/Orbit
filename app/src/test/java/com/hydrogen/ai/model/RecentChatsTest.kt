package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentChatsTest {
    private val now = 1_800_000_000_000L

    private fun chat(id: String, updated: Long, archived: Boolean = false, temporary: Boolean = false, empty: Boolean = false) =
        Conversation(
            id = id, title = id, createdAtEpochMs = updated, updatedAtEpochMs = updated,
            messages = if (empty) emptyList() else listOf(ChatMessage(id = "$id-m", correlationId = "$id-c", role = MessageRole.USER, content = "Hi", createdAtEpochMs = updated)),
            archived = archived, temporary = temporary
        )

    @Test fun picksTheNewestSavedChatsButNotTheOpenOne() {
        val chats = listOf(
            chat("old", now - 9_000_000), chat("open", now), chat("new", now - 60_000),
            chat("archived", now - 1_000, archived = true), chat("temp", now - 2_000, temporary = true),
            chat("empty", now - 3_000, empty = true), chat("mid", now - 600_000), chat("older", now - 90_000_000)
        )
        assertEquals(listOf("new", "mid", "old"), RecentChats.pick(chats, openId = "open").map { it.id })
    }

    @Test fun readsTimesPlainly() {
        assertEquals("Just now", RecentChats.whenLabel(now - 20_000, now))
        assertEquals("12 min ago", RecentChats.whenLabel(now - 12 * 60_000, now))
        assertEquals("3 h ago", RecentChats.whenLabel(now - 3 * 3_600_000, now))
        assertEquals("Yesterday", RecentChats.whenLabel(now - 30 * 3_600_000, now))
    }

    @Test
    fun localizedTimestampGetsTheExactAgeAndCount() {
        val now = 100_000_000L
        val calls = mutableListOf<Pair<RecentChats.Age, Long>>()
        fun label(minutesAgo: Long) = RecentChats.whenLabel(now - minutesAgo * 60_000, now) { age, amount ->
            calls += age to amount
            "test translation"
        }
        listOf(0L, 12L, 91L, 24L * 60).forEach { assertEquals("test translation", label(it)) }
        assertEquals(
            listOf(RecentChats.Age.JUST_NOW to 0L, RecentChats.Age.MINUTES to 12L,
                RecentChats.Age.HOURS to 2L, RecentChats.Age.YESTERDAY to 0L),
            calls
        )
    }
}
