package com.hydrogen.ai.data

import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.util.JsonReader
import android.util.JsonToken
import com.hydrogen.ai.data.ChatHistoryFile.limit
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ImportedChats
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Backups from RikkaHub, Kelivo, Chatbox and Cherry Studio, and a ChatGPT export that is still zipped.
 *
 * An archive is copied to a private folder first, because its index is at its end and a database can only be opened as a
 * file. The copy is deleted when reading ends, and before the next import if the app was closed in between.
 * Settings, keys, assistants and media are never opened.
 */
internal object AppBackups {
    const val FOLDER = "chat_imports"

    /** The other app encrypted this backup, and only it can open it. */
    class Encrypted(val app: String) : IOException()
    /** The right app, but a kind of backup with no chats Orbit can read. */
    class Unsupported(val app: String) : IOException()
    class NoRoom : IOException()

    private const val MAX_ARCHIVE = 8_000_000_000L
    private const val MAX_DATABASE = 2_000_000_000L
    private const val MAX_ENTRIES = 200_000
    private const val SPARE = 100_000_000L
    private const val CHUNK = 200_000
    private const val MAX_JSON = 16_000_000

    fun read(
        input: InputStream, workspace: File?, existing: List<Conversation>, now: Long, checkActive: () -> Unit = {}
    ): ChatHistoryFile.Preview {
        val stream = BufferedInputStream(input)
        stream.mark(16)
        val head = ByteArray(8)
        var size = 0
        while (size < head.size) {
            val n = stream.read(head, size, head.size - size)
            if (n < 0) break
            size += n
        }
        stream.reset()
        val start = String(head, 0, size, Charsets.ISO_8859_1)
        if (start == "KELIVENC") throw Encrypted(ImportedChats.KELIVO)
        if (workspace == null || !start.startsWith("PK\u0003\u0004")) return ChatHistoryFile.read(stream, existing, now, checkActive)
        LocalDataCleanup.deleteTree(workspace)
        if (!workspace.mkdirs()) throw IOException()
        return try {
            val archive = File(workspace, "archive")
            copy(stream, archive, MAX_ARCHIVE, checkActive)
            ZipFile(archive).use { Archive(it, workspace, existing, now, checkActive).read() }
        } catch (_: StackOverflowError) {
            throw IOException()
        } finally {
            runCatching { LocalDataCleanup.deleteTree(workspace) }
        }
    }

    private fun copy(input: InputStream, target: File, max: Long, checkActive: () -> Unit) {
        var written = 0L
        target.outputStream().use { output ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                checkActive()
                val n = input.read(buffer)
                if (n < 0) break
                if (written / SPARE != (written + n) / SPARE || written == 0L) {
                    if (target.usableSpace < SPARE * 2) throw NoRoom()
                }
                written += n
                limit(written <= max)
                output.write(buffer, 0, n)
            }
        }
    }

    private class Archive(
        private val zip: ZipFile, private val workspace: File, private val existing: List<Conversation>,
        private val now: Long, private val checkActive: () -> Unit
    ) {
        private val entries: Map<String, ZipEntry> = buildMap {
            limit(zip.size() <= MAX_ENTRIES)
            for (entry in zip.entries()) if (!entry.isDirectory) put(entry.name.replace('\\', '/').removePrefix("./"), entry)
        }
        private val found = ChatHistoryFile.Found(existing, now)

        fun read(): ChatHistoryFile.Preview {
            val chatGpt = entries.keys.filter { Regex("""(.*/)?conversations(-\d+)?\.json""").matches(it) }.sorted()
            when {
                "rikka_hub.db" in entries -> database(ImportedChats.RIKKAHUB, "rikka_hub.db", ::rikkaHub)
                "database/kelivo.db" in entries -> database(ImportedChats.KELIVO, "database/kelivo.db", ::kelivo)
                "chats.json" in entries -> {
                    found.app = ImportedChats.KELIVO
                    json("chats.json") { KelivoChats.legacy(it, found, checkActive) }
                }
                "Data/cherrystudio.sqlite" in entries -> database(ImportedChats.CHERRY, "Data/cherrystudio.sqlite", ::cherry)
                "data.json" in entries -> return open("data.json") { ChatHistoryFile.read(it, existing, now, checkActive) }
                "metadata.json" in entries && small("metadata.json")["appName"].text == "Cherry Studio" ->
                    throw Unsupported(ImportedChats.CHERRY)
                "manifest.json" in entries && small("manifest.json")["format"].text == "chatbox-backup" -> chatbox()
                chatGpt.isNotEmpty() -> return parts(chatGpt)
                else -> throw IllegalArgumentException()
            }
            return found.preview()
        }

        /** A large ChatGPT export comes in numbered parts. A chat found in an earlier part counts as already here. */
        private fun parts(names: List<String>): ChatHistoryFile.Preview {
            val chats = mutableListOf<Conversation>()
            var duplicates = 0
            var skipped = 0
            for (name in names) {
                val part = open(name) { ChatHistoryFile.read(it, existing + chats, now, checkActive) }
                chats += part.chats
                duplicates += part.duplicates
                skipped += part.skipped
                limit(chats.size <= 5_000 && chats.sumOf { it.messages.size } <= 50_000 &&
                    chats.sumOf { chat -> chat.messages.sumOf { it.content.length } } <= 10_000_000)
            }
            return ChatHistoryFile.Preview(chats, duplicates, skipped, app = ImportedChats.CHATGPT)
        }

        private fun <T> open(name: String, read: (InputStream) -> T): T = zip.getInputStream(entries.getValue(name)).use(read)

        private fun <T> json(name: String, read: (JsonReader) -> T): T = open(name) { stream ->
            read(JsonReader(ChatHistoryFile.Limited(stream, checkActive).reader(Charsets.UTF_8)))
        }

        private fun small(name: String): JsonElement? {
            if (entries.getValue(name).size !in 0..16_000_000) return null
            return json(name) { it.element(setOf("appName", "format", "formatVersion"), checkActive) }
        }

        private fun chatbox() {
            found.app = ImportedChats.CHATBOX
            if ((small("manifest.json")["formatVersion"].number ?: 0) > 3) throw Unsupported(ImportedChats.CHATBOX)
            val names = entries.keys.filter { it.startsWith("sessions/") }.sorted()
            for (name in names) when {
                name.endsWith("/session.json") -> {
                    val chats = ChatboxChats.chats(json(name) { it.element(ChatboxChats.KEEP, checkActive) })
                    if (chats.isEmpty()) found.add(null as AppChat?) else chats.forEach(found::add)
                }
                name.endsWith(".jsonl") -> {
                    val rows = json(name) { reader ->
                        // One row per line. A lenient reader takes values that follow each other.
                        reader.isLenient = true
                        buildList {
                            while (reader.peek() != JsonToken.END_DOCUMENT) {
                                add(reader.element(ChatboxChats.KEEP, checkActive))
                                limit(size <= 50_000)
                            }
                        }
                    }
                    ChatboxChats.rows(rows).forEach(found::add)
                }
            }
        }

        // ---- Databases ----

        private fun database(app: String, name: String, read: (SQLiteDatabase) -> Unit) {
            found.app = app
            val file = File(workspace, "chats.db")
            open(name) { copy(it, file, MAX_DATABASE, checkActive) }
            // Recent messages can still be in the log beside the database. RikkaHub drops the `.db` from its name.
            listOf("$name-wal", "${name.substringBeforeLast('.')}-wal").firstOrNull { it in entries }?.let { log ->
                open(log) { copy(it, File(workspace, "chats.db-wal"), MAX_DATABASE, checkActive) }
            }
            SQLiteDatabase.openDatabase(file.path, null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS, DatabaseErrorHandler { }).use(read)
        }

        /** The columns of a plain table. A view or a virtual table could run code of the file's choosing, so neither counts. */
        private fun SQLiteDatabase.columns(table: String): Set<String> {
            val plain = rows("SELECT sql FROM sqlite_master WHERE type = 'table' AND lower(name) = lower(?)", table) { it.getString(0) }
                .singleOrNull()?.trimStart()?.startsWith("CREATE TABLE", ignoreCase = true) ?: false
            if (!plain) return emptySet()
            return rows("PRAGMA table_info($table)") { it.getString(1).lowercase() }.toSet()
        }

        private fun <T> SQLiteDatabase.rows(sql: String, vararg arguments: String, row: (Cursor) -> T): List<T> =
            rawQuery(sql, arguments).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        checkActive()
                        limit(size < 500_000)
                        add(row(cursor))
                    }
                }
            }

        private fun Cursor.text(index: Int): String? = if (isNull(index)) null else getString(index)
        private fun Cursor.time(index: Int): Long? = if (isNull(index)) null else getLong(index)

        /** Android can't return a row over 2 MB, so long text comes in pieces. */
        private fun SQLiteDatabase.long(table: String, column: String, row: Long): String {
            val length = rows("SELECT length($column) FROM $table WHERE rowid = $row") { it.getLong(0) }.single()
            limit(length <= MAX_JSON)
            return buildString {
                for (from in 1..length step CHUNK.toLong()) {
                    append(rows("SELECT substr($column, $from, $CHUNK) FROM $table WHERE rowid = $row") { it.text(0) }.single().orEmpty())
                }
            }
        }

        private fun rikkaHub(db: SQLiteDatabase) {
            if ("nodes" !in db.columns("ConversationEntity")) throw Unsupported(ImportedChats.RIKKAHUB)
            val split = "select_index" in db.columns("message_node")
            class Chat(val row: Long, val id: String, val title: String?, val created: Long?, val updated: Long?)
            val chats = db.rows("SELECT rowid, id, title, create_at, update_at FROM ConversationEntity ORDER BY update_at DESC") {
                Chat(it.getLong(0), it.getString(1), it.text(2), it.time(3), it.time(4))
            }
            for (chat in chats) {
                val turns = if (split) {
                    db.rows("SELECT rowid, select_index FROM message_node WHERE conversation_id = ? ORDER BY node_index", chat.id) {
                        it.getLong(0) to it.getInt(1)
                    }.mapNotNull { (row, selected) -> RikkaHubChats.turn(parsed(db.long("message_node", "messages", row)).items, selected) }
                } else {
                    // Older versions kept the whole chat in one column.
                    parsed(db.long("ConversationEntity", "nodes", chat.row)).items.mapNotNull {
                        RikkaHubChats.turn(it["messages"].items, it["selectIndex"].number?.toInt() ?: 0)
                    }
                }
                found.add(AppChat(chat.id, chat.title, chat.created, chat.updated, turns))
            }
        }

        private fun kelivo(db: SQLiteDatabase) {
            val messageColumns = db.columns("message_rows")
            val split = "payload" in db.columns("message_part_rows")
            if (db.columns("conversation_rows").isEmpty() || messageColumns.isEmpty() || (!split && "content" !in messageColumns)) {
                throw Unsupported(ImportedChats.KELIVO)
            }
            class Chat(val id: String, val title: String?, val created: Long?, val updated: Long?, val selections: String?)
            val chats = db.rows("SELECT id, title, created_at, updated_at, version_selections_json FROM conversation_rows ORDER BY updated_at DESC") {
                // Times are in microseconds.
                Chat(it.getString(0), it.text(1), it.time(2)?.div(1000), it.time(3)?.div(1000), it.text(4))
            }
            for (chat in chats) {
                val parts = if (!split) emptyMap() else db.rows(
                    // A tool's result can be long, and only the number of steps is used.
                    "SELECT revision_id, kind, CASE WHEN kind IN ('text', 'image', 'file') THEN substr(payload, 1, 256001) END " +
                        "FROM message_part_rows WHERE conversation_id = ? ORDER BY revision_id, ordinal", chat.id
                ) {
                    val kind = it.getString(1)
                    val payload = it.text(2)
                    it.getString(0) to (kind to if (kind == "text") payload?.let(::JsonPrimitive) else parsed(payload))
                }.groupBy({ it.first }, { it.second })
                val plain = if (split) "NULL" else "substr(content, 1, 256001)"
                val rows = db.rows("SELECT id, role, timestamp, group_id, version, $plain FROM message_rows " +
                    "WHERE conversation_id = ? ORDER BY message_order", chat.id) {
                    val id = it.getString(0)
                    KelivoChats.Row(id, it.text(3), it.getLong(4),
                        KelivoChats.turn(id, it.text(1), it.time(2)?.div(1000), parts[id].orEmpty(), it.text(5)))
                }
                found.add(AppChat(chat.id, chat.title, chat.created, chat.updated, KelivoChats.shown(rows, parsed(chat.selections))))
            }
        }

        private fun cherry(db: SQLiteDatabase) {
            if ("active_node_id" !in db.columns("topic") || "data" !in db.columns("message")) throw Unsupported(ImportedChats.CHERRY)
            class Topic(val id: String, val name: String?, val tip: String?, val created: Long?, val updated: Long?)
            class Node(val row: Long, val id: String, val parent: String?, val role: String, val created: Long?)
            val topics = db.rows("SELECT id, name, active_node_id, created_at, updated_at FROM topic WHERE deleted_at IS NULL ORDER BY updated_at DESC") {
                Topic(it.getString(0), it.text(1), it.text(2), it.time(3), it.time(4))
            }
            for (topic in topics) {
                val nodes = db.rows("SELECT rowid, id, parent_id, role, created_at FROM message WHERE topic_id = ? AND deleted_at IS NULL " +
                    "ORDER BY created_at, id", topic.id) {
                    Node(it.getLong(0), it.getString(1), it.text(2), it.getString(3), it.time(4))
                }.associateBy { it.id }
                // Up from the reply that was open, so other versions of a question or answer are never mixed in.
                val path = ArrayDeque<Node>()
                val visited = hashSetOf<String>()
                var cursor = nodes[topic.tip] ?: nodes.values.lastOrNull()
                while (cursor != null && visited.add(cursor.id)) {
                    path.addFirst(cursor)
                    cursor = nodes[cursor.parent]
                }
                val turns = path.filter { it.role != "root" }.map {
                    cherryTurn(it.id, it.role, it.created, parsed(db.long("message", "data", it.row)))
                }
                found.add(AppChat(topic.id, topic.name, topic.created, topic.updated, turns))
            }
        }
    }
}

/** JSON kept as text in a database. One damaged message is left out; it doesn't fail the rest. */
internal fun parsed(raw: String?): JsonElement? = if (raw.isNullOrBlank()) null else try {
    Json.parseToJsonElement(raw)
} catch (_: IllegalArgumentException) {
    null
}
