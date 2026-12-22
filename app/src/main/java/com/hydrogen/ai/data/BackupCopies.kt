package com.hydrogen.ai.data

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageVersions
import java.security.MessageDigest

/**
 * Finds chats on the phone that lack messages a backup still has. The backup's version can be added beside the chat;
 * the chat itself is never changed.
 *
 * Messages are matched by id, in every version. Ids are random and survive edits, versions, backups and restores.
 * The one exception is a failed reply that is tried again in place, which gets a new id, so a message with nothing
 * in it never counts as missing.
 */
internal object BackupCopies {

    /** [source] is the backup's version of a chat on the phone, and [missing] how many of its messages only it has. */
    data class Fuller(val source: Conversation, val missing: Int)

    /** [phone] must include the chats this restore adds, so what they bring is not offered again. */
    fun find(phone: List<Conversation>, backup: List<Conversation>, alreadyHere: Set<String>): List<Fuller> {
        val byId = phone.associateBy { it.id }
        val copies = phone.filter { it.id.startsWith(PREFIX) }.groupBy { it.id.substringBeforeLast('-') }
        return backup.mapNotNull { source ->
            val here = byId[source.id]?.takeIf { source.id in alreadyHere } ?: return@mapNotNull null
            if (copyId(source) in byId) return@mapNotNull null
            // An earlier copy counts too: restoring the same backup again must not add a second one.
            val known = (copies[copyGroup(source.id)].orEmpty() + here)
                .flatMapTo(HashSet()) { chat -> MessageVersions.everyMessage(chat.messages).map { it.id } }
            val missing = MessageVersions.everyMessage(source.messages)
                .filter { it.id !in known && hasContent(it) }.distinctBy { it.id }.count()
            if (missing == 0) null else Fuller(source, missing)
        }
    }

    /**
     * The whole backup version under its own id, listed like any chat even when the original is pinned or archived.
     * The copy starts at [now], like a branch: its replies were asked for, and paid for, in the original chat.
     */
    fun copyOf(fuller: Fuller, suffix: String, now: Long): Conversation = fuller.source.copy(
        id = copyId(fuller.source),
        title = title(fuller.source.title, suffix),
        createdAtEpochMs = now,
        pinned = false,
        archived = false
    )

    private fun hasContent(message: ChatMessage) = ConversationListTools.isVisible(message) &&
        (message.content.isNotBlank() || message.attachments.isNotEmpty() || message.missingFiles.isNotEmpty())

    private fun title(title: String, suffix: String): String {
        val limit = (ConversationListTools.MAX_TITLE_LENGTH - suffix.length).coerceAtLeast(0)
        if (title.length <= limit) return title + suffix
        var cut = (limit - 1).coerceAtLeast(0)
        if (cut > 0 && title[cut - 1].isHighSurrogate()) cut--
        return title.take(cut).trimEnd() + "\u2026" + suffix
    }

    /** The same backup version always gets the same id. */
    private fun copyId(source: Conversation): String =
        copyGroup(source.id) + "-" + digest(MessageVersions.everyMessage(source.messages).map { it.id }.toSortedSet())

    private fun copyGroup(chatId: String) = PREFIX + digest(listOf(chatId))

    private fun digest(ids: Iterable<String>): String {
        val sha = MessageDigest.getInstance("SHA-256")
        ids.forEach { sha.update(it.toByteArray()); sha.update(0.toByte()) }
        return sha.digest().take(16).joinToString("") { "%02x".format(it) }
    }

    private const val PREFIX = "backup-copy-"
}
