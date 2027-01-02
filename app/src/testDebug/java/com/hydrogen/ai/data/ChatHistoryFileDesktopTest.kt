package com.hydrogen.ai.data

import com.hydrogen.ai.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A chat exported from Pagoda Desktop as JSON comes in as one text-only chat, with the same filters as ChatGPT's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatHistoryFileDesktopTest {
    private val now = 1_800_000_000_000L
    private fun read(json: String, existing: List<com.hydrogen.ai.model.Conversation> = emptyList()) =
        ChatHistoryFile.read(json.byteInputStream(), existing, now)

    private val export = """
        {"format":"orbit-chat-export","version":1,"title":"Kitchen shelf plan","updated":1765000000000,
         "messages":[{"role":"user","text":"How deep should a spice shelf be? Mail me at a@b.co"},
                     {"role":"assistant","text":"About 10 cm fits most jars in one row.",
                      "attachments":[{"name":"plan.png","kind":"image","size":10,"mime":"image/png"}]},
                     {"role":"tool","text":"ignored"}],
         "note":"Attachment bytes are not included."}
    """.trimIndent()

    @Test fun readsOneChatWithItsTextOnly() {
        val preview = read(export)
        assertEquals(1, preview.chats.size)
        val chat = preview.chats.single()
        assertEquals("Kitchen shelf plan", chat.title)
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), chat.messages.map { it.role })
        assertEquals("About 10 cm fits most jars in one row.", chat.messages[1].content)
        assertTrue("addresses are hidden like any import", "a@b.co" !in chat.messages[0].content)
        assertEquals(1_765_000_000_000L, chat.updatedAtEpochMs)
    }

    /** #165: the desktop exports its last update, not when the chat started. */
    @Test fun aKnownLastUpdateIsLastActivityAndTheStartStaysUnknown() {
        val chat = read(export).chats.single()
        assertEquals(0L, chat.createdAtEpochMs)
        assertEquals(1_765_000_000_000L, chat.updatedAtEpochMs)
        val lines = com.hydrogen.ai.model.ChatTimes.lines(chat, now, java.time.ZoneOffset.UTC)
        assertTrue(lines.toString(), lines.single().startsWith("Last continued "))
        val shared = read(code(backup)).chats.single()
        assertEquals(0L, shared.createdAtEpochMs)
        assertEquals(1_765_000_000_000L, shared.updatedAtEpochMs)
    }

    @Test fun aMissingTimeIsNeverRecordedAsTheStart() {
        val chat = read(export.replace("\"updated\":1765000000000,", "")).chats.single()
        assertEquals(0L, chat.createdAtEpochMs)
        assertTrue(com.hydrogen.ai.model.ChatTimes.lines(chat, now, java.time.ZoneOffset.UTC).none { it.startsWith("Started") })
    }

    @Test fun theSameFileTwiceIsADuplicate() {
        val first = read(export).chats
        val again = read(export, first)
        assertEquals(0, again.chats.size)
        assertEquals(1, again.duplicates)
    }

    @Test fun anEmptyChatIsSkippedAndAnotherFormatIsRefused() {
        assertEquals(1, read("""{"format":"orbit-chat-export","version":1,"title":"x","messages":[]}""").skipped)
        assertThrows(Exception::class.java) { read("""{"format":"something-else","version":1,"messages":[]}""") }
        assertThrows(Exception::class.java) { read("""{"format":"orbit-chat-export","version":2,"messages":[]}""") }
        // Cut anywhere inside the document, it reads as cut short rather than as the wrong kind of file.
        for (end in listOf(export.length / 3, export.length / 2, export.length - 2)) {
            assertThrows(ChatHistoryFile.CutShort::class.java) { read(export.take(end)) }
        }
        assertThrows(Exception::class.java) { read("<html>Download failed</html>") }
        assertTrue(runCatching { read("<html>Download failed</html>") }.exceptionOrNull() !is ChatHistoryFile.CutShort)
    }

    /** Built the way Pagoda Desktop's Copy share code builds it. */
    private fun code(json: String) = ChatHistoryFile.CODE_PREFIX +
        java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())

    private val backup = """
        {"format":"hydrogen-chat-backup","version":1,"conversations":[{"id":"c1","title":"Trip budget","updatedAtEpochMs":1765000000000,
         "messages":[{"role":"user","content":"Plan a weekend in Lyon","status":"DONE"},
                     {"role":"assistant","content":"Here is a two-day plan.\n\n[file: map.png]","status":"DONE"},
                     {"role":"assistant","content":"The service is busy.","status":"FAILED"}]}]}
    """.trimIndent()

    @Test fun aShareCodeReadsLikeTheFileAndLeavesFailedRepliesOut() {
        val chat = read("  " + code(backup) + "\n").chats.single()
        assertEquals("Trip budget", chat.title)
        assertEquals(listOf("Plan a weekend in Lyon", "Here is a two-day plan.\n\n[file: map.png]"), chat.messages.map { it.content })
        assertEquals(1, read(code(backup), listOf(chat)).duplicates)
    }

    @Test fun aDamagedOrNewerCodeSaysSo() {
        val whole = code(backup)
        assertThrows(ChatHistoryFile.DamagedCode::class.java) { read(whole.take(whole.length / 2)) }
        assertThrows(ChatHistoryFile.DamagedCode::class.java) { read(whole + "*") }
        assertThrows(ChatHistoryFile.DamagedCode::class.java) { read(ChatHistoryFile.CODE_PREFIX) }
        assertThrows(ChatHistoryFile.NewerCode::class.java) { read("orbit-chat:v2:abc") }
        assertThrows(ChatHistoryFile.NewerCode::class.java) { read(code(backup.replace("\"version\":1", "\"version\":2"))) }
    }

    @Test fun cancellingWhileReadingACodeStaysACancellation() {
        assertThrows(kotlin.coroutines.cancellation.CancellationException::class.java) {
            ChatHistoryFile.read(code(backup).byteInputStream(), emptyList(), 1_766_000_000_000L) {
                throw kotlin.coroutines.cancellation.CancellationException()
            }
        }
    }
}
