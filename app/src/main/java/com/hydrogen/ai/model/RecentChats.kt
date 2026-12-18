package com.hydrogen.ai.model

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The few chats the empty chat offers to pick up again, and how long ago each one changed. */
object RecentChats {
    /** The newest saved chats with something in them, not archived, without the one already open. */
    fun pick(conversations: List<Conversation>, openId: String?, limit: Int = 3): List<Conversation> =
        ConversationListTools.searchable(conversations)
            .filter { !it.archived && it.id != openId }
            .sortedByDescending { it.updatedAtEpochMs }
            .take(limit)

    /** "Just now", "12 min ago", "3 h ago", "Yesterday", then a short date such as "Dec 3". */
    fun whenLabel(updatedEpochMs: Long, nowEpochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val minutes = maxOf(0L, (nowEpochMs - updatedEpochMs) / 60_000L)
        return when {
            minutes < 1 -> "Just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${(minutes + 30) / 60} h ago"
            minutes < 48 * 60 -> "Yesterday"
            else -> DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()).withZone(zone)
                .format(Instant.ofEpochMilli(updatedEpochMs))
        }
    }
}
