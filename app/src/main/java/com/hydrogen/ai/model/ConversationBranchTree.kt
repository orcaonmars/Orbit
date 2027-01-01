package com.hydrogen.ai.model

/** A read-only family of saved chats. A broken link can't hide a chat or join it to an unrelated conversation. */
object ConversationBranchTree {
    data class Row(val chatId: String, val title: String, val depth: Int, val active: Boolean, val archived: Boolean)

    fun rows(chats: List<Conversation>, activeId: String): List<Row> {
        val groups = chats.filter { !it.temporary && it.id.isNotBlank() }.groupBy { it.id }
        val byId = groups.mapValues { it.value.first() }
        if (activeId !in byId) return emptyList()
        val anchors = HashMap<String, Set<String>>()
        val parents = HashMap<String, String>()
        for (chat in byId.values) {
            val origin = chat.forkOrigin ?: continue
            val parent = groups[origin.chatId]?.singleOrNull() ?: continue
            if (groups[chat.id]?.size != 1 || parent.id == chat.id || origin.messageId.isBlank()) continue
            if (origin.messageId in anchors.getOrPut(parent.id) { messageIds(parent.messages) }) {
                parents[chat.id] = parent.id
            }
        }
        // Only the active family's ancestry is needed. If bad imported links form a cycle, always cut the same edge.
        val path = ArrayList<String>()
        val indices = HashMap<String, Int>()
        var root = activeId
        while (true) {
            val index = indices.putIfAbsent(root, path.size)
            if (index != null) {
                root = path.subList(index, path.size).minOrNull() ?: root
                parents.remove(root)
                break
            }
            path.add(root)
            root = parents[root] ?: break
        }
        val children = parents.entries.groupBy({ it.value }, { it.key })
        val order = compareBy<String>({ byId.getValue(it).createdAtEpochMs }, { it })
        val pending = java.util.ArrayDeque<Pair<String, Int>>()
        val visited = HashSet<String>()
        val result = ArrayList<Row>()
        pending.addLast(root to 0)
        while (pending.isNotEmpty()) {
            val (id, depth) = pending.removeLast()
            if (!visited.add(id)) continue
            val chat = byId.getValue(id)
            result.add(Row(id, chat.title, depth, id == activeId, chat.archived))
            for (child in children[id].orEmpty().sortedWith(order).asReversed()) pending.addLast(child to depth + 1)
        }
        return result
    }

    /** Edits and regenerated replies may hide real fork points. Walk all versions without recursive stack growth. */
    private fun messageIds(messages: List<ChatMessage>): Set<String> {
        val ids = HashSet<String>()
        val pending = java.util.ArrayDeque<ChatMessage>()
        val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<ChatMessage, Boolean>())
        pending.addAll(messages)
        while (pending.isNotEmpty()) {
            val message = pending.removeLast()
            if (!visited.add(message)) continue
            ids.add(message.id)
            message.otherVersions.forEach { pending.addAll(it.messages) }
        }
        return ids
    }
}
