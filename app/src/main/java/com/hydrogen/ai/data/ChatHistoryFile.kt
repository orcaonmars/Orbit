package com.hydrogen.ai.data

import android.util.JsonReader
import android.util.JsonToken
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.ImportedChats
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.network.SecretRedactor
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Base64
import java.util.PriorityQueue

/** A foreign archive is not a Pagoda backup. Only explicitly selected text fields enter a new chat. */
internal object ChatHistoryFile {
    /**
     * [files] and [steps] are what the new chats had and a text import leaves behind: attachments and tool steps.
     * [older] chats were left out: too long by themselves, or no room beside the newer ones.
     */
    class Preview(
        val chats: List<Conversation>, val duplicates: Int, val skipped: Int,
        val files: Int = 0, val steps: Int = 0, val app: String? = null, val older: Int = 0
    )
    class TooLarge : IOException()
    /** One chat is over its own limits. It has been read to its end, so the chats after it can still be imported. */
    private class ChatTooLong : IOException()
    /** The file ended inside an open array, object or string: the right kind of file, but cut short. */
    class CutShort(cause: Throwable) : IOException(cause)
    /** A share code from Pagoda Desktop that is incomplete or changed. */
    class DamagedCode : IOException()
    /** A share code from a newer Pagoda Desktop than this phone can read. */
    class NewerCode : IOException()

    /** Pagoda Desktop's "Copy share code": this prefix, then a Pagoda chat backup as base64url JSON. */
    const val CODE_PREFIX = "orbit-chat:v1:"
    private const val MAX_CODE = 27_000_000

    /** Other apps keep pictures, attached text and tool results in the same file. They are skipped, but have to be read past. */
    private const val MAX_BYTES = 512_000_000
    private const val MAX_STRING = 48_000_000
    private const val MAX_FIELDS = 200_000
    private const val MAX_CHATS = 5_000
    private const val MAX_ITEMS = 200_000
    private const val MAX_MESSAGES = 50_000
    private const val MAX_TEXT = 10_000_000
    private const val MAX_CHAT_TEXT = 2_000_000
    private const val MAX_TURN_TEXT = 256_000
    private const val MAX_NODES = 10_000
    private const val MAX_ID = 256

    /** [long]: over the limit, so its text wasn't kept. That only matters when this version is the one shown. */
    private class Turn(val role: MessageRole, val text: String, val time: Long?, val long: Boolean = false)
    private class Node(val parent: String?, val turn: Turn?)
    private val fileTag = Regex("<(?=pdf|slides|sheets)", RegexOption.IGNORE_CASE)
    private val address = Regex("""[\p{L}\p{N}._%+\-]{1,128}@[\p{L}\p{N}.\-]{1,255}""")

    /** Stream one mapping at a time. The caller owns the stream and runs this on an I/O dispatcher. */
    fun read(input: InputStream, existing: List<Conversation>, now: Long, checkActive: () -> Unit = {}): Preview {
        val found = Found(existing, now)
        read(input, found, now, checkActive)
        return found.preview()
    }

    /** Adds one file's chats to [found], so the numbered parts of one export share their limits. */
    internal fun read(input: InputStream, found: Found, now: Long, checkActive: () -> Unit) {
        val stream = BufferedInputStream(input)
        val code = shareCode(stream)
        val limited = Limited(code?.inputStream() ?: stream, checkActive)
        try {
            read(JsonReader(InputStreamReader(limited, Charsets.UTF_8.newDecoder())), found, now, checkActive)
        } catch (error: IOException) {
            if (error is TooLarge || error is NewerCode) throw error
            if (code != null) throw DamagedCode()
            if (limited.cutShort) throw CutShort(error)
            throw error
        } catch (error: RuntimeException) {
            // A code that decodes is the right kind of thing; if its contents don't parse, it was cut or changed.
            // Cancellation is a RuntimeException too, and must stay one.
            if (code != null && error !is kotlin.coroutines.cancellation.CancellationException) throw DamagedCode()
            throw error
        }
    }

    /** The JSON inside a pasted or saved share code, or null when the text isn't one. */
    private fun shareCode(stream: BufferedInputStream): ByteArray? {
        stream.mark(64)
        val head = ByteArray(64)
        var size = 0
        while (size < head.size) {
            val n = stream.read(head, size, head.size - size)
            if (n < 0) break
            size += n
        }
        stream.reset()
        val start = String(head, 0, size, Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        if (start.startsWith("orbit-chat:v") && !start.startsWith(CODE_PREFIX)) throw NewerCode()
        if (!start.startsWith(CODE_PREFIX)) return null
        val text = StringBuilder()
        val reader = InputStreamReader(stream, Charsets.UTF_8)
        val buffer = CharArray(8192)
        while (true) {
            val n = reader.read(buffer)
            if (n < 0) break
            text.append(buffer, 0, n)
            limit(text.length <= MAX_CODE)
        }
        val token = text.toString().removePrefix("\uFEFF").trim().removePrefix(CODE_PREFIX)
            .takeWhile { !it.isWhitespace() }.trimEnd('=')
        if (token.isEmpty() || !token.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }) throw DamagedCode()
        return try {
            Base64.getUrlDecoder().decode(token)
        } catch (_: IllegalArgumentException) {
            throw DamagedCode()
        }
    }

    private fun read(reader: JsonReader, found: Found, now: Long, checkActive: () -> Unit) {
        if (reader.peek() == JsonToken.BEGIN_OBJECT) {
            // Pagoda Desktop: one chat from "Export as JSON", or the chats in a share code. Same filters and limits.
            // Chatbox and Cherry Studio also write one object, with names of their own.
            reader.objectChats(found, now, checkActive)
        } else {
            reader.beginArray()
            while (reader.hasNext()) {
                checkActive()
                var steps = 0
                try {
                    val chat = reader.chat(now, checkActive) { claude ->
                        found.app = ImportedChats.CLAUDE
                        steps = claude.turns.sumOf { it.steps }
                    }
                    found.add(chat, steps)
                } catch (_: ChatTooLong) {
                    found.leaveOut()
                }
            }
            reader.endArray()
        }
        require(reader.peek() == JsonToken.END_DOCUMENT)
    }

    /**
     * The chats found so far, checked against those already here and against the limits every import shares. An export
     * is one file that can't be split, so when its text doesn't fit, the newest chats are kept instead of none.
     */
    internal class Found(existing: List<Conversation>, private val now: Long) {
        private val seen = existing.mapTo(hashSetOf()) { it.id }
        private class Kept(val chat: Conversation, val order: Int, val steps: Int) {
            val chars = chat.messages.sumOf { it.content.length }
        }
        private val chats = PriorityQueue(compareBy<Kept> { it.chat.updatedAtEpochMs }.thenByDescending { it.order })
        private var older = 0
        private var items = 0
        private var skipped = 0
        private var duplicates = 0
        private var messages = 0
        private var chars = 0
        var app: String? = null

        fun add(chat: Conversation?, toolSteps: Int = 0) {
            limit(++items <= MAX_ITEMS)
            when {
                chat == null -> skipped++
                !seen.add(chat.id) -> duplicates++
                else -> {
                    val added = Kept(chat, items, toolSteps)
                    messages += chat.messages.size
                    chars += added.chars
                    chats += added
                    while (chats.size > MAX_CHATS || messages > MAX_MESSAGES || chars > MAX_TEXT) {
                        val oldest = checkNotNull(chats.poll())
                        messages -= oldest.chat.messages.size
                        chars -= oldest.chars
                        older++
                    }
                }
            }
        }

        fun add(chat: AppChat?) {
            val conversation = try {
                chat?.let { appConversation(it, checkNotNull(app), now) }
            } catch (_: TooLarge) {
                return leaveOut()
            }
            add(conversation, chat?.turns.orEmpty().sumOf { it.steps })
        }

        fun leaveOut() {
            limit(++items <= MAX_ITEMS)
            older++
        }

        fun preview(): Preview {
            val kept = chats.sortedBy { it.order }
            return Preview(kept.map { it.chat }, duplicates, skipped,
                kept.sumOf { item -> item.chat.messages.sumOf { it.missingFiles.size } }, kept.sumOf { it.steps }, app, older)
        }
    }

    /** A chat from another app: its shown text, and the names of files that stay in that app's backup. */
    private fun appConversation(chat: AppChat, app: String, now: Long): Conversation? {
        limit(chat.turns.size <= MAX_NODES)
        val shown = chat.turns.filter { it.role != null && (it.text.isNotBlank() || it.files.isNotEmpty()) }
        if (shown.isEmpty()) return null
        limit(shown.all { it.text.length <= MAX_TURN_TEXT } && shown.sumOf { it.text.length } <= MAX_CHAT_TEXT)
        fun known(time: Long?) = time?.takeIf { it in 1..now }
        val chatId = opaque(app, chat.key)
        val start = known(chat.created) ?: shown.firstNotNullOfOrNull { known(it.time) } ?: 0L
        val fallback = start.takeIf { it > 0 } ?: known(chat.updated) ?: now
        var question: String? = null
        val messages = shown.mapIndexed { index, turn ->
            val messageId = opaque(chatId, "$index:${turn.key}")
            if (turn.role == MessageRole.USER) question = messageId
            ChatMessage(messageId, question ?: messageId, checkNotNull(turn.role), safeText(whole(turn.text).trim()),
                known(turn.time) ?: fallback, modelId = app,
                missingFiles = turn.files.mapIndexed { at, file ->
                    val name = safeText(whole(file.name).substringAfterLast('/').substringAfterLast('\\').trim()).take(120)
                    AttachmentManifestItem(opaque(messageId, "file:$at"), name, file.type.take(100), 0L, "")
                })
        }
        val label = ConversationListTools.normalizeTitle(safeText(whole(chat.title.orEmpty()))) ?: "Imported chat"
        return Conversation(chatId, label, start, maxOf(start, known(chat.updated) ?: messages.last().createdAtEpochMs),
            modelId = app, messages = messages)
    }

    /** One ChatGPT chat, or one Claude chat, which is also given to [onClaude]. */
    private fun JsonReader.chat(now: Long, checkActive: () -> Unit, onClaude: (AppChat) -> Unit): Conversation? {
        val claude = ClaudeChat()
        var id: String? = null
        var conversationId: String? = null
        var title: String? = null
        var created: Long? = null
        var updated: Long? = null
        var current: String? = null
        var archived = false
        val nodes = mutableMapOf<String, Node>()
        var chars = 0
        var tooLong = false
        fields { name ->
            if (!claude.take(name, this, checkActive)) when (name) {
                "id" -> id = identifier()
                "conversation_id" -> conversationId = identifier()
                "title" -> title = string()?.take(4096)
                "create_time" -> created = time(now)
                "update_time" -> updated = time(now)
                "is_archived" -> if (peek() == JsonToken.BOOLEAN) archived = nextBoolean() else skipValue()
                "current_node" -> current = identifier()
                "mapping" -> fields(MAX_FIELDS) { key ->
                    checkActive()
                    require(key.isNotBlank() && peek() == JsonToken.BEGIN_OBJECT)
                    if (tooLong) return@fields skipValue()
                    val node = node(now)
                    chars += node.turn?.text?.length ?: 0
                    nodes[key] = node
                    // Versions that aren't shown count only against memory.
                    if (chars > MAX_TEXT || nodes.size > MAX_MESSAGES) {
                        tooLong = true
                        nodes.clear()
                    }
                }
                else -> skipValue()
            }
        }
        if (tooLong || claude.tooLong) throw ChatTooLong()
        if (claude.found) {
            val chat = claude.chat() ?: return null
            if (claude.tooLong) throw ChatTooLong()
            onClaude(chat)
            return try {
                appConversation(chat, ImportedChats.CLAUDE, now)
            } catch (_: TooLarge) {
                throw ChatTooLong()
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
        if (path.size > MAX_NODES || path.any { it.second.long } || path.sumOf { it.second.text.length } > MAX_CHAT_TEXT) throw ChatTooLong()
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
                modelId = ImportedChats.CHATGPT)
        }
        val label = ConversationListTools.normalizeTitle(safeText(title.orEmpty())) ?: "Imported chat"
        return Conversation(chatId, label, start, maxOf(start, updated ?: messages.last().createdAtEpochMs),
            modelId = ImportedChats.CHATGPT, messages = messages, archived = archived)
    }

    /**
     * Pagoda Desktop's "Export as JSON": {format: "orbit-chat-export", version: 1, title, updated (ms), messages: [{role, text}]},
     * or the backup inside its share code: {format: "hydrogen-chat-backup", version: 1,
     * conversations: [{id, title, updatedAtEpochMs, messages: [{role, content, status}]}]}. A null entry had nothing readable.
     */
    private fun JsonReader.objectChats(found: Found, now: Long, checkActive: () -> Unit) {
        val other = AppBackupJson(found, checkActive)
        var format: String? = null
        var version: Int? = null
        var title: String? = null
        var updated: Long? = null
        var turns: List<Turn> = emptyList()
        val backup = mutableListOf<Conversation?>()
        fields(MAX_FIELDS) { name ->
            if (!other.take(name, this)) when (name) {
                "format" -> format = string()
                "version" -> version = if (peek() == JsonToken.NUMBER) nextInt() else { skipValue(); null }
                "title" -> title = string()?.also { limit(it.length <= 4096) }
                "updated" -> updated = epochMs(now)
                "messages" -> turns = turns(checkActive)
                "conversations" -> {
                    require(peek() == JsonToken.BEGIN_ARRAY)
                    beginArray()
                    while (hasNext()) {
                        checkActive()
                        limit(backup.size < MAX_CHATS)
                        var id: String? = null
                        var chatTitle: String? = null
                        var chatUpdated: Long? = null
                        var chatTurns: List<Turn> = emptyList()
                        fields { key ->
                            when (key) {
                                "id" -> id = identifier()
                                "title" -> chatTitle = string()?.also { limit(it.length <= 4096) }
                                "updatedAtEpochMs" -> chatUpdated = epochMs(now)
                                "messages" -> chatTurns = turns(checkActive)
                                else -> skipValue()
                            }
                        }
                        val key = id
                        backup += if (key == null) null else desktopConversation(opaque("orbit-chat", key), chatTitle, chatUpdated, chatTurns, now)
                    }
                    endArray()
                }
                else -> skipValue()
            }
        }
        when {
            other.finish() -> Unit
            format == "orbit-chat-export" && version == 1 -> {
                // The export carries no ID, so the same file imported twice is recognised by its title and ordered turns.
                val digest = MessageDigest.getInstance("SHA-256")
                digest.update("${title.orEmpty()}\u0000".toByteArray())
                for (turn in turns) digest.update("${turn.role}:${turn.text.length}:${turn.text}".toByteArray())
                found.add(desktopConversation(opaque("desktop", digest.digest().toHexString()), title, updated, turns, now))
            }
            format == "hydrogen-chat-backup" && (version ?: 1) == 1 -> backup.forEach { found.add(it) }
            format == "hydrogen-chat-backup" && (version ?: 1) > 1 -> throw NewerCode()
            else -> throw IllegalArgumentException()
        }
    }

    private fun JsonReader.epochMs(now: Long): Long? =
        if (peek() == JsonToken.NUMBER) nextLong().takeIf { it in 0..now } else { skipValue(); null }

    /** User and assistant turns with text. Failed replies are left out; a stopped reply keeps what arrived. */
    private fun JsonReader.turns(checkActive: () -> Unit): List<Turn> {
        val turns = mutableListOf<Turn>()
        var chars = 0
        require(peek() == JsonToken.BEGIN_ARRAY)
        beginArray()
        while (hasNext()) {
            checkActive()
            limit(turns.size < MAX_NODES)
            var role: MessageRole? = null
            var text = ""
            var failed = false
            fields { key ->
                when (key) {
                    "role" -> role = when (string()?.lowercase()) {
                        "user" -> MessageRole.USER
                        "assistant" -> MessageRole.ASSISTANT
                        else -> null
                    }
                    "text", "content" -> text = string().orEmpty().also { limit(it.length <= 256_000) }
                    "status" -> failed = string() == "FAILED"
                    else -> skipValue()
                }
            }
            val turnRole = role
            if (turnRole != null && !failed && text.isNotBlank()) {
                chars += text.length
                limit(chars <= MAX_CHAT_TEXT)
                turns += Turn(turnRole, text, null)
            }
        }
        endArray()
        return turns
    }

    private fun desktopConversation(chatId: String, title: String?, updated: Long?, turns: List<Turn>, now: Long): Conversation? {
        if (turns.isEmpty()) return null
        // Desktop exports carry only the last update, never the start (#165): the start stays unknown (0), which chat
        // info leaves out. Without an update time the import time is used for ordering, never shown as a start.
        val time = updated ?: now
        var question: String? = null
        val messages = turns.mapIndexed { index, turn ->
            val messageId = opaque(chatId, index.toString())
            if (turn.role == MessageRole.USER) question = messageId
            ChatMessage(messageId, question ?: messageId, turn.role, safeText(turn.text), time, modelId = ImportedChats.DESKTOP)
        }
        val label = ConversationListTools.normalizeTitle(safeText(title.orEmpty())) ?: "Imported chat"
        return Conversation(chatId, label, 0L, time, modelId = ImportedChats.DESKTOP, messages = messages)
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
        var long = false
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
                                    if (peek() != JsonToken.STRING) { skipValue(); continue }
                                    val part = nextString()
                                    if (length + part.length <= MAX_TURN_TEXT) append(part) else long = true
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
        if (!visible || (text.isBlank() && !long) || (type != "text" && type != "multimodal_text")) return null
        return Turn(role ?: return null, text, time, long)
    }

    internal inline fun JsonReader.fields(max: Int = 512, field: (String) -> Unit) {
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

    internal fun JsonReader.string(): String? = if (peek() == JsonToken.NULL) { nextNull(); null }
        else { require(peek() == JsonToken.STRING); nextString() }

    internal fun JsonReader.identifier(): String? = string()?.also {
        require(it.isNotBlank() && it.length <= MAX_ID)
    }

    private fun JsonReader.time(now: Long): Long? {
        if (peek() != JsonToken.NUMBER) { skipValue(); return null }
        return (nextDouble() * 1000).toLong().takeIf { it in 0..now }
    }

    private fun opaque(namespace: String, key: String): String =
        MessageDigest.getInstance("SHA-256").digest("orbit-history:$namespace:$key".encodeToByteArray(
            throwOnInvalidSequence = true)).toHexString()

    /** Half of an emoji, left by an app that cut a title short, must not fail the whole import. */
    private fun whole(raw: String): String = String(raw.toByteArray(Charsets.UTF_8), Charsets.UTF_8)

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
        return fileTag.replace(passive, "&lt;")
    }

    internal fun limit(valid: Boolean) { if (!valid) throw TooLarge() }

    /** Bound the input before the parser can allocate for a single huge string or nested metadata. */
    internal class Limited(val source: InputStream, val checkActive: () -> Unit) : InputStream() {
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
                if (quoted) limit(++length <= MAX_STRING)
            }
            return n
        }
    }
}
