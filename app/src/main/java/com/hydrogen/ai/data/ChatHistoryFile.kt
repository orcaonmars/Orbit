package com.hydrogen.ai.data

import android.util.JsonReader
import android.util.JsonToken
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.network.SecretRedactor
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest

/** A foreign archive is not an Orbit backup. Only explicitly selected text fields enter a new chat. */
internal object ChatHistoryFile {
    class Preview(val chats: List<Conversation>, val duplicates: Int, val skipped: Int)
    class TooLarge : IOException()
    /** The file ended inside an open array, object or string: the right kind of file, but cut short. */
    class CutShort(cause: Throwable) : IOException(cause)

    private const val MAX_BYTES = 128_000_000
    private const val MAX_CHATS = 5_000
    private const val MAX_MESSAGES = 50_000
    private const val MAX_TEXT = 10_000_000
    private const val MAX_CHAT_TEXT = 2_000_000
    private const val MAX_NODES = 10_000
    private const val MAX_ID = 256

    private class Turn(val role: MessageRole, val text: String, val time: Long?)
    private class Node(val parent: String?, val turn: Turn?)
    private val address = Regex("""[\p{L}\p{N}._%+\-]{1,128}@[\p{L}\p{N}.\-]{1,255}""")

    /** Stream one mapping at a time. The caller owns the stream and runs this on an I/O dispatcher. */
    fun read(input: InputStream, existing: List<Conversation>, now: Long, checkActive: () -> Unit = {}): Preview {
        val limited = Limited(input, checkActive)
        return try {
            read(JsonReader(InputStreamReader(limited, Charsets.UTF_8.newDecoder())), existing, now, checkActive)
        } catch (error: IOException) {
            if (error !is TooLarge && limited.cutShort) throw CutShort(error)
            throw error
        }
    }

    private fun read(reader: JsonReader, existing: List<Conversation>, now: Long, checkActive: () -> Unit): Preview {
        val seen = existing.mapTo(hashSetOf()) { it.id }
        val chats = mutableListOf<Conversation>()
        var skipped = 0
        var duplicates = 0
        var messages = 0
        var chars = 0
        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
            // One chat from Orbit Desktop's "Export as JSON". Same text filters and limits as a ChatGPT export.
            val chat = reader.desktopChat(now, checkActive)
            require(reader.peek() == JsonToken.END_DOCUMENT)
            return when {
                chat == null -> Preview(emptyList(), 0, 1)
                !seen.add(chat.id) -> Preview(emptyList(), 1, 0)
                else -> Preview(listOf(chat), 0, 0)
            }
        }
        reader.beginArray()
        while (reader.hasNext()) {
            checkActive()
            limit(chats.size + skipped + duplicates < MAX_CHATS)
            val chat = reader.chat(now, checkActive)
            when {
                chat == null -> skipped++
                !seen.add(chat.id) -> duplicates++
                else -> {
                    messages += chat.messages.size
                    chars += chat.messages.sumOf { it.content.length }
                    limit(messages <= MAX_MESSAGES && chars <= MAX_TEXT)
                    chats += chat
                }
            }
        }
        reader.endArray()
        require(reader.peek() == JsonToken.END_DOCUMENT)
        return Preview(chats, duplicates, skipped)
    }

    private fun JsonReader.chat(now: Long, checkActive: () -> Unit): Conversation? {
        var id: String? = null
        var conversationId: String? = null
        var title: String? = null
        var created: Long? = null
        var updated: Long? = null
        var current: String? = null
        var archived = false
        val nodes = mutableMapOf<String, Node>()
        var chars = 0
        fields { name ->
            when (name) {
                "id" -> id = identifier()
                "conversation_id" -> conversationId = identifier()
                "title" -> title = string()?.also { limit(it.length <= 4096) }
                "create_time" -> created = time(now)
                "update_time" -> updated = time(now)
                "is_archived" -> if (peek() == JsonToken.BOOLEAN) archived = nextBoolean() else skipValue()
                "current_node" -> current = identifier()
                "mapping" -> fields(MAX_NODES) { key ->
                    checkActive()
                    require(key.isNotBlank() && peek() == JsonToken.BEGIN_OBJECT)
                    val node = node(now)
                    chars += node.turn?.text?.length ?: 0
                    limit(chars <= MAX_CHAT_TEXT)
                    nodes[key] = node
                }
                else -> skipValue()
            }
        }
        // Never concatenate siblings after an edit. Only infer a missing pointer on one unbroken path.
        val tip = current ?: (nodes.keys - nodes.values.mapNotNull { it.parent }.toSet()).singleOrNull()
            ?: return null
        val path = mutableListOf<Pair<String, Turn>>()
        val visited = hashSetOf<String>()
        var cursor: String? = tip
        while (cursor != null) {
            val key = cursor
            if (!visited.add(key)) return null
            val node = nodes[key] ?: return null
            node.turn?.let { path += key to it }
            cursor = node.parent
        }
        if (path.isEmpty() || (current == null && visited.size != nodes.size)) return null
        path.reverse()
        val source = conversationId ?: id
        val chatId = if (source != null) opaque("chat", source) else {
            // Some exports lack a chat ID. Hash the ordered visible turns, not object order or the file name.
            val digest = MessageDigest.getInstance("SHA-256")
            for ((_, turn) in path) digest.update("${turn.role}:${turn.text.length}:${turn.text}".toByteArray())
            opaque("path", digest.digest().toHexString())
        }
        val start = created ?: path.first().second.time ?: updated ?: 0L
        var question: String? = null
        val messages = path.map { (key, turn) ->
            checkActive()
            val messageId = opaque(chatId, key)
            if (turn.role == MessageRole.USER) question = messageId
            ChatMessage(messageId, question ?: messageId, turn.role, safeText(turn.text), turn.time ?: start,
                modelId = "ChatGPT")
        }
        val label = ConversationListTools.normalizeTitle(safeText(title.orEmpty())) ?: "Imported chat"
        return Conversation(chatId, label, start, maxOf(start, updated ?: messages.last().createdAtEpochMs),
            modelId = "ChatGPT", messages = messages, archived = archived)
    }

    /** Orbit Desktop's export: {format: "orbit-chat-export", version: 1, title, updated (ms), messages: [{role, text}]}. */
    private fun JsonReader.desktopChat(now: Long, checkActive: () -> Unit): Conversation? {
        var format: String? = null
        var version: Int? = null
        var title: String? = null
        var updated: Long? = null
        val turns = mutableListOf<Turn>()
        var chars = 0
        fields { name ->
            when (name) {
                "format" -> format = string()
                "version" -> version = if (peek() == JsonToken.NUMBER) nextInt() else { skipValue(); null }
                "title" -> title = string()?.also { limit(it.length <= 4096) }
                "updated" -> updated = if (peek() == JsonToken.NUMBER) nextLong().takeIf { it in 0..now } else { skipValue(); null }
                "messages" -> {
                    require(peek() == JsonToken.BEGIN_ARRAY)
                    beginArray()
                    while (hasNext()) {
                        checkActive()
                        limit(turns.size < MAX_NODES)
                        var role: MessageRole? = null
                        var text = ""
                        fields { key ->
                            when (key) {
                                "role" -> role = when (string()) {
                                    "user" -> MessageRole.USER
                                    "assistant" -> MessageRole.ASSISTANT
                                    else -> null
                                }
                                "text" -> text = string().orEmpty().also { limit(it.length <= 256_000) }
                                else -> skipValue()
                            }
                        }
                        val turnRole = role
                        if (turnRole != null && text.isNotBlank()) {
                            chars += text.length
                            limit(chars <= MAX_CHAT_TEXT)
                            turns += Turn(turnRole, text, null)
                        }
                    }
                    endArray()
                }
                else -> skipValue()
            }
        }
        require(format == "orbit-chat-export" && version == 1)
        if (turns.isEmpty()) return null
        // The export carries no ID, so the same file imported twice is recognised by its title and ordered turns.
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("${title.orEmpty()}\u0000".toByteArray())
        for (turn in turns) digest.update("${turn.role}:${turn.text.length}:${turn.text}".toByteArray())
        val chatId = opaque("desktop", digest.digest().toHexString())
        val time = updated ?: now
        var question: String? = null
        val messages = turns.mapIndexed { index, turn ->
            val messageId = opaque(chatId, index.toString())
            if (turn.role == MessageRole.USER) question = messageId
            ChatMessage(messageId, question ?: messageId, turn.role, safeText(turn.text), time, modelId = "Orbit Desktop")
        }
        val label = ConversationListTools.normalizeTitle(safeText(title.orEmpty())) ?: "Imported chat"
        return Conversation(chatId, label, time, time, modelId = "Orbit Desktop", messages = messages)
    }

    private fun JsonReader.node(now: Long): Node {
        var parent: String? = null
        var turn: Turn? = null
        fields { name ->
            when (name) {
                "parent" -> parent = identifier()
                "message" -> turn = readTurn(now)
                else -> skipValue()
            }
        }
        return Node(parent, turn)
    }

    private fun JsonReader.readTurn(now: Long): Turn? {
        var role: MessageRole? = null
        var time: Long? = null
        var visible = true
        var type: String? = null
        var text = ""
        fields { name ->
            when (name) {
                "author" -> fields { key ->
                    if (key == "role") role = when (string()) {
                        "user" -> MessageRole.USER
                        "assistant" -> MessageRole.ASSISTANT
                        else -> null
                    } else skipValue()
                }
                "recipient" -> if (string() !in listOf(null, "all")) visible = false
                "channel" -> if (string() !in listOf(null, "final")) visible = false
                "create_time" -> time = time(now)
                "metadata" -> fields { key ->
                    when (key) {
                        "is_visually_hidden_from_conversation", "is_user_system_message", "is_hidden" ->
                            if (nextBoolean()) visible = false
                        else -> skipValue()
                    }
                }
                "content" -> fields { key ->
                    when {
                        key == "content_type" -> type = string()
                        key == "parts" && peek() == JsonToken.BEGIN_ARRAY -> {
                            beginArray()
                            text = buildString {
                                while (hasNext()) {
                                    // Mixed messages may contain asset descriptors. Never follow or stringify them.
                                    if (peek() == JsonToken.STRING) append(nextString()) else skipValue()
                                    limit(length <= 256_000)
                                }
                            }
                            endArray()
                        }
                        else -> skipValue()
                    }
                }
                else -> skipValue()
            }
        }
        if (!visible || text.isBlank() || (type != "text" && type != "multimodal_text")) return null
        return Turn(role ?: return null, text, time)
    }

    private inline fun JsonReader.fields(max: Int = 512, field: (String) -> Unit) {
        if (peek() == JsonToken.NULL) return nextNull()
        require(peek() == JsonToken.BEGIN_OBJECT)
        val names = hashSetOf<String>()
        beginObject()
        while (hasNext()) {
            val name = nextName()
            limit(name.length <= MAX_ID && names.size < max)
            require(names.add(name))
            field(name)
        }
        endObject()
    }

    private fun JsonReader.string(): String? = if (peek() == JsonToken.NULL) { nextNull(); null }
        else { require(peek() == JsonToken.STRING); nextString() }

    private fun JsonReader.identifier(): String? = string()?.also {
        require(it.isNotBlank() && it.length <= MAX_ID)
    }

    private fun JsonReader.time(now: Long): Long? {
        if (peek() != JsonToken.NUMBER) { skipValue(); return null }
        return (nextDouble() * 1000).toLong().takeIf { it in 0..now }
    }

    private fun opaque(namespace: String, key: String): String =
        MessageDigest.getInstance("SHA-256").digest("orbit-history:$namespace:$key".encodeToByteArray(
            throwOnInvalidSequence = true)).toHexString()

    private fun safeText(raw: String): String {
        raw.encodeToByteArray(throwOnInvalidSequence = true)
        val redacted = SecretRedactor.redact(raw)
        // Imported text can never create a PC request card or write a document preview to the cache.
        val clean = if ('@' in redacted) address.replace(redacted, SecretRedactor.HIDDEN) else redacted
        val passive = if (clean.contains("orbit-pc", ignoreCase = true)) {
            // Keep ordinary references intact. A fenced language is just an example here.
            clean.lineSequence().joinToString("\n") { line ->
                val trimmed = line.trim()
                if ((trimmed.startsWith("```") || trimmed.startsWith("~~~")) &&
                    trimmed.trimStart('`', '~').trim().equals("orbit-pc", ignoreCase = true)
                ) line.replace("orbit-pc", "text", ignoreCase = true) else line
            }
        } else clean
        return passive.replace("<pdf", "&lt;pdf", ignoreCase = true)
    }

    private fun limit(valid: Boolean) { if (!valid) throw TooLarge() }

    /** Bound the input before the parser can allocate for a single huge string or nested metadata. */
    private class Limited(val source: InputStream, val checkActive: () -> Unit) : InputStream() {
        private var remaining = MAX_BYTES
        private var depth = 0
        private var quoted = false
        private var escaped = false
        private var length = 0
        private var ended = false
        val cutShort get() = ended && (depth > 0 || quoted)

        override fun read(): Int {
            val buffer = ByteArray(1)
            return if (read(buffer, 0, 1) < 0) -1 else buffer[0].toInt() and 255
        }

        override fun read(buffer: ByteArray, offset: Int, count: Int): Int {
            checkActive()
            if (count == 0) return 0
            val n = source.read(buffer, offset, minOf(count, remaining + 1))
            if (n == 0) throw IOException()
            if (n < 0) { ended = true; return n }
            remaining -= n
            limit(remaining >= 0)
            for (i in offset until offset + n) {
                val ch = buffer[i].toInt().toChar()
                when {
                    escaped -> escaped = false
                    quoted && ch == '\\' -> escaped = true
                    ch == '"' -> { quoted = !quoted; length = 0 }
                    !quoted && (ch == '[' || ch == '{') -> limit(++depth <= 64)
                    !quoted && (ch == ']' || ch == '}') -> depth--
                }
                if (quoted) limit(++length <= 2_000_000)
            }
            return n
        }
    }
}
