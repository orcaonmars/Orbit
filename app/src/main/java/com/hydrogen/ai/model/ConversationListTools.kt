package com.hydrogen.ai.model

/** Pure helpers for the conversation drawer (search + rename), kept testable outside Compose. */
object ConversationListTools {

    const val MAX_TITLE_LENGTH = 80

    private val NEWEST_FIRST = compareByDescending<Conversation> { it.updatedAtEpochMs }
        .thenByDescending { it.createdAtEpochMs }
        .thenBy { it.id }

    /** Returns a single-line, trimmed, length-capped title, or null when the input is blank. */
    fun normalizeTitle(raw: String): String? {
        val collapsed = raw.replace(Regex("[\\s\\p{Z}]+"), " ").trim()
        if (collapsed.isEmpty()) return null
        var cut = MAX_TITLE_LENGTH.coerceAtMost(collapsed.length)
        if (cut > 0 && cut < collapsed.length && Character.isHighSurrogate(collapsed[cut - 1])) cut--
        return collapsed.take(cut).trim().ifBlank { null }
    }

    /**
     * Chats the drawer lists. A temporary chat is never saved, so there is nothing to come back to; an untouched
     * new chat joins the list with its first message, as in other chat apps.
     */
    fun forDrawer(conversations: List<Conversation>, projectIds: Set<String> = emptySet()): List<Conversation> =
        searchable(conversations).filter { !it.archived && (it.projectId == null || it.projectId !in projectIds) }

    /** Every chat search can find: archived ones and project chats too, never a temporary or empty one. */
    fun searchable(conversations: List<Conversation>): List<Conversation> =
        conversations.filter { !it.temporary && it.messages.any { message -> message.role != MessageRole.SYSTEM } }

    /**
     * The drawer's sections for the chats it lists: pinned chats first (in the order given), then the date groups
     * from [ChatListGrouping]. A chat appears in exactly one section.
     */
    fun drawerSections(
        chats: List<Conversation>,
        nowEpochMs: Long,
        zone: java.time.ZoneId
    ): List<Pair<String, List<Conversation>>> {
        val byId = chats.associateBy { it.id }
        val pinned = chats.filter { it.pinned }
        val dated = ChatListGrouping.group(
            chats.filterNot { it.pinned }.map { it.id to it.updatedAtEpochMs },
            nowEpochMs,
            zone
        ).map { group -> group.title to group.conversationIds.mapNotNull { byId[it] } }
        return (if (pinned.isEmpty()) emptyList() else listOf(PINNED_TITLE to pinned)) + dated
    }

    const val PINNED_TITLE = "Pinned"

    /**
     * Where a search result lives when that is not the main list: its project, the archive, or both. Null for a chat
     * in the main list, or in a project that no longer exists. Search reaches archived chats, so they say so here.
     */
    fun searchLocationLabel(conversation: Conversation, projectNames: Map<String, String>): String? {
        val project = conversation.projectId?.let { projectNames[it] }
        return when {
            project != null && conversation.archived -> "$project, archived"
            project != null -> project
            conversation.archived -> ARCHIVED_LABEL
            else -> null
        }
    }

    const val ARCHIVED_LABEL = "Archived"

    /** Archived chats, newest first. */
    fun archived(conversations: List<Conversation>): List<Conversation> =
        searchable(conversations).filter { it.archived }.sortedWith(NEWEST_FIRST)

    /** A project's chats (not archived ones), newest first. */
    fun inProject(conversations: List<Conversation>, projectId: String): List<Conversation> =
        searchable(conversations).filter { !it.archived && it.projectId == projectId }
            .sortedWith(NEWEST_FIRST)

    /**
     * Case-insensitive match on title or any message text, either as written or with Markdown symbols removed
     * (so "hello world" finds "hello **world**"); a blank query keeps every conversation.
     */
    fun filter(conversations: List<Conversation>, query: String): List<Conversation> {
        val needle = query.trim()
        if (needle.isEmpty()) return conversations
        return conversations.filter { conversation ->
            ChatSearch.hasMatch(conversation.title, needle) ||
                conversation.messages.any { it.role != MessageRole.SYSTEM && messageMatches(it, needle) }
        }
    }

    /** What the drawer shows for one search result. */
    data class SearchPreview(
        /**
         * One line around the match in the newest matching message that says more than the title; null when only
         * the title matched or every matching message just repeats it.
         */
        val snippet: String?,
        /** Where the query sits in [snippet], for highlighting. */
        val snippetHighlights: List<IntRange>,
        /** Where the query sits in the chat title, for highlighting. */
        val titleHighlights: List<IntRange>,
        /** How many of the chat's messages contain the query. */
        val matchingMessages: Int
    )

    /** Snippet and highlight ranges for a conversation that [filter] kept; null for a blank query or no match. */
    fun preview(conversation: Conversation, query: String): SearchPreview? {
        val needle = query.trim()
        if (needle.isEmpty()) return null
        val matching = conversation.messages.filter { it.role != MessageRole.SYSTEM && messageMatches(it, needle) }
        val snippet = matching.asReversed().firstNotNullOfOrNull { message ->
            ChatSearch.snippet(message.content, needle)?.takeUnless { repeatsTitle(it, conversation.title) }
        }
        val titleHighlights = ChatSearch.matchRanges(conversation.title, needle)
        if (snippet == null && titleHighlights.isEmpty()) return null
        return SearchPreview(
            snippet = snippet,
            snippetHighlights = snippet?.let { ChatSearch.snippetRanges(it, needle) }.orEmpty(),
            titleHighlights = titleHighlights,
            matchingMessages = matching.size
        )
    }

    /** The title is usually made from the first message, so a snippet the title already shows in full adds nothing. */
    private fun repeatsTitle(snippet: String, title: String): Boolean =
        title.contains(snippet.removePrefix(ChatSearch.ELLIPSIS).removeSuffix(ChatSearch.ELLIPSIS).trim(), ignoreCase = true)

    private fun messageMatches(message: ChatMessage, needle: String): Boolean =
        ChatSearch.hasMatch(message.content, needle) ||
            ChatSearch.hasMatch(ChatSearch.plain(message.content), needle)
}
