package com.hydrogen.ai.ui

import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import java.util.UUID
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// Messages written while a reply is on its way. They wait in their own chat and go one at a time, each after a
// finished reply. After Stop or a failure nothing goes by itself: the rest waits for a tap.

/** [text] is a whole message, waiting in chat [chatId]. */
data class QueuedMessage(val id: String, val chatId: String, val text: String)

private const val MAX_QUEUED = 20

/** Moves the message box into the queue. Returns the new entry's id, or null when it can't wait. */
internal fun ChatViewModel.queueDraft(): String? {
    val id = UUID.randomUUID().toString()
    _uiState.update { state ->
        val chat = state.activeConversationId
        val text = state.draftText.trim()
        when {
            !state.isSending || chat == null || text.isEmpty() || state.editingMessageId != null || state.isDeletingLocalData -> state
            state.queued.count { it.chatId == chat } >= MAX_QUEUED ->
                state.copy(notice = QUEUE_FULL)
            else -> state.copy(draftText = "", queued = state.queued + QueuedMessage(id, chat, text))
        }
    }
    return id.takeIf { new -> _uiState.value.queued.any { it.id == new } }
}

internal fun ChatViewModel.removeQueued(id: String) = _uiState.update { it.copy(queued = it.queued.filterNot { row -> row.id == id }) }

/** Back into the message box, before anything already written there. */
internal fun ChatViewModel.editQueued(id: String) = _uiState.update { state ->
    val row = state.queued.firstOrNull { it.id == id && it.chatId == state.activeConversationId }
    if (row == null || state.editingMessageId != null) state else state.copy(
        queued = state.queued - row,
        draftText = listOf(row.text, state.draftText).filter { it.isNotBlank() }.joinToString("\n\n")
    )
}

/** Stops the reply on its way and sends this message next. What was already written stays. */
internal fun ChatViewModel.sendQueuedNow(id: String) {
    val state = _uiState.value
    // Recheck a retained press before it can interrupt an active reply, not just on delivery.
    if (state.queued.none { it.id == id && it.chatId == state.activeConversationId }) return
    if (state.isSending) {
        sendNext = id
        cancelActiveSend()
    } else {
        deliver(id)
    }
}

internal fun ChatViewModel.observeQueue() = viewModelScope.launch {
    uiState.filter { !it.isLoading }.map { it.isSending }.distinctUntilChanged().collect { sending ->
        if (sending) return@collect
        val state = _uiState.value
        val chosen = sendNext
        sendNext = null
        val finished = queueStarted && state.activeConversation?.messages?.lastOrNull()
            ?.let { it.role == MessageRole.ASSISTANT && it.status == MessageStatus.COMPLETED } == true
        val next = chosen ?: state.queued.firstOrNull { it.chatId == state.activeConversationId }?.id?.takeIf { finished }
        queueStarted = true
        if (next != null) deliver(next)
    }
}

/** Sends one waiting message through the ordinary send, with the message box put aside and given back afterwards. */
private fun ChatViewModel.deliver(id: String) {
    val before = _uiState.value
    val row = before.queued.firstOrNull { it.id == id && it.chatId == before.activeConversationId } ?: return
    if (before.isLoading || before.isSending || before.isDeletingLocalData || before.importingPhotos ||
        before.editingMessageId != null || before.photoJobPrompt != null
    ) return
    val box = ParkedChatDraft(before.draftText, before.stagedAttachments)
    _uiState.update {
        it.copy(queued = it.queued - row, draftText = row.text, stagedAttachments = emptyList(), draftBeforeEdit = box)
    }
    sendMessage()
    _uiState.update { state ->
        // A send gives the message box back itself. Still set aside means a local command ran, or the send was refused.
        if (state.draftBeforeEdit !== box) return@update state
        val refused = state.draftText == row.text
        state.copy(
            draftText = box.text, stagedAttachments = box.attachments, draftBeforeEdit = null, photoJobPrompt = null,
            queued = if (refused) listOf(row) + state.queued else state.queued,
            // Refused, it goes back to the front of its line.
            notice = if (state.photoJobPrompt != null) QUEUE_NEEDS_REVIEW else state.notice
        )
    }
    // A note to remember never starts a reply, so nothing else would call for the next one.
    val after = _uiState.value
    if (!after.isSending && after.queued.none { it.id == id } && after.photoJobPrompt == null) {
        after.queued.firstOrNull { it.chatId == row.chatId }?.let { deliver(it.id) }
    }
}

internal const val QUEUE_FULL = "20 messages are waiting. Send or remove one first."
internal const val QUEUE_NEEDS_REVIEW = "A waiting message needs a review first. Tap Edit and send it from the message box."
