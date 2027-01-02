package com.hydrogen.ai.data

import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.ConversationListTools
import com.hydrogen.ai.model.ImportedChats
import com.hydrogen.ai.model.MessageRole
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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

/** Written by hand in the layout of the export. Nothing here comes from a real person. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClaudeExportTest {
    @get:Rule val folder = TemporaryFolder()
    private val now = 2_000_000_000_000L
    private val user = MessageRole.USER
    private val assistant = MessageRole.ASSISTANT

    private fun message(key: String, sender: String, text: String, extra: String = "", content: String? = null) =
        """{"uuid":"$key","text":${Json.encodeToString(text)},"content":${content ?: """[{"type":"text","text":${Json.encodeToString(text)},"citations":[]}]"""},
            "sender":"$sender","created_at":"2025-03-01T10:00:00.123456Z","updated_at":"2025-03-01T10:00:00.123456Z","attachments":[],"files":[]$extra}"""

    private fun chat(id: String, name: String, vararg messages: String, updated: String = "2025-03-02T10:00:00.5Z", extra: String = "") =
        """{"uuid":"$id","name":"$name","summary":"private","created_at":"2025-03-01T09:00:00Z","updated_at":"$updated",
            "account":{"uuid":"private"}$extra,"chat_messages":[${messages.joinToString(",")}]}"""

    private fun read(raw: String, existing: List<Conversation> = emptyList()) = ChatHistoryFile.read(raw.byteInputStream(), existing, now)
    private fun Conversation.said() = messages.map { it.role to it.content }

    @Test fun shownTextComesAcrossAndThinkingToolsAndFilesStay() {
        val reply = """[{"type":"thinking","thinking":"private","summaries":[{"summary":"private"}]},{"type":"text","text":"Let me look."},
            {"type":"tool_use","name":"search","input":{"query":"private"}},
            {"type":"tool_result","name":"search","content":[{"type":"text","text":"private${"x".repeat(300_000)}"}]},
            {"type":"text","text":"Plant them in **autumn**."}]"""
        val export = "[" + chat("garden", "Tulip bulbs",
            message("a", "human", "When do I plant tulips?").replace("\"attachments\":[]",
                """"attachments":[{"file_name":"beds.txt","file_type":"txt","file_size":9,"extracted_content":"private"}]""")
                .replace("\"files\":[]", """"files":[{"file_name":"plan.png"}]"""),
            message("b", "assistant", "private flat text", content = reply)) + "]"
        val result = read(export)
        val chat = result.chats.single()
        assertEquals("Tulip bulbs", chat.title)
        assertEquals(listOf(user to "When do I plant tulips?", assistant to "Let me look.\n\nPlant them in **autumn**."), chat.said())
        assertEquals(listOf("beds.txt", "plan.png"), chat.messages.first().missingFiles.map { it.displayName })
        assertEquals(listOf(2, 1), listOf(result.files, result.steps))
        assertEquals(ImportedChats.CLAUDE, result.app)
        assertEquals(ImportedChats.CLAUDE, chat.modelId)
        assertEquals(1_740_819_600_000, chat.createdAtEpochMs)
        assertEquals(1_740_909_600_500, chat.updatedAtEpochMs)
        assertEquals(1_740_823_200_123, chat.messages.first().createdAtEpochMs)
        assertFalse(Json.encodeToString(chat).contains("private"))
        assertEquals(1, read(export, listOf(chat.copy(title = "Mine"))).duplicates)
        // The PC gives the same chat the same key, see test/history-import.test.ts in Pagoda Desktop.
        assertEquals("7ec9f266", chat.id.take(8))
    }

    @Test fun anEditedQuestionKeepsOneVersionAndOldExportsKeepTheirOrder() {
        val root = ""","parent_message_uuid":"00000000-0000-4000-8000-000000000000""""
        val messages = arrayOf(message("a", "human", "First wording", root), message("b", "assistant", "First answer", ""","parent_message_uuid":"a""""),
            message("c", "human", "Second wording", root), message("d", "assistant", "Second answer", ""","parent_message_uuid":"c""""))
        assertEquals(listOf(user to "Second wording", assistant to "Second answer"), read("[${chat("x", "Edited", *messages)}]").chats.single().said())
        assertEquals(listOf(user to "First wording", assistant to "First answer"),
            read("[${chat("x", "Edited", *messages, extra = ""","current_leaf_message_uuid":"b"""")}]").chats.single().said())
        val old = chat("y", "", message("a", "human", "\n Which soil?\nMore", content = "[]"), message("b", "assistant", "Loose soil.", content = "null"))
        val chat = read("[$old]").chats.single()
        assertEquals(listOf(user to "Which soil?\nMore", assistant to "Loose soil."), chat.said())
        assertEquals("A chat without a name takes the first words", "Which soil?", chat.title)
    }

    @Test fun twoFirstMessagesWithoutAParentAreVersions() {
        val messages = arrayOf(message("a", "human", "First wording"), message("b", "assistant", "First answer", ",\"parent_message_uuid\":\"a\""),
            message("c", "human", "Second wording"), message("d", "assistant", "Second answer", ",\"parent_message_uuid\":\"c\""))
        assertEquals(listOf(user to "Second wording", assistant to "Second answer"), read("[${chat("x", "Edited", *messages)}]").chats.single().said())
    }

    @Test fun oneChatThatIsTooLongDoesNotStopTheOthers() {
        val long = "a".repeat(256_001)
        val root = ",\"parent_message_uuid\":\"00000000-0000-4000-8000-000000000000\""
        val result = read(listOf(
            chat("long", "Long message", message("a", "human", long)),
            chat("sum", "Long chat", *Array(9) { message("m$it", "human", "b".repeat(250_000)) }),
            chat("count", "Many messages", *Array(10_001) { message("m$it", "human", "Hi") }),
            chat("edited", "Edited", message("a", "human", long, root), message("b", "human", "Short", root)),
            chat("good", "Good", message("a", "human", "Hi"))
        ).joinToString(",", "[", "]"))
        assertEquals(listOf("Edited", "Good"), result.chats.map { it.title })
        assertEquals(3, result.older)
        assertEquals(0, result.skipped)
    }

    @Test fun emptyChatsAndLoopsAreSkippedAndDamageFailsTheFile() {
        val loop = chat("l", "Loop", message("a", "human", "1", ""","parent_message_uuid":"b""""),
            message("b", "assistant", "2", ""","parent_message_uuid":"a""""), message("c", "assistant", "3", ""","parent_message_uuid":"a""""))
        val good = chat("g", "Good", message("a", "human", "Hi"))
        val result = read("[${chat("e", "Empty")},$loop,$good]")
        assertEquals(2, result.skipped)
        assertEquals(listOf("Good"), result.chats.map { it.title })
        assertThrows(ChatHistoryFile.CutShort::class.java) { read("[$good") }
    }

    @Test fun theDownloadedZipIsReadAndSaysWhatStays() {
        val bytes = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                for ((name, text) in listOf("users.json" to "[{\"email_address\":\"private\"}]", "projects.json" to "[]", "conversations.json" to
                    "[${chat("g", "Good", message("a", "human", "Hi").replace("\"files\":[]", "\"files\":[{\"file_name\":\"plan.png\"}]"))}]")) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
                }
            }
        }.toByteArray()
        val result = AppBackups.read(bytes.inputStream(), File(folder.root, "work"), emptyList(), now)
        assertEquals("Good", result.chats.single().title)
        assertEquals(ImportedChats.CLAUDE, result.app)
        assertEquals(1, result.files)
    }

    @Test fun anExportThatDoesNotFitKeepsTheNewestChatsAndSearchFindsThem() {
        val filler = "words ".repeat(33_333)
        // The oldest comes first here, so order in the file can't stand in for age.
        val chats = (1..60).map { day ->
            chat("chat$day", "Day $day", message("a", "human", "$filler note$day end"),
                updated = "2025-${if (day > 30) "05" else "04"}-${((day - 1) % 30 + 1).toString().padStart(2, '0')}T00:00:00Z")
        }
        val result = read(chats.joinToString(",", "[", "]"))
        assertEquals(60, result.chats.size + result.older)
        assertEquals(49, result.chats.size)
        assertEquals((12..60).map { "Day $it" }, result.chats.map { it.title })
        assertTrue(result.chats.sumOf { chat -> chat.messages.sumOf { it.content.length } } <= 10_000_000)
        assertEquals(listOf("Day 47"), ConversationListTools.searchLibrary(result.chats, emptyList(), "NOTE47").chats.map { it.title })
    }
}
