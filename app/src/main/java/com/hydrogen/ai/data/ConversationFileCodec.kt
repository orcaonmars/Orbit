package com.hydrogen.ai.data

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import java.io.InputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * What a load of the saved chats file could not read. [unreadable] means the file as a whole was not a chats file
 * (not JSON, or no chat list in it); otherwise [skippedChats] chats and [skippedMessages] messages inside chats that
 * were kept had to be left out. [recoveryLimited] means the file broke off or didn't fit in memory, so more may be missing.
 */
data class ChatsLoadProblem(
    val unreadable: Boolean = false,
    val skippedChats: Int = 0,
    val skippedMessages: Int = 0,
    val preservationFailed: Boolean = false,
    val newerSchemaVersion: Int? = null,
    val recoveryLimited: Boolean = false
) {
    /** The one-off notice shown after starting. Plain words; the kept copy is why nothing is lost. */
    val notice: String
        get() = when {
            newerSchemaVersion != null -> "Your saved chats came from a newer version of Pagoda. Update before saving changes. The original file is unchanged."
            preservationFailed -> "Pagoda couldn't copy the damaged chats file, which is still on this phone. Free up storage to save changes again."
            recoveryLimited -> "Pagoda couldn't read all of your saved chats. Your old chats file was kept. You can export it in Settings."
            unreadable -> "Pagoda couldn't read your saved chats, so it started fresh. A copy of the old file is kept on this phone."
            skippedChats > 0 && skippedMessages > 0 ->
                "${count(skippedChats, "saved chat")} and ${count(skippedMessages, "message")} couldn't be read and were left out. A copy is kept on this phone."
            skippedChats > 0 -> "${count(skippedChats, "saved chat")} couldn't be read and ${if (skippedChats == 1) "was" else "were"} left out. A copy is kept on this phone."
            else -> "${count(skippedMessages, "message")} couldn't be read and ${if (skippedMessages == 1) "was" else "were"} left out. A copy is kept on this phone."
        }

    private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"
}

/**
 * Reads conversations.json as forgivingly as it can, so one damaged chat (a half-written file, a value a newer or
 * older Pagoda wrote differently) never costs every other chat or stops the app from starting. A chat that can't be
 * read whole is retried message by message, keeping the messages that can be read; a chat that still can't be read
 * is left out. Chats are read one at a time, whatever the size of the file. Pure and Android-free so it is unit-tested, including against a file written by Pagoda 0.1.
 */
object ConversationFileCodec {

    const val SCHEMA_VERSION = 1

    data class Decoded(val conversations: List<Conversation>, val problem: ChatsLoadProblem?)

    /** Above this, one chat is left out rather than read: no chat this app can write comes near it. */
    const val MAX_CHAT_BYTES = 20_000_000

    /**
     * Reads [input] chat by chat, so the size of the whole file doesn't matter. When the file breaks off, the chats before
     * the break are returned with [ChatsLoadProblem.recoveryLimited] set, because nothing can say how many came after it.
     */
    fun decode(input: InputStream, json: Json): Decoded {
        var version: Int? = null
        val chats = ChatReader(json)
        val end = ChatListScan(input, MAX_CHAT_BYTES).run(
            field = { name, value -> if (name == "schemaVersion") version = value.toIntOrNull() },
            chat = { bytes -> chats.add(bytes?.decodeToString()) }
        )
        if (end == ChatListScan.End.BLANK) return Decoded(emptyList(), null)
        // A newer version need not store conversations in an array. Recognize the
        // version before interpreting its contents so an ordinary save cannot replace it.
        val newerSchema = version?.takeIf { it > SCHEMA_VERSION }
        val broken = end == ChatListScan.End.BROKEN
        if (end == ChatListScan.End.NO_LIST || (broken && chats.kept.isEmpty())) {
            return Decoded(emptyList(), ChatsLoadProblem(unreadable = true, newerSchemaVersion = newerSchema,
                recoveryLimited = chats.memoryRanOut))
        }
        val limited = broken || chats.memoryRanOut
        val problem = if (limited || chats.skippedChats > 0 || chats.skippedMessages > 0 || newerSchema != null) {
            ChatsLoadProblem(skippedChats = chats.skippedChats, skippedMessages = chats.skippedMessages,
                newerSchemaVersion = newerSchema, recoveryLimited = limited)
        } else {
            null
        }
        return Decoded(chats.kept, problem)
    }

    /** Keeps every chat that can be read, whole or message by message, and counts what could not. */
    internal class ChatReader(private val json: Json) {
        val kept = mutableListOf<Conversation>()
        var skippedChats = 0
            private set
        var skippedMessages = 0
            private set
        var memoryRanOut = false
            private set

        /** Null for a chat that is too large or not text. */
        fun add(text: String?) {
            val repaired = if (text == null) null else try {
                guard { json.decodeFromString(Conversation.serializer(), text) }?.let { it to 0 }
                    ?: guard { json.parseToJsonElement(text) }?.let { repair(it, json) }
            } catch (_: OutOfMemoryError) {
                memoryRanOut = true
                null
            }
            if (repaired == null) {
                skippedChats++
            } else {
                kept += repaired.first
                skippedMessages += repaired.second
            }
        }
    }

    /** The chat with its unreadable messages left out, and how many were left out; null when even that fails. */
    private fun repair(item: JsonElement, json: Json): Pair<Conversation, Int>? {
        val chat = item as? JsonObject ?: return null
        val messages = chat["messages"] as? JsonArray ?: return null
        val (readable, rejected) = messages.partition { m -> guard { json.decodeFromJsonElement(ChatMessage.serializer(), m) } != null }
        val dropped = rejected.sumOf(::countDiscardedMessageRecords)
        if (dropped == 0) return null
        val fixed = guard {
            json.decodeFromJsonElement(Conversation.serializer(), JsonObject(chat + ("messages" to JsonArray(readable))))
        } ?: return null
        return fixed to dropped
    }

    /** Hidden versions are stored messages too. Count known records without recursing on damaged input. */
    private fun countDiscardedMessageRecords(root: JsonElement): Int {
        val pending = java.util.ArrayDeque<JsonElement>()
        pending.add(root)
        var count = 0
        while (pending.isNotEmpty()) {
            val message = pending.removeLast()
            count++
            val versions = (message as? JsonObject)?.get("otherVersions") as? JsonArray ?: continue
            for (version in versions) {
                val nested = (version as? JsonObject)?.get("messages") as? JsonArray ?: continue
                pending.addAll(nested)
            }
        }
        return count
    }

    /** Null for anything the decoder rejects; versions nest, so a crafted file could also overflow the stack. */
    private inline fun <T> guard(block: () -> T): T? =
        try {
            block()
        } catch (_: Exception) {
            null
        } catch (_: StackOverflowError) {
            null
        }
}
