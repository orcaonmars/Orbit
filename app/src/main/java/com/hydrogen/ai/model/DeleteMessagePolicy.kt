package com.hydrogen.ai.model

/**
 * "Delete" on one message. A reply goes alone. Your own message takes its replies with it, so no reply is left
 * without its question. Other versions of what is removed go too; later turns stay.
 */
object DeleteMessagePolicy {

    /** What deleting [messageId] removes from the chat on screen. Empty when it can't be deleted. */
    fun removed(messages: List<ChatMessage>, messageId: String): List<ChatMessage> {
        val index = messages.indexOfFirst { it.id == messageId }
        if (index < 0) return emptyList()
        val first = messages[index]
        val removed = if (first.role != MessageRole.USER) listOf(first)
        else listOf(first) + messages.drop(index + 1).takeWhile { it.role != MessageRole.USER }
        // Work on the PC or a reply on its way still writes to its message.
        val busy = MessageVersions.everyMessage(removed).any {
            it.hasSideEffectsInProgress || it.status == MessageStatus.DISPATCHED || it.status == MessageStatus.STREAMING
        }
        return if (busy) emptyList() else removed
    }
}
