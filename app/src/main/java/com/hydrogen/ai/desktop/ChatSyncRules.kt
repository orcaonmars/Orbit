package com.hydrogen.ai.desktop

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** The limits in Pagoda Desktop's docs/PROTOCOL.md, "Syncing chosen chats". */
internal const val SYNC_CHATS = 50
private const val SYNC_MESSAGES = 2_000
private const val SYNC_TEXT = 200_000
private const val SYNC_TITLE = 100
private const val SYNC_BYTES = 3_000_000
private val REVISION = Regex("[a-f0-9]{32}")
private val LINE_BREAKERS = Regex("[\\p{Cc}\\p{Zl}\\p{Zp}]")

/** A chat the PC offers. [revision] names its exact words and title. */
internal data class SyncedChat(val id: String, val title: String, val revision: String)

internal data class SyncedMessage(
    val id: String, val role: MessageRole, val text: String, val stopped: Boolean = false, val model: String? = null,
    /** The PC hid something that looks like a key. A phone that has this message keeps its own words. */
    val hidden: Boolean = false
)

internal data class SyncedView(val id: String, val title: String, val revision: String, val messages: List<SyncedMessage>)

/** [conflict] means the PC changed since [revision] was read, and saved nothing. */
internal data class SyncReceipt(val revision: String, val conflict: Boolean)

private fun JsonObject.marked(key: String) = get(key) == JsonPrimitive(true)
private fun String.revision() = also { require(REVISION.matches(this)) }
private fun String.syncTitle() = replace(LINE_BREAKERS, " ").trim().takeWhole(SYNC_TITLE).trim().ifEmpty { "Chat" }

internal fun JsonElement.syncedChats(): List<SyncedChat> {
    val chats = jsonArray.also { require(it.size <= SYNC_CHATS) }.map {
        val chat = it.jsonObject
        SyncedChat(chat.string("id").checkedId(), chat.string("title").syncTitle(), chat.string("revision").revision())
    }
    require(chats.distinctBy { it.id }.size == chats.size)
    return chats
}

internal fun JsonElement.syncedView(expected: String): SyncedView {
    val chat = jsonObject
    require(chat.string("id") == expected)
    val messages = (chat.getValue("messages") as JsonArray).also { require(it.size <= SYNC_MESSAGES) }.map {
        val message = it.jsonObject
        val text = message.string("text").also { words -> require(words.isNotBlank() && words.length <= SYNC_TEXT) }
        SyncedMessage(message.string("id").checkedId(), when (message.string("role")) {
            "user" -> MessageRole.USER
            "assistant" -> MessageRole.ASSISTANT
            else -> throw IllegalArgumentException("role")
        }, text, message.marked("stopped"), if ("model" in message) message.string("model").take(256) else null, message.marked("hidden"))
    }
    require(messages.distinctBy { it.id }.size == messages.size)
    return SyncedView(expected, chat.string("title").syncTitle(), chat.string("revision").revision(), messages)
}

internal fun JsonElement.syncReceipt() = jsonObject.let { SyncReceipt(it.string("revision").revision(), it.marked("conflict")) }

internal data class ChatMerge(val current: Conversation, val conflict: Conversation? = null)

internal object ChatSyncRules {
    private val finished = setOf(MessageStatus.COMPLETED, MessageStatus.FAILED, MessageStatus.CANCELLED)

    /** Files never travel. Their names do, in the form a Pagoda chat backup uses on the PC. */
    private fun files(message: ChatMessage) =
        (message.attachments + message.missingFiles).joinToString("\n\n") { "[file: ${it.displayName}]" }

    private fun words(message: ChatMessage) = listOf(message.content, files(message)).filter { it.isNotEmpty() }.joinToString("\n\n")

    /** The finished conversation on screen. Comparisons and replies that are still running stay here. */
    private fun shared(message: ChatMessage) = message.role != MessageRole.SYSTEM && !message.comparison &&
        message.status in finished && words(message).isNotBlank()

    fun title(chat: Conversation) = chat.title.syncTitle()

    fun view(chat: Conversation): List<SyncedMessage> = chat.messages.filter(::shared).map {
        SyncedMessage(it.id, it.role, words(it), it.status != MessageStatus.COMPLETED,
            it.modelId.takeIf { model -> it.role == MessageRole.ASSISTANT && model.isNotBlank() }?.take(256))
    }

    /** Tells later whether this chat changed on the phone since it last matched the PC. Never sent. */
    fun digest(chat: Conversation) = digest(title(chat), view(chat))

    private fun digest(title: String, messages: List<SyncedMessage>): String {
        val hash = MessageDigest.getInstance("SHA-256")
        fun add(text: String) { hash.update(text.encodeToByteArray()); hash.update(0) }
        add(title)
        messages.forEach { add(it.id); add(it.text) }
        return hash.digest().base64Url()
    }

    /** The chat as `chats.put` takes it, or null when it is too long or has a message the PC can't name. */
    fun wire(chat: Conversation): JsonArray? {
        val messages = view(chat)
        if (messages.size > SYNC_MESSAGES || messages.any { it.text.length > SYNC_TEXT || runCatching { it.id.checkedId() }.isFailure }) return null
        val result = buildJsonArray {
            messages.forEach { message ->
                add(buildJsonObject {
                    put("id", message.id)
                    put("role", if (message.role == MessageRole.USER) "user" else "assistant")
                    put("text", message.text)
                    if (message.stopped) put("stopped", true)
                    message.model?.let { put("model", it) }
                })
            }
        }
        return result.takeIf { it.toString().encodeToByteArray().size <= SYNC_BYTES }
    }

    /** True when the PC already has everything this chat holds. */
    fun matches(chat: Conversation, theirs: SyncedView): Boolean {
        val mine = view(chat)
        return title(chat) == theirs.title && mine.size == theirs.messages.size &&
            mine.zip(theirs.messages).all { (own, other) -> own.id == other.id && (other.hidden || own.text == other.text) }
    }

    /** [base] is present when the phone changed too. The last shared digest lets a rename and an edit combine. */
    fun combine(chat: Conversation, theirs: SyncedView, now: Long, base: ChatLink?): ChatMerge {
        if (base == null) return ChatMerge(merge(chat, theirs, now))
        val previous = base.title?.syncTitle()
        val local = title(chat)
        val titlesClash = local != theirs.title && local != previous && theirs.title != previous
        val mine = view(chat)
        val pcOnlyRenamed = previous != null && digest(previous, theirs.messages) == base.digest
        if (pcOnlyRenamed) {
            // The digest covers words and ids. The same id must still belong to the same speaker.
            val roles = mine.associate { it.id to it.role }
            require(theirs.messages.none { it.id in roles && roles[it.id] != it.role })
        }
        val next = merge(chat, if (pcOnlyRenamed) theirs.copy(messages = emptyList()) else theirs, now,
            takeTitle = theirs.title != previous)
        if (next === chat) return ChatMerge(chat)

        // A new tail alone costs the phone no words. Keep a separate, unchosen copy if its path would change.
        val edited = previous == null || digest(previous, mine) != base.digest
        val shown = view(next)
        val displaced = edited && mine.indices.any { i -> i >= shown.size || mine[i].id != shown[i].id || mine[i].text != shown[i].text }
        if (!titlesClash && !displaced) return ChatMerge(next)
        val copy = chat.copy(
            id = UUID.randomUUID().toString(), syncConflict = true, pinned = false, archived = false,
            createdAtEpochMs = now, updatedAtEpochMs = now,
            messages = MessageVersions.mapEvery(chat.messages) { it.copy(spend = emptyList()) }
        )
        return ChatMerge(next, copy)
    }

    /** Show the PC path. Different message ids keep the phone path behind the version arrows. */
    fun merge(chat: Conversation, theirs: SyncedView, now: Long, takeTitle: Boolean = true): Conversation {
        val title = if (takeTitle && theirs.title != title(chat)) theirs.title else chat.title
        val messages = merged(chat.messages, theirs.messages, now)
        return if (title == chat.title && messages == chat.messages) chat else chat.copy(title = title, messages = messages, updatedAtEpochMs = now)
    }

    private fun merged(start: List<ChatMessage>, theirs: List<SyncedMessage>, now: Long): List<ChatMessage> {
        var messages = start
        var index = 0
        for ((position, other) in theirs.withIndex()) {
            while (index < messages.size && !shared(messages[index])) index++
            if (index == messages.size) return messages + theirs.drop(position).toMessages(messages, now)
            if (messages[index].id != other.id) {
                val known = messages[index].otherVersions.withIndex().firstOrNull { it.value.messages.firstOrNull()?.id == other.id }
                if (known == null) {
                    val rest = theirs.drop(position).toMessages(messages.take(index), now)
                    return MessageVersions.addVersion(messages, index, rest.first()) + rest.drop(1)
                }
                // The PC went back to a version this phone still has.
                messages = (0 until MessageVersions.count(messages[index])).asSequence()
                    .map { MessageVersions.switchTo(messages, index, it) }.first { it[index].id == other.id }
            }
            val mine = messages[index]
            require(mine.role == other.role)
            if (!other.hidden && words(mine) != other.text) messages = messages.toMutableList().also { it[index] = mine.withWords(other.text) }
            index++
        }
        return messages
    }

    /** Keeps the files of a message whose words changed, unless the PC no longer names them. */
    private fun ChatMessage.withWords(text: String): ChatMessage {
        val names = files(this)
        return if (names.isNotEmpty() && text.endsWith(names)) copy(content = text.removeSuffix(names).trimEnd())
        else copy(content = text, attachments = emptyList(), missingFiles = emptyList())
    }

    /** A reply shares its correlation with the question before it, as it does when the phone asked. */
    private fun List<SyncedMessage>.toMessages(before: List<ChatMessage>, now: Long): List<ChatMessage> {
        var correlation = before.lastOrNull { it.role == MessageRole.USER }?.correlationId
        return map {
            if (it.role == MessageRole.USER) correlation = it.id
            ChatMessage(it.id, correlation ?: it.id, it.role, it.text, now, it.model.orEmpty(),
                if (it.stopped) MessageStatus.CANCELLED else MessageStatus.COMPLETED)
        }
    }
}
