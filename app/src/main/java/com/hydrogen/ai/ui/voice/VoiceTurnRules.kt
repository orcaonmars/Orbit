package com.hydrogen.ai.ui.voice

import com.hydrogen.ai.ui.ChatUiState

/** A turn may finish after another window, a share or a picker has changed the composer. */
internal fun ChatUiState.acceptsVoiceTurn(sourceChat: String?): Boolean =
    sourceChat != null && activeConversationId == sourceChat && !importingPhotos &&
        !isLoading && !isDeletingLocalData && !isSending &&
        draftText.isBlank() && stagedAttachments.isEmpty() && editingMessageId == null

/** Interrupting a reply is never permission to unmute. A separate tap can resume the mic. */
internal enum class OrbTap { STOP_READING, INTERRUPT_AND_TALK, WAIT, FINISH, TALK }

internal fun orbTap(speaking: Boolean, waiting: Boolean, listening: Boolean, muted: Boolean): OrbTap = when {
    speaking && muted -> OrbTap.STOP_READING
    speaking -> OrbTap.INTERRUPT_AND_TALK
    waiting -> OrbTap.WAIT
    listening -> OrbTap.FINISH
    else -> OrbTap.TALK
}
