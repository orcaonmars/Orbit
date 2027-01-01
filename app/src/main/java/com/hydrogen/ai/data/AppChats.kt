package com.hydrogen.ai.data

import android.util.JsonReader
import android.util.JsonToken
import com.hydrogen.ai.data.ChatHistoryFile.fields
import com.hydrogen.ai.data.ChatHistoryFile.identifier
import com.hydrogen.ai.data.ChatHistoryFile.limit
import com.hydrogen.ai.data.ChatHistoryFile.string
import com.hydrogen.ai.model.ImportedChats
import com.hydrogen.ai.model.MessageRole
import java.io.IOException
import java.io.StringReader
import java.time.DateTimeException
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A file another app's message had. Its contents stay in that app's backup. */
internal class AppFile(val name: String, val type: String)

/** One message as shown in the other app. A null [role] is a tool's or system's: only its [steps] are counted. */
internal class AppTurn(
    val key: String, val role: MessageRole?, val text: String, val time: Long?,
    val files: List<AppFile> = emptyList(), val steps: Int = 0
)

internal class AppChat(
    val key: String, val title: String?, val created: Long?, val updated: Long?, val turns: List<AppTurn>
)

// ---- Reading values that may be missing or of another kind in some version of the other app ----

internal operator fun JsonElement?.get(name: String): JsonElement? = (this as? JsonObject)?.get(name)
internal val JsonElement?.text: String? get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
internal val JsonElement?.number: Long? get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()?.toLong()
internal val JsonElement?.yes: Boolean get() = (this as? JsonPrimitive)?.takeIf { !it.isString }?.content == "true"
internal val JsonElement?.items: List<JsonElement> get() = (this as? JsonArray).orEmpty()

/** Milliseconds, from a number or from an ISO date with or without a time zone. */
internal val JsonElement?.time: Long? get() = number ?: text?.let(::isoTime)

private fun isoTime(raw: String): Long? {
    val date = raw.trim().replace(' ', 'T')
    return try {
        OffsetDateTime.parse(date).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        try {
            LocalDateTime.parse(date).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        } catch (_: DateTimeException) {
            null
        }
    }
}

internal fun shownRole(raw: String?): MessageRole? = when (raw?.lowercase()) {
    "user" -> MessageRole.USER
    "assistant" -> MessageRole.ASSISTANT
    else -> null
}

internal fun joined(parts: List<String>): String = parts.filter { it.isNotBlank() }.joinToString("\n\n")

internal fun fenced(code: String, language: String?): String {
    val fence = "`".repeat(maxOf(3, (Regex("`+").findAll(code).maxOfOrNull { it.value.length } ?: 0) + 1))
    return "$fence${language.orEmpty().filter { it.isLetterOrDigit() || it in "+-#." }}\n$code\n$fence"
}

/** One value as a tree that holds only the named fields, so settings, keys and pictures are never kept in memory. */
internal fun JsonReader.element(keep: Set<String>, checkActive: () -> Unit): JsonElement = when (peek()) {
    JsonToken.BEGIN_OBJECT -> {
        checkActive()
        val fields = linkedMapOf<String, JsonElement>()
        beginObject()
        while (hasNext()) {
            val name = nextName()
            if (name in keep) fields[name] = element(keep, checkActive) else skipValue()
        }
        endObject()
        JsonObject(fields)
    }
    JsonToken.BEGIN_ARRAY -> {
        val items = mutableListOf<JsonElement>()
        beginArray()
        while (hasNext()) {
            items += element(keep, checkActive)
            limit(items.size <= 50_000)
        }
        endArray()
        JsonArray(items)
    }
    JsonToken.STRING -> JsonPrimitive(nextString().also { limit(it.length <= 256_000) })
    JsonToken.NUMBER -> JsonPrimitive(nextDouble())
    JsonToken.BOOLEAN -> JsonPrimitive(nextBoolean())
    JsonToken.NULL -> { nextNull(); JsonNull }
    else -> throw IOException()
}

/**
 * Claude: one item of the export's `conversations.json`. Thinking, tool steps and the text of attached files stay behind.
 * They are skipped while reading, because one tool result can be longer than a whole chat.
 */
internal class ClaudeChat {
    private class Message(val key: String?, val parent: String?, val turn: AppTurn, val long: Boolean)

    private var id: String? = null
    private var name: String? = null
    private var created: Long? = null
    private var updated: Long? = null
    private var tip: String? = null
    private var messages: List<Message>? = null
    private var chars = 0
    val found get() = messages != null
    /** Over the limits. A single long version counts only when it is the one shown, which [chat] finds out. */
    var tooLong = false
        private set

    /** False when [name] isn't a field of a Claude chat. */
    fun take(name: String, reader: JsonReader, checkActive: () -> Unit): Boolean {
        with(reader) {
            when (name) {
                "uuid" -> id = identifier()
                "name" -> this@ClaudeChat.name = string()?.take(4096)
                "created_at" -> created = date()
                "updated_at" -> updated = date()
                "current_leaf_message_uuid" -> tip = identifier()
                "chat_messages" -> messages = list { checkActive(); if (tooLong) skipped() else message() }.filterNotNull()
                else -> return false
            }
        }
        return true
    }

    fun chat(): AppChat? {
        val path = shown(messages.orEmpty()) ?: return null
        if (path.size > 10_000 || path.any { it.long }) tooLong = true
        val turns = path.map { it.turn }
        val question = turns.firstOrNull { it.role == MessageRole.USER && it.text.isNotBlank() }?.text
        // Many of these chats never got a name. Their first words say more than "Imported chat" does.
        return AppChat(id ?: return null, name?.ifBlank { null } ?: question?.trim()?.lineSequence()?.first()?.take(60),
            created, updated, turns)
    }

    /**
     * An edited question leaves two messages with the same parent, or two without one. Then only the path to the open message counts, or to
     * the last one, so other versions are never mixed in. Older exports have no parents and are already in order.
     */
    private fun shown(all: List<Message>): List<Message>? {
        if (all.all { it.parent == null } || all.size == all.distinctBy { it.parent }.size) return all
        val byKey = all.associateBy { it.key }
        val path = ArrayDeque<Message>()
        val visited = hashSetOf<Message>()
        var cursor = tip?.let { byKey[it] } ?: all.lastOrNull()
        while (cursor != null) {
            if (!visited.add(cursor)) return null
            path.addFirst(cursor)
            cursor = cursor.parent?.let { byKey[it] }
        }
        return path
    }

    private fun JsonReader.date(): Long? = string()?.let { JsonPrimitive(it).time }

    private inline fun <T> JsonReader.list(item: () -> T): List<T> = buildList {
        if (peek() != JsonToken.BEGIN_ARRAY) return@buildList skipValue()
        beginArray()
        while (hasNext()) {
            limit(size < 200_000)
            add(item())
        }
        endArray()
    }

    private fun JsonReader.skipped(): Message? {
        skipValue()
        return null
    }

    private fun JsonReader.message(): Message {
        var key: String? = null
        var parent: String? = null
        var role: MessageRole? = null
        var time: Long? = null
        var plain = ""
        var blocks = emptyList<Pair<String?, String>>()
        val files = mutableListOf<AppFile>()
        fields { name ->
            when (name) {
                "uuid" -> key = identifier()
                "parent_message_uuid" -> parent = identifier()
                "sender" -> role = string().let { if (it == "human") MessageRole.USER else shownRole(it) }
                "created_at" -> time = date()
                "text" -> plain = string().orEmpty()
                "content" -> blocks = list { block() }
                "attachments", "files" -> files += list { file() }
                else -> skipValue()
            }
        }
        // The flat text of newer exports also holds thinking and stand-ins for tools. Older ones have nothing else.
        val text = if (blocks.isEmpty()) plain else joined(blocks.filter { it.first == "text" }.map { it.second })
        val long = text.length > 256_000
        if (!long) chars += text.length
        if (chars > 10_000_000) tooLong = true
        return Message(key, parent, AppTurn(key.orEmpty(), role, if (long) "" else text, time, files,
            blocks.count { it.first == "tool_use" }), long)
    }

    private fun JsonReader.block(): Pair<String?, String> {
        var type: String? = null
        var text = ""
        fields { name ->
            when (name) {
                "type" -> type = string()
                "text" -> text = string().orEmpty()
                else -> skipValue()
            }
        }
        return type to text
    }

    private fun JsonReader.file(): AppFile {
        var name = ""
        var type = ""
        fields { key ->
            when (key) {
                "file_name" -> name = string().orEmpty()
                "file_type" -> type = string().orEmpty()
                else -> skipValue()
            }
        }
        return AppFile(name, type)
    }
}

/** Chatbox: one session holds the current conversation and any older threads. Each becomes a chat of its own. */
internal object ChatboxChats {
    val KEEP = setOf(
        "id", "name", "threadName", "messages", "threads", "createdAt", "role", "contentParts", "content", "type", "text",
        "files", "pictures", "links", "title", "fileType", "timestamp", "isSummary",
        // Version 3 rows
        "session", "thread", "message", "activeThreadId", "threadId", "messageId", "rootMessageId", "activeChildId", "kind"
    )

    fun chats(session: JsonElement?): List<AppChat> {
        val id = session["id"].text ?: return emptyList()
        val name = session["name"].text
        val current = AppChat(id, name, null, null, session["messages"].items.map(::turn))
        val older = session["threads"].items.mapIndexedNotNull { index, thread ->
            AppChat("$id/${thread["id"].text ?: index}", thread["name"].text?.ifBlank { null } ?: name,
                thread["createdAt"].time, null, thread["messages"].items.map(::turn))
        }
        // An empty current conversation next to older threads is normal, not something that was skipped.
        return if (current.turns.isEmpty() && older.isNotEmpty()) older else listOf(current) + older
    }

    /** Version 3 keeps one row per message. The shown conversation follows each row's chosen child from the thread's root. */
    fun rows(rows: List<JsonElement>): List<AppChat?> {
        val session = rows.firstOrNull { it["type"].text == "session" }["session"]
        val id = session["id"].text ?: return listOf(null)
        val messages = rows.filter { it["type"].text == "message" }.map { it["message"] }
            .associateBy { it["threadId"].text to it["messageId"].text }
        val chats = rows.filter { it["type"].text == "thread" }.map { it["thread"] }.mapNotNull { thread ->
            val threadId = thread["threadId"].text ?: return@mapNotNull null
            val main = threadId == session["activeThreadId"].text
            val turns = mutableListOf<AppTurn>()
            val visited = hashSetOf<String>()
            var cursor = thread["rootMessageId"].text
            while (cursor != null && visited.add(cursor)) {
                val row = messages[threadId to cursor] ?: break
                if (row["kind"].text != "summary") turns += turn(row["message"])
                cursor = row["activeChildId"].text
            }
            val name = if (main) session["name"].text else thread["name"].text?.ifBlank { null } ?: session["name"].text
            AppChat(if (main) id else "$id/$threadId", name, thread["createdAt"].time, null, turns)
        }
        return chats.filter { it.turns.isNotEmpty() }.ifEmpty { listOf(null) }
    }

    private fun turn(message: JsonElement?): AppTurn {
        val parts = message["contentParts"].items
        val text = if (parts.isEmpty()) message["content"].text.orEmpty()
            else joined(parts.filter { it["type"].text == "text" }.map { it["text"].text.orEmpty() })
        val files = parts.filter { it["type"].text == "image" }.map { AppFile("", "image/*") } +
            message["pictures"].items.map { AppFile("", "image/*") } +
            message["files"].items.map { AppFile(it["name"].text.orEmpty(), it["fileType"].text.orEmpty()) } +
            message["links"].items.map { AppFile(it["title"].text.orEmpty(), "text/html") }
        return AppTurn(message["id"].text.orEmpty(), if (message["isSummary"].yes) null else shownRole(message["role"].text),
            text, message["timestamp"].time, files, parts.count { it["type"].text == "tool-call" })
    }
}

/** RikkaHub: each step of a chat is a list of versions, and an index that says which one is shown. */
internal object RikkaHubChats {
    fun turn(versions: List<JsonElement>, selected: Int): AppTurn? {
        val message = versions.getOrNull(selected) ?: versions.firstOrNull() ?: return null
        // A checkpoint is a summary RikkaHub wrote for the model, and a synthetic message is not something anyone typed.
        val hidden = message["isContextCheckpoint"].yes || message["isSynthetic"].yes
        val texts = mutableListOf<String>()
        val files = mutableListOf<AppFile>()
        var steps = 0
        for (part in message["parts"].items) when (kind(part["type"].text)) {
            "text" -> texts += part["text"].text.orEmpty()
            "image" -> files += AppFile("", "image/*")
            "video" -> files += AppFile("", "video/*")
            "audio" -> files += AppFile("", "audio/*")
            "document" -> files += AppFile(part["fileName"].text.orEmpty(), part["mime"].text.orEmpty())
            "tool", "toolcall", "servertool" -> steps++
        }
        return AppTurn(message["id"].text.orEmpty(), if (hidden) null else shownRole(message["role"].text), joined(texts),
            message["createdAt"].time, files, steps)
    }

    /** Older versions wrote the full class name, such as `…UIMessagePart.ToolCall`. */
    private fun kind(raw: String?) = raw.orEmpty().substringAfterLast('.').replace("_", "").lowercase()
}

/** Kelivo: replies that replaced each other share a group, and the chat names the version it shows. */
internal object KelivoChats {
    class Row(val id: String, val group: String?, val version: Long, val turn: AppTurn)

    val KEEP = setOf(
        "id", "title", "createdAt", "updatedAt", "messageIds", "versionSelections", "role", "content", "parts", "kind",
        "payload", "timestamp", "groupId", "version"
    )

    fun shown(rows: List<Row>, selections: JsonElement?): List<AppTurn> {
        val chosen = rows.groupBy { it.group ?: it.id }.mapValues { (group, versions) ->
            val wanted = selections[group].number
            (versions.firstOrNull { it.version == wanted } ?: versions.maxBy { it.version }).turn
        }
        return rows.map { it.group ?: it.id }.distinct().mapNotNull { chosen[it] }
    }

    fun turn(id: String, role: String?, time: Long?, parts: List<Pair<String, JsonElement?>>, plain: String?): AppTurn {
        val texts = mutableListOf<String>()
        val files = mutableListOf<AppFile>()
        var steps = 0
        for ((kind, payload) in parts) when (kind) {
            "text" -> texts += payload.text.orEmpty()
            "image" -> files += AppFile("", payload["mime"].text ?: "image/*")
            "file" -> files += AppFile(payload["name"].text.orEmpty(), payload["mime"].text.orEmpty())
            "tool_call" -> steps++
        }
        if (parts.isEmpty() && plain != null) texts += plainText(plain, files)
        return AppTurn(id, shownRole(role), joined(texts), time, files, steps)
    }

    /** Before parts, a file was a line of its own in the text: `[image:path]` or `[file:path|name|type]`. */
    private fun plainText(raw: String, files: MutableList<AppFile>): String {
        var fenced = false
        return raw.lineSequence().filter { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) fenced = !fenced
            val inside = trimmed.removeSuffix("]")
            when {
                fenced || inside == trimmed -> true
                inside.startsWith("[image:") -> { files += AppFile("", "image/*"); false }
                inside.startsWith("[file:") && inside.count { it == '|' } == 2 -> {
                    val (_, name, type) = inside.split('|')
                    files += AppFile(name, type)
                    false
                }
                else -> true
            }
        }.joinToString("\n")
    }

    /** The older archive's `chats.json`. Its two lists can come in any order. */
    fun legacy(reader: JsonReader, found: ChatHistoryFile.Found, checkActive: () -> Unit) {
        var chats = emptyList<JsonElement>()
        var messages = emptyList<JsonElement>()
        val steps = hashMapOf<String, Int>()
        reader.fields { name ->
            when (name) {
                "conversations" -> chats = element(reader, checkActive)
                "messages" -> messages = element(reader, checkActive)
                "toolEvents" -> reader.fields(50_000) { id -> steps[id] = reader.element(emptySet(), checkActive).items.size }
                else -> reader.skipValue()
            }
        }
        val byId = messages.associateBy { it["id"].text }
        for (chat in chats) {
            checkActive()
            val rows = chat["messageIds"].items.mapNotNull { byId[it.text] }.map { message ->
                val id = message["id"].text.orEmpty()
                val parts = message["parts"].items.map { part ->
                    val kind = part["kind"].text.orEmpty()
                    kind to if (kind == "text") part["payload"] else parsed(part["payload"].text)
                }
                val turn = turn(id, message["role"].text, message["timestamp"].time, parts, message["content"].text)
                Row(id, message["groupId"].text, message["version"].number ?: 0,
                    AppTurn(id, turn.role, turn.text, turn.time, turn.files, maxOf(turn.steps, steps[id] ?: 0)))
            }
            found.add(chat["id"].text?.let { id ->
                AppChat(id, chat["title"].text, chat["createdAt"].time, chat["updatedAt"].time, shown(rows, chat["versionSelections"]))
            })
        }
    }

    private fun element(reader: JsonReader, checkActive: () -> Unit) = reader.element(KEEP, checkActive).items
}

/** Cherry Studio 1 keeps names, messages and message text in three places of one JSON file. */
internal class CherryJson(private val checkActive: () -> Unit) {
    private class Name(val title: String?, val created: Long?, val updated: Long?)
    private class Block(val type: String?, val text: String, val file: AppFile?)

    private val names = hashMapOf<String, Name>()
    private val topics = mutableListOf<JsonElement>()
    private val blocks = hashMapOf<String, Block>()

    /** The saved state is JSON inside JSON, and also holds provider keys. Only the assistants' topic names are read. */
    fun names(reader: JsonReader) = reader.fields(10_000) { name ->
        if (name != "persist:cherry-studio") reader.skipValue() else {
            val state = JsonReader(StringReader(reader.string().orEmpty()))
            state.fields { part ->
                if (part != "assistants") state.skipValue()
                else assistants(JsonReader(StringReader(state.string().orEmpty())).element(NAMES, checkActive))
            }
        }
    }

    private fun assistants(state: JsonElement) {
        for (assistant in state["assistants"].items + listOfNotNull(state["defaultAssistant"])) {
            for (topic in assistant["topics"].items) {
                names[topic["id"].text ?: continue] = Name(topic["name"].text, topic["createdAt"].time, topic["updatedAt"].time)
            }
        }
    }

    fun data(reader: JsonReader) {
        // The first version of the format was a plain list, before chats had a table of their own.
        if (reader.peek() != JsonToken.BEGIN_OBJECT) throw AppBackups.Unsupported(ImportedChats.CHERRY)
        reader.fields { table ->
            when (table) {
                "topics" -> topics += reader.element(TOPICS, checkActive).items
                "message_blocks" -> {
                    var chars = 0
                    reader.beginArray()
                    while (reader.hasNext()) {
                        val block = reader.element(BLOCKS, checkActive)
                        val text = block["content"].text.orEmpty()
                        val kind = block["type"].text
                        val shown = kind == "main_text" || kind == "code"
                        if (shown) chars += text.length
                        limit(chars <= 20_000_000 && blocks.size < 500_000)
                        blocks[block["id"].text ?: continue] = Block(kind,
                            if (kind == "code") fenced(text, block["language"].text) else if (shown) text else "", file(block["file"]))
                    }
                    reader.endArray()
                }
                else -> reader.skipValue()
            }
        }
    }

    private fun file(file: JsonElement?) = AppFile((file["origin_name"] ?: file["name"]).text.orEmpty(), "")

    fun chats(): List<AppChat?> = topics.map { topic ->
        checkActive()
        val id = topic["id"].text ?: return@map null
        val messages = topic["messages"].items.filter { it["type"].text != "clear" }
        // Several models can answer one question. The chat shows one: the picked reply, or else the first.
        val answers = messages.filter { it["role"].text == "assistant" && it["askId"].text != null }.groupBy { it["askId"].text }
        val hidden = answers.values.flatMap { versions ->
            val shown = versions.firstOrNull { it["foldSelected"].yes } ?: versions.firstOrNull { it["useful"].yes } ?: versions.first()
            versions.filter { it !== shown }
        }
        val turns = messages.filter { message -> hidden.none { it === message } }.map(::turn)
        val name = names[id]
        AppChat(id, name?.title, name?.created, name?.updated, turns)
    }

    private fun turn(message: JsonElement): AppTurn {
        val own = message["blocks"].items.mapNotNull { blocks[it.text] }
        // Before blocks, the text and files were part of the message.
        val text = if (own.isEmpty()) message["content"].text.orEmpty() else joined(own.map { it.text })
        val files = own.filter { it.type in FILES }.mapNotNull { it.file }
            .ifEmpty { if (own.isEmpty()) message["files"].items.map(::file) else emptyList() }
        return AppTurn(message["id"].text.orEmpty(), shownRole(message["role"].text), text, message["createdAt"].time, files,
            own.count { it.type == "tool" })
    }

    private companion object {
        val NAMES = setOf("assistants", "defaultAssistant", "topics", "id", "name", "createdAt", "updatedAt")
        val TOPICS = setOf("id", "messages", "role", "content", "blocks", "createdAt", "askId", "foldSelected", "useful",
            "type", "files", "name", "origin_name")
        val BLOCKS = setOf("id", "type", "content", "language", "file", "name", "origin_name")
        val FILES = setOf("image", "file", "video")
    }
}

/** Cherry Studio 2 stores a message as a list of parts. */
internal fun cherryTurn(id: String, role: String, time: Long?, data: JsonElement?): AppTurn {
    val texts = mutableListOf<String>()
    val files = mutableListOf<AppFile>()
    var steps = 0
    for (part in data["parts"].items) {
        val type = part["type"].text.orEmpty()
        when {
            type == "text" -> texts += part["text"].text.orEmpty()
            type == "data-code" -> texts += fenced(part["data"]["content"].text.orEmpty(), part["data"]["language"].text)
            type == "file" -> files += AppFile(part["filename"].text.orEmpty(), part["mediaType"].text.orEmpty())
            type == "data-video" -> files += AppFile("", "video/*")
            type == "dynamic-tool" || type.startsWith("tool-") -> steps++
        }
    }
    return AppTurn(id, shownRole(role), joined(texts), time, files, steps)
}

/** The names Chatbox and Cherry Studio use at the top of a JSON file, taken as they pass by. */
internal class AppBackupJson(private val found: ChatHistoryFile.Found, private val checkActive: () -> Unit) {
    private var cherry: CherryJson? = null
    private val sessions = hashSetOf<String>()

    fun take(name: String, reader: JsonReader): Boolean {
        when {
            name == "chat-sessions-list" -> { found.app = ImportedChats.CHATBOX; reader.skipValue() }
            name == "chat-sessions" -> {
                found.app = ImportedChats.CHATBOX
                if (reader.peek() != JsonToken.BEGIN_ARRAY) reader.skipValue() else {
                    reader.beginArray()
                    while (reader.hasNext()) session(reader)
                    reader.endArray()
                }
            }
            name.startsWith("session:") -> { found.app = ImportedChats.CHATBOX; session(reader) }
            name == "localStorage" && reader.peek() == JsonToken.BEGIN_OBJECT -> cherry().names(reader)
            name == "indexedDB" -> cherry().data(reader)
            else -> return false
        }
        return true
    }

    private fun cherry() = cherry ?: CherryJson(checkActive).also { cherry = it; found.app = ImportedChats.CHERRY }

    private fun session(reader: JsonReader) {
        val session = reader.element(ChatboxChats.KEEP, checkActive)
        // A file can hold the same session in both the old list and the new form.
        if (sessions.add(session["id"].text ?: return found.add(null as AppChat?))) ChatboxChats.chats(session).forEach(found::add)
    }

    /** True when the file was one of these, so nothing else needs to be made of it. */
    fun finish(): Boolean {
        cherry?.chats()?.forEach(found::add)
        return found.app != null
    }
}
