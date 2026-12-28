package com.hydrogen.ai.data

import android.database.sqlite.SQLiteDatabase
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ImportedChats
import com.hydrogen.ai.model.MessageRole
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Each backup here is written by hand in the layout the other app uses. None comes from a real person or from those apps. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppBackupsTest {
    @get:Rule val folder = TemporaryFolder()
    private val workspace by lazy { File(folder.root, "work") }
    private val now = 2_000_000_000_000L

    private fun read(bytes: ByteArray, existing: List<Conversation> = emptyList()) =
        AppBackups.read(bytes.inputStream(), workspace, existing, now).also { assertFalse("The private copy stayed", workspace.exists()) }

    private fun zip(vararg entries: Pair<String, Any>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content as? ByteArray ?: (content as String).toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun database(vararg statements: Pair<String, List<Any?>>): ByteArray {
        val file = File(folder.root, "fixture.db").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for ((sql, values) in statements) db.execSQL(sql, values.toTypedArray())
        }
        return file.readBytes()
    }

    private fun Conversation.said() = messages.map { it.role to it.content }
    private val user = MessageRole.USER
    private val assistant = MessageRole.ASSISTANT

    // ---- RikkaHub ----

    private val rikkaTable = "CREATE TABLE ConversationEntity (id TEXT PRIMARY KEY NOT NULL, assistant_id TEXT, title TEXT, " +
        "nodes TEXT, create_at INTEGER, update_at INTEGER, is_pinned INTEGER)" to emptyList<Any?>()
    private val nodeTable = "CREATE TABLE message_node (id TEXT NOT NULL PRIMARY KEY, conversation_id TEXT NOT NULL, " +
        "node_index INTEGER NOT NULL, messages TEXT NOT NULL, select_index INTEGER NOT NULL)" to emptyList<Any?>()
    private fun rikkaChat(nodes: String) = "INSERT INTO ConversationEntity VALUES (?,?,?,?,?,?,0)" to
        listOf<Any?>("chat", "helper", "Trip to Kyoto", nodes, 1_700_000_000_000, 1_700_000_900_000)
    private fun node(index: Int, messages: String, selected: Int = 0) = "INSERT INTO message_node VALUES (?,?,?,?,?)" to
        listOf<Any?>("n$index", "chat", index, messages, selected)

    @Test fun rikkaHubShowsTheChosenVersionAndSaysWhichFilesAreMissing() {
        val db = database(rikkaTable, nodeTable, rikkaChat("[]"),
            node(1, """[{"id":"b1","role":"assistant","parts":[{"type":"text","text":"First try"}]},
                {"id":"b2","role":"assistant","parts":[{"type":"reasoning","reasoning":"private"},{"type":"text","text":"Take the train."},
                {"type":"tool","toolName":"search","input":"private"}]}]""", 1),
            node(0, """[{"id":"a","role":"user","createdAt":"2023-11-14T10:00:00","parts":[{"type":"text","text":"How do I get there?"},
                {"type":"document","url":"file:///data/private/upload/x","fileName":"tickets.pdf","mime":"application/pdf"},
                {"type":"image","url":"file:///data/private/upload/y"}]}]"""),
            node(2, """[{"id":"c","role":"assistant","isContextCheckpoint":true,"parts":[{"type":"text","text":"private summary"}]}]"""))
        val result = read(zip("settings.json" to """{"providers":[{"apiKey":"private"}]}""", "rikka_hub.db" to db, "upload/x" to "private"))
        val chat = result.chats.single()
        assertEquals("Trip to Kyoto", chat.title)
        assertEquals(listOf(user to "How do I get there?", assistant to "Take the train."), chat.said())
        assertEquals(listOf("tickets.pdf", ""), chat.messages.first().missingFiles.map { it.displayName })
        assertTrue(chat.messages.first().missingFiles.all { it.localUri.isEmpty() })
        assertEquals(1_700_000_000_000, chat.createdAtEpochMs)
        assertEquals(1_700_000_900_000, chat.updatedAtEpochMs)
        assertEquals(listOf(2, 1), listOf(result.files, result.steps))
        assertEquals(ImportedChats.RIKKAHUB, result.app)
        assertFalse(chat.toString().contains("private"))
        assertEquals(1, read(zip("rikka_hub.db" to db), result.chats).duplicates)
    }

    @Test fun olderRikkaHubBackupsKeepTheWholeChatInOneColumn() {
        // Longer than one read of the database, with full class names for the kinds of part.
        val long = "长".repeat(150_000) + "end"
        val nodes = """[{"id":"n","selectIndex":0,"messages":[{"id":"a","role":"USER","parts":[{"type":"me.rerere.ai.ui.UIMessagePart.Text",
            "text":"$long"},{"type":"me.rerere.ai.ui.UIMessagePart.Image","url":"private"}]}]},
            {"id":"m","selectIndex":0,"messages":[{"id":"b","role":"assistant","parts":[{"type":"me.rerere.ai.ui.UIMessagePart.Text","text":"$long"}]}]}]"""
        val result = read(zip("rikka_hub.db" to database(rikkaTable, rikkaChat(nodes))))
        assertEquals(listOf(user to long, assistant to long), result.chats.single().said())
        assertEquals(1, result.files)
    }

    @Test fun messagesStillInTheDatabaseLogAreRead() {
        val file = File(folder.root, "live.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
            db.execSQL(rikkaTable.first)
            db.execSQL(rikkaChat("").first, rikkaChat("""[{"messages":[{"role":"user","parts":[{"type":"text","text":"Just now"}]}]}]""").second.toTypedArray())
            val log = File(file.path + "-wal")
            assertTrue("The fixture has no log to test with", log.length() > 0)
            val result = read(zip("rikka_hub.db" to file.readBytes(), "rikka_hub-wal" to log.readBytes()))
            assertEquals("Just now", result.chats.single().messages.single().content)
        }
    }

    // ---- Kelivo ----

    @Test fun kelivoShowsTheChosenVersionInPlaceOfTheFirst() {
        val db = database(
            "CREATE TABLE conversation_rows (id TEXT PRIMARY KEY, title TEXT, created_at INTEGER, updated_at INTEGER, version_selections_json TEXT)" to emptyList(),
            "CREATE TABLE message_rows (id TEXT PRIMARY KEY, conversation_id TEXT, role TEXT, timestamp INTEGER, group_id TEXT, version INTEGER, message_order INTEGER)" to emptyList(),
            "CREATE TABLE message_part_rows (part_id INTEGER PRIMARY KEY AUTOINCREMENT, conversation_id TEXT, revision_id TEXT, ordinal INTEGER, kind TEXT, payload TEXT)" to emptyList(),
            "INSERT INTO conversation_rows VALUES ('c','Recipes',1700000000000000,1700000900000000,'{\"g\":1}')" to emptyList(),
            "INSERT INTO message_rows VALUES ('q','c','user',1700000000000000,NULL,0,0),('r0','c','assistant',1700000001000000,'g',0,1)," +
                "('q2','c','user',1700000003000000,NULL,0,2),('r1','c','assistant',1700000002000000,'g',1,3),('r2','c','assistant',1700000002000000,'g',2,4)" to emptyList(),
            "INSERT INTO message_part_rows (conversation_id, revision_id, ordinal, kind, payload) VALUES " +
                "('c','q',1,'file','{\"uri\":\"/private/menu.txt\",\"name\":\"menu.txt\",\"mime\":\"text/plain\"}'),('c','q',0,'text','Soup?')," +
                "('c','r0',0,'text','Old answer'),('c','r1',0,'reasoning','private'),('c','r1',1,'tool_call','{\"name\":\"private\"}')," +
                "('c','r1',2,'text','Miso soup.'),('c','r2',0,'text','Newest answer'),('c','q2',0,'text','Thanks')" to emptyList()
        )
        val result = read(zip("manifest.json" to "{}", "settings.json" to "{}", "database/kelivo.db" to db))
        val chat = result.chats.single()
        assertEquals(listOf(user to "Soup?", assistant to "Miso soup.", user to "Thanks"), chat.said())
        assertEquals("menu.txt", chat.messages.first().missingFiles.single().displayName)
        assertEquals(1_700_000_000_000, chat.createdAtEpochMs)
        assertEquals(1_700_000_002_000, chat.messages[1].createdAtEpochMs)
        assertEquals(listOf(1, 1), listOf(result.files, result.steps))
    }

    @Test fun olderKelivoBackupsKeepFilesAsLinesOfText() {
        val chats = """{"version":1,"toolEvents":{"b":[{"name":"private"}]},"messages":[
            {"id":"b","role":"assistant","content":"Here:\n```\n[image:not a file]\n```","timestamp":"2023-11-14T10:00:05.000Z","conversationId":"c"},
            {"id":"a","role":"user","content":"Look\n[image:/private/p.png]\n[file:/private/a.txt|a.txt|text/plain]","timestamp":"2023-11-14T10:00:00.000Z","conversationId":"c"}],
            "conversations":[{"id":"c","title":"Old","createdAt":"2023-11-14T10:00:00.000Z","updatedAt":"2023-11-14T10:00:05.000Z","messageIds":["a","b"]}]}"""
        val result = read(zip("settings.json" to "{}", "chats.json" to chats))
        assertEquals(listOf(user to "Look", assistant to "Here:\n```\n[image:not a file]\n```"), result.chats.single().said())
        assertEquals(listOf("", "a.txt"), result.chats.single().messages.first().missingFiles.map { it.displayName })
        assertEquals(1_699_956_000_000, result.chats.single().createdAtEpochMs)
        assertEquals(listOf(2, 1), listOf(result.files, result.steps))
    }

    @Test fun anEncryptedKelivoBackupIsNamedNotGuessedAt() {
        val error = assertThrows(AppBackups.Encrypted::class.java) { read("KELIVENC\u0001rest".toByteArray()) }
        assertEquals("Kelivo", error.app)
    }

    // ---- Chatbox ----

    private val session = """{"id":"s","name":"Garden","messages":[
        {"id":"0","role":"system","contentParts":[{"type":"text","text":"private prompt"}]},
        {"id":"1","role":"user","timestamp":1700000000000,"contentParts":[{"type":"text","text":"When to plant?"},{"type":"image","storageKey":"picture:x"}],
         "files":[{"id":"f","name":"soil.csv","fileType":"text/csv","storageKey":"private"}]},
        {"id":"2","role":"assistant","contentParts":[{"type":"reasoning","text":"private"},{"type":"tool-call","toolName":"private"},{"type":"text","text":"In spring."}]},
        {"id":"3","role":"assistant","isSummary":true,"contentParts":[{"type":"text","text":"private summary"}]}],
        "threads":[{"id":"t","name":"Roses","createdAt":1690000000000,"messages":[{"id":"9","role":"user","content":"Older thread"}]}]}"""

    private fun checkGarden(result: ChatHistoryFile.Preview) {
        assertEquals(listOf("Garden", "Roses"), result.chats.map { it.title })
        assertEquals(listOf(user to "When to plant?", assistant to "In spring."), result.chats[0].said())
        assertEquals(listOf(user to "Older thread"), result.chats[1].said())
        assertEquals(listOf("", "soil.csv"), result.chats[0].messages[0].missingFiles.map { it.displayName })
        assertEquals(listOf(2, 1, 0), listOf(result.files, result.steps, result.skipped))
        assertEquals(ImportedChats.CHATBOX, result.app)
        assertFalse(result.chats.toString().contains("private"))
    }

    @Test fun chatboxJsonHasEachThreadAsItsOwnChatAndSkipsPictures() {
        val picture = "A".repeat(3_000_000)
        checkGarden(read("""{"picture:x":"data:image/png;base64,$picture","settings":{"apiKey":"private"},"configVersion":15,
            "chat-sessions-list":[{"id":"s","name":"Garden"}],"session:s":$session}""".toByteArray()))
        // The form before that kept whole sessions in one list.
        checkGarden(read("""{"chat-sessions":[$session],"session:s":$session}""".toByteArray()))
    }

    @Test fun chatboxArchivesOfBothKindsGiveTheSameChats() {
        checkGarden(read(zip("manifest.json" to """{"format":"chatbox-backup","formatVersion":2}""", "sessions/s/session.json" to session)))
        fun row(id: String, next: String?, message: String, thread: String = "main", kind: String = "message") =
            """{"type":"message","message":{"sessionId":"s","threadId":"$thread","messageId":"$id","activeChildId":${next?.let { "\"$it\"" }},"kind":"$kind","message":$message}}"""
        val rows = listOf(
            """{"type":"session","session":{"id":"s","name":"Garden","activeThreadId":"main"}}""",
            """{"type":"thread","thread":{"threadId":"main","name":null,"createdAt":1700000000000,"rootMessageId":"1"}}""",
            """{"type":"thread","thread":{"threadId":"t","name":"Roses","createdAt":1690000000000,"rootMessageId":"9"}}""",
            row("2", "3", """{"id":"2","role":"assistant","contentParts":[{"type":"tool-call"},{"type":"text","text":"In spring."}]}"""),
            row("2b", null, """{"id":"2b","role":"assistant","contentParts":[{"type":"text","text":"private other branch"}]}"""),
            row("3", null, """{"id":"3","role":"assistant","contentParts":[{"type":"text","text":"private summary"}]}""", kind = "summary"),
            row("1", "2", """{"id":"1","role":"user","contentParts":[{"type":"text","text":"When to plant?"},{"type":"image"}],"files":[{"name":"soil.csv"}]}"""),
            row("9", null, """{"id":"9","role":"user","content":"Older thread"}""", thread = "t")
        )
        checkGarden(read(zip("manifest.json" to """{"format":"chatbox-backup","formatVersion":3,"layout":"rows"}""",
            "settings.json" to "private", "sessions/s.jsonl" to rows.joinToString("\n"), "complete.json" to "{}")))
        assertThrows(AppBackups.Unsupported::class.java) { read(zip("manifest.json" to """{"format":"chatbox-backup","formatVersion":4}""")) }
    }

    // ---- Cherry Studio ----

    @Test fun cherryStudioJoinsNamesMessagesAndTextFromThreePlaces() {
        val assistants = """{"defaultAssistant":{"topics":[]},"assistants":[{"id":"x","prompt":"private","topics":[
            {"id":"t","name":"Rust","createdAt":"2023-11-14T10:00:00.000Z","updatedAt":"2023-11-14T11:00:00.000Z"}]}]}"""
        val state = """{"llm":"{\"apiKey\":\"private\"}","assistants":${JsonPrimitive(assistants)}}"""
        val data = """{"time":1,"version":5,"localStorage":{"persist:cherry-studio":${JsonPrimitive(state)},"other":"private"},"indexedDB":{
            "files":[{"id":"f"}],"topics":[{"id":"t","messages":[
              {"id":"q","role":"user","createdAt":"2023-11-14T10:00:00.000Z","blocks":["1","2"]},
              {"id":"r1","role":"assistant","askId":"q","blocks":["3"]},
              {"id":"r2","role":"assistant","askId":"q","foldSelected":true,"blocks":["4","5","6","7"]},
              {"id":"cut","role":"user","type":"clear","blocks":[]}]},{"id":"empty","messages":[]}],
            "message_blocks":[{"id":"1","type":"main_text","content":"What is a borrow?"},{"id":"2","type":"file","file":{"origin_name":"main.rs"}},
              {"id":"3","type":"main_text","content":"private other model"},{"id":"4","type":"thinking","content":"private"},
              {"id":"5","type":"tool","content":{"secret":"private"}},{"id":"6","type":"main_text","content":"A reference."},
              {"id":"7","type":"code","language":"rust","content":"let r = &x;"}],"settings":[{"id":"private"}]}}"""
        for (bytes in listOf(zip("data.json" to data, "Data/Files/f.rs" to "private"), data.toByteArray())) {
            val result = read(bytes)
            assertEquals("Rust", result.chats.single().title)
            assertEquals(listOf(user to "What is a borrow?", assistant to "A reference.\n\n```rust\nlet r = &x;\n```"), result.chats.single().said())
            assertEquals("main.rs", result.chats.single().messages.first().missingFiles.single().displayName)
            assertEquals(listOf(1, 1, 1), listOf(result.files, result.steps, result.skipped))
            assertEquals(ImportedChats.CHERRY, result.app)
            assertFalse(result.chats.toString().contains("private"))
        }
    }

    @Test fun cherryStudioTwoFollowsTheOpenBranchAndLeavesOutDeletedChats() {
        val db = database(
            "CREATE TABLE topic (id TEXT PRIMARY KEY, name TEXT, active_node_id TEXT, created_at INTEGER, updated_at INTEGER, deleted_at INTEGER)" to emptyList(),
            "CREATE TABLE message (id TEXT PRIMARY KEY, parent_id TEXT, topic_id TEXT, role TEXT, data TEXT, created_at INTEGER, deleted_at INTEGER)" to emptyList(),
            "INSERT INTO topic VALUES ('t','Maps','b1',1700000000000,1700000900000,NULL),('gone','private','z',1,1,5)" to emptyList(),
            "INSERT INTO message VALUES ('root',NULL,'t','root','{}',1,NULL)" to emptyList(),
            "INSERT INTO message VALUES ('a','root','t','user',?,1700000000000,NULL)" to
                listOf<Any?>("""{"parts":[{"type":"text","text":"Which way?"},{"type":"file","filename":"map.png","mediaType":"image/png","url":"private"}]}"""),
            "INSERT INTO message VALUES ('b1','a','t','assistant',?,1700000001000,NULL)" to
                listOf<Any?>("""{"parts":[{"type":"reasoning","text":"private"},{"type":"tool-search","output":"private"},{"type":"text","text":"North."}]}"""),
            "INSERT INTO message VALUES ('b2','a','t','assistant',?,1700000002000,NULL)" to listOf<Any?>("""{"parts":[{"type":"text","text":"private branch"}]}""")
        )
        val result = read(zip("metadata.json" to """{"appName":"Cherry Studio","version":7}""", "Data/cherrystudio.sqlite" to db))
        assertEquals(listOf(user to "Which way?", assistant to "North."), result.chats.single().said())
        assertEquals("map.png", result.chats.single().messages.first().missingFiles.single().displayName)
        assertEquals(listOf(1, 1, 0), listOf(result.files, result.steps, result.skipped))
        // The kind between the two holds a browser's own database files.
        val error = assertThrows(AppBackups.Unsupported::class.java) {
            read(zip("metadata.json" to """{"appName":"Cherry Studio","version":6}""", "IndexedDB/file__0/1.ldb" to "x"))
        }
        assertEquals("Cherry Studio", error.app)
    }

    // ---- Any archive ----

    @Test fun aZippedChatGptExportNeedsNoUnzipping() {
        fun chat(id: String) = """[{"conversation_id":"$id","title":"Notes $id","current_node":"a","mapping":{"a":{"parent":null,"message":{
            "author":{"role":"user"},"content":{"content_type":"text","parts":["Hello $id"]}}}}}]"""
        val result = read(zip("chat.html" to "x", "conversations-001.json" to chat("2"), "conversations-000.json" to chat("1")))
        assertEquals(listOf("Notes 1", "Notes 2"), result.chats.map { it.title })
    }

    @Test fun otherArchivesDamagedDatabasesAndViewsAreRefused() {
        assertThrows(IllegalArgumentException::class.java) { read(zip("photo.jpg" to "x")) }
        assertThrows(Exception::class.java) { read(zip("rikka_hub.db" to "not a database, only some text that is long enough")) }
        assertThrows(Exception::class.java) { read(zip("rikka_hub.db" to database(rikkaTable)).copyOf(200)) }
        val view = database("CREATE VIEW ConversationEntity AS SELECT 'x' AS id, 'x' AS title, '[]' AS nodes, 1 AS create_at, 1 AS update_at" to emptyList())
        assertThrows(AppBackups.Unsupported::class.java) { read(zip("rikka_hub.db" to view)) }
    }

    @Test fun cancellingDeletesTheCopy() {
        var calls = 0
        assertThrows(CancellationException::class.java) {
            AppBackups.read(zip("rikka_hub.db" to database(rikkaTable, rikkaChat("[]"))).inputStream(), workspace, emptyList(), now) {
                if (++calls > 3) throw CancellationException()
            }
        }
        assertFalse(workspace.exists())
    }

    @Test fun keysAndAddressesInImportedTextAreHidden() {
        val key = "sk-" + "a1B2".repeat(12)
        val result = read("""{"session:s":{"id":"s","name":"cut \ud83d","messages":[{"id":"1","role":"user","content":"Use $key or me@example.com"}]}}""".toByteArray())
        val text = result.chats.single().messages.single().content
        assertFalse(text, key in text || "me@example.com" in text)
    }
}
