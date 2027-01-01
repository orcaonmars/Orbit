package com.hydrogen.ai.ui

import com.hydrogen.ai.data.StoredEdit
import com.hydrogen.ai.model.EditResendPolicy

/**
 * Changes to sent messages of one chat that were not sent, by message id. Kept apart from the chat's ordinary draft.
 * [open] is the one that was in the message box when the chat was left; it is there again when the chat reopens.
 */
data class ChatEdits(val open: String? = null, val edits: Map<String, ParkedChatDraft> = emptyMap())

/** The unsent edits of [chatId], with the one being typed now included. An edit that changes nothing isn't one. */
internal fun ChatUiState.editsOf(chatId: String): ChatEdits {
    val kept = unsentEdits[chatId] ?: ChatEdits()
    val editing = editingMessageId?.takeIf { chatId == activeConversationId } ?: return kept
    val now = ParkedChatDraft(draftText, stagedAttachments)
    val original = activeConversation?.messages?.firstOrNull { it.id == editing }
    val unchanged = original != null && original.content == now.text &&
        original.attachments.map { it.id } == now.attachments.map { it.id }
    return if (unchanged || (now.text.isBlank() && now.attachments.isEmpty())) ChatEdits(null, kept.edits - editing)
    else ChatEdits(editing, kept.edits + (editing to now))
}

/** Puts an edit in progress aside and brings the chat's ordinary draft back to the message box. */
internal fun ChatUiState.withEditParked(): ChatUiState {
    val chat = activeConversationId
    if (editingMessageId == null || chat == null) return this
    return withEdits(chat, editsOf(chat)).copy(
        editingMessageId = null,
        draftBeforeEdit = null,
        draftText = draftBeforeEdit?.text.orEmpty(),
        stagedAttachments = draftBeforeEdit?.attachments.orEmpty()
    )
}

/** Reopens the edit [chatId] was left with. Its ordinary draft must be in the message box already. */
internal fun ChatUiState.withEditReopened(chatId: String): ChatUiState {
    val kept = unsentEdits[chatId] ?: return this
    val message = kept.open ?: return this
    val edit = kept.edits[message] ?: return this
    val messages = conversations.firstOrNull { it.id == chatId }?.messages.orEmpty()
    // Another version may be shown now. The edit stays aside until its message can be edited again.
    if (editingMessageId != null || !EditResendPolicy.canEdit(messages, message, isSending = false)) return this
    return withEdits(chatId, ChatEdits(null, kept.edits - message)).copy(
        editingMessageId = message,
        draftBeforeEdit = ParkedChatDraft(draftText, stagedAttachments),
        draftText = edit.text,
        stagedAttachments = edit.attachments
    )
}

/** Changes the edit that [chatId] reopens with, or null when it has none and the ordinary draft should change. */
internal fun ChatUiState.withOpenEditChanged(chatId: String, change: (ParkedChatDraft) -> ParkedChatDraft): ChatUiState? {
    val kept = unsentEdits[chatId] ?: return null
    val message = kept.open ?: return null
    val edit = kept.edits[message] ?: return null
    return withEdits(chatId, kept.copy(edits = kept.edits + (message to change(edit))))
}

internal fun ChatUiState.withEdits(chatId: String, edits: ChatEdits): ChatUiState =
    copy(unsentEdits = if (edits.edits.isEmpty()) unsentEdits - chatId else unsentEdits + (chatId to edits))

internal fun ChatEdits.stored(): List<StoredEdit> =
    edits.map { (id, edit) -> StoredEdit(id, edit.text, edit.attachments.toList(), open = id == open) }

internal fun List<StoredEdit>.restored() =
    ChatEdits(firstOrNull { it.open }?.messageId, associate { it.messageId to ParkedChatDraft(it.text, it.attachments) })
