package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageRole

/**
 * The chat for a model that reads only text. Null when the newest question itself has a picture, which must not be
 * dropped silently. Pictures of earlier messages become a short note, so the rest of the chat can go on. A document's
 * words are already part of its message.
 */
internal fun textOnlyHistory(messages: List<ChatMessage>): List<ChatMessage>? {
    val newest = messages.indexOfLast { it.role == MessageRole.USER }
    if (newest >= 0 && messages[newest].attachments.isNotEmpty()) return null
    return messages.map { message ->
        if (message.attachments.isEmpty()) return@map message
        val names = message.attachments.take(NAMED).map { it.displayName.replace(NOT_IN_A_NAME, " ").trim().takeWholeCharacters(80) }
            .filter(String::isNotEmpty)
        val more = message.attachments.size - names.size
        val list = (names + listOfNotNull("$more more".takeIf { more > 0 })).joinToString(", ")
        val note = "[Attached here earlier, and not visible to you: $list]"
        message.copy(content = listOf(message.content, note).filter(String::isNotBlank).joinToString("\n\n"), attachments = emptyList())
    }
}

private const val NAMED = 3
private val NOT_IN_A_NAME = Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}\\[\\]]+")

private fun String.takeWholeCharacters(limit: Int) = take(limit).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
