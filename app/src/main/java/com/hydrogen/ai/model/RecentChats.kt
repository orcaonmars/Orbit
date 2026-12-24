package com.hydrogen.ai.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The few chats the empty chat offers to pick up again, and how long ago each one changed. */
object RecentChats {
    /** The newest saved chats with something in them, not archived, without the one already open. */
    fun pick(conversations: List<Conversation>, openId: String?, limit: Int = 2): List<Conversation> =
        ConversationListTools.searchable(conversations)
            .filter { !it.archived && it.id != openId }
            .sortedByDescending { it.updatedAtEpochMs }
            .take(limit)

    enum class Age { JUST_NOW, MINUTES, HOURS, YESTERDAY }

    /** "Just now", "12 min ago", "3 h ago", "Yesterday", then a short date such as "Dec 3". */
    fun whenLabel(updatedEpochMs: Long, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault(),
        ageLabel: (Age, Long) -> String = { age, count ->
            when (age) {
                Age.JUST_NOW -> "Just now"
                Age.MINUTES -> "$count min ago"
                Age.HOURS -> "$count h ago"
                Age.YESTERDAY -> "Yesterday"
            }
        }
    ): String {
        val minutes = maxOf(0L, (nowEpochMs - updatedEpochMs) / 60_000L)
        return when {
            minutes < 1 -> ageLabel(Age.JUST_NOW, 0)
            minutes < 60 -> ageLabel(Age.MINUTES, minutes)
            minutes < 24 * 60 -> ageLabel(Age.HOURS, (minutes + 30) / 60)
            minutes < 48 * 60 -> ageLabel(Age.YESTERDAY, 0)
            else -> DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()).withZone(zone)
                .format(Instant.ofEpochMilli(updatedEpochMs))
        }
    }
}
