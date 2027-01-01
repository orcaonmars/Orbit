package com.hydrogen.ai.model

/**
 * "Delete" on one message. A reply goes alone. Your own message takes its replies with it, so no reply is left
 * without its question. Other versions of what is removed go too; later turns stay.
 */
object DeleteMessagePolicy {

    /** What deleting [messageId] removes from the chat on screen. Empty when it can't be deleted. */
    fun removed(messages: List<ChatMessage>, messageId: String): List<ChatMessage> =
        removedAt(messages, messages.indexOfFirst { it.id == messageId })

    /** For a caller that knows the place. Reads only up to the next question, however long the chat is. */
    fun removedAt(messages: List<ChatMessage>, index: Int): List<ChatMessage> {
        val first = messages.getOrNull(index) ?: return emptyList()
        val removed = buildList {
            add(first)
            if (first.role == MessageRole.USER) {
                for (next in index + 1..messages.lastIndex) {
                    val message = messages[next]
                    if (message.role == MessageRole.USER) break
                    add(message)
                }
            }
        }
        // Work on the PC or a reply on its way still writes to its message.
        val busy = MessageVersions.everyMessage(removed).any {
            it.hasSideEffectsInProgress || it.status == MessageStatus.DISPATCHED || it.status == MessageStatus.STREAMING
        }
        return if (busy) emptyList() else removed
    }
}
