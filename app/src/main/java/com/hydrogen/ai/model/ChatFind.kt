package com.hydrogen.ai.model

/**
 * Searches the currently displayed conversation only, never hidden versions or reasoning text. The chat list's search
 * covers earlier versions, and shows the right one before this runs.
 */
object ChatFind {
    const val MAX_QUERY_LENGTH = 160
    private const val MAX_PREVIEW_LENGTH = 240

    fun boundQuery(value: String): String {
        if (value.length <= MAX_QUERY_LENGTH) return value
        val end = if (value[MAX_QUERY_LENGTH - 1].isHighSurrogate()) MAX_QUERY_LENGTH - 1 else MAX_QUERY_LENGTH
        return value.take(end)
    }

    fun matches(messages: List<ChatMessage>, query: String): List<Int> {
        val cleanQuery = query.trim()
        if (cleanQuery.length > MAX_QUERY_LENGTH) return emptyList()
        val terms = cleanQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return emptyList()
        return messages.mapIndexedNotNull { index, message ->
            val text = ConversationListTools.searchText(message)
            if (text.isBlank()) return@mapIndexedNotNull null
            index.takeIf {
                terms.all { ChatSearch.hasMatch(text, it) } || ChatSearch.hasMatch(ChatSearch.plain(text), cleanQuery)
            }
        }
    }

    /** Start at the newest phrase from the drawer, not a later message that only shares scattered terms. */
    fun drawerPosition(messages: List<ChatMessage>, matches: List<Int>, query: String): Int =
        matches.indexOfLast { index ->
            val message = messages.getOrNull(index) ?: return@indexOfLast false
            ConversationListTools.messageMatches(ConversationListTools.searchText(message), query)
        }.coerceAtLeast(0)

    /** Show the matching passage even when the message itself is taller than the screen. */
    fun preview(message: ChatMessage, query: String, maxChars: Int = 150): String {
        val cleanQuery = query.trim()
        if (cleanQuery.length > MAX_QUERY_LENGTH || maxChars <= 0) return ""
        val terms = cleanQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return ""
        val limit = maxChars.coerceAtMost(MAX_PREVIEW_LENGTH)
        val raw = ConversationListTools.searchText(message).replace(Regex("\\s+"), " ").trim()
        val phrase = terms.joinToString(" ")
        val text = if (terms.all { ChatSearch.hasMatch(raw, it) }) raw else ChatSearch.plain(raw)
        val position = ChatSearch.firstMatchIndex(text, phrase)
            ?: terms.mapNotNull { ChatSearch.firstMatchIndex(text, it) }.minOrNull()
            ?: return ""
        if (text.length <= limit) return text
        var start = (position - limit / 3).coerceIn(0, text.length - limit)
        var end = start + limit
        if (start > 0 && Character.isLowSurrogate(text[start])) start++
        if (end < text.length && Character.isLowSurrogate(text[end])) end--
        if (end < start) end = start
        return (if (start > 0) "..." else "") + text.substring(start, end) +
            (if (end < text.length) "..." else "")
    }

    fun step(index: Int, delta: Int, count: Int): Int =
        if (count <= 0) 0 else Math.floorMod(index.coerceIn(0, count - 1).toLong() + delta, count.toLong()).toInt()
}
