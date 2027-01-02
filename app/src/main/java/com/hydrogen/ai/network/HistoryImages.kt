package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole

/**
 * A photo in an earlier message that can no longer be read (its file was removed, or it is a kind this model can't
 * take) must not block every later message in the chat: a sent message's photos can't be removed. Only the message
 * being sent now fails on such a photo; earlier ones go without it and carry [LEFT_OUT_NOTE] instead.
 */
internal object HistoryImages {
    const val LEFT_OUT_NOTE = "[Pagoda note: a photo from this earlier message could not be read, so it was left out.]"

    /** Added to a request only; the saved message never holds it. File names stay on the phone, as for sent photos. */
    const val MISSING_FILES_NOTE = "[Pagoda note: one or more photos or files from this message are not available. " +
        "Do not guess what they contained.]"

    /**
     * The messages as a model should read them: each question that lost files when its chat came back from a backup
     * says so after its text. The result no longer lists those files, so a second pass adds nothing. Files on a reply
     * are never sent, so they need no note.
     */
    fun withMissingFilesNoted(messages: List<ChatMessage>): List<ChatMessage> {
        if (messages.none(::lostFiles)) return messages
        return messages.map { message ->
            if (!lostFiles(message)) message else message.copy(
                content = if (message.content.isBlank()) MISSING_FILES_NOTE else message.content + "\n\n" + MISSING_FILES_NOTE,
                missingFiles = emptyList()
            )
        }
    }

    private fun lostFiles(message: ChatMessage) = message.role == MessageRole.USER && message.missingFiles.isNotEmpty()

    /** Index of the message being sent now, the newest one from the person, or -1. */
    fun newestUserIndex(messages: List<ChatMessage>): Int = messages.indexOfLast { it.role == MessageRole.USER }
}
