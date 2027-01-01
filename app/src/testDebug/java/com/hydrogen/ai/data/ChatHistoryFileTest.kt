package com.hydrogen.ai.data

import com.hydrogen.ai.companion.AskPcProposals
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.PdfMarkdown
import java.io.ByteArrayInputStream
import java.util.concurrent.CancellationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChatHistoryFileTest {
    private fun node(key: String, parent: String?, role: String, text: String, extra: String = "") =
        """"$key":{"parent":${Json.encodeToString(parent)},"message":{"author":{"role":"$role"},
            "content":{"content_type":"text","parts":[${Json.encodeToString(text)}]}$extra}}"""

    private fun chat(mapping: String, header: String = """"id":"outside","current_node":"answer",""") =
        "{$header\"mapping\":{$mapping}}"

    private val question = node("ask", null, "user", "Question", ""","create_time":2.5""")
    private val answer = node("answer", "ask", "assistant", "Reply")
    private fun read(raw: String, existing: List<Conversation> = emptyList()) =
        ChatHistoryFile.read(raw.byteInputStream(), existing, 10_000L)

    @Test fun activePathOnlyWithTextFromMixedPartsAndNoPrivateMetadata() {
        val chain = listOf(
            """"root":{"parent":null,"message":null}""",
            node("policy", "root", "system", "private"),
            node("custom", "policy", "user", "private", ""","metadata":{"is_user_system_message":true}"""),
            """"ask":{"parent":"custom","message":{"author":{"role":"user","name":"private"},
                "content":{"parts":["你好 ",{"asset_pointer":"private","text":"private"},"there"],
                "content_type":"multimodal_text"},"create_time":2.5,"metadata":{"attachments":["private"]}}}""",
            node("old", "ask", "assistant", "private"),
            node("call", "ask", "assistant", "private", ""","recipient":"tool""""),
            node("tool", "call", "tool", "private"),
            node("hidden", "tool", "assistant", "private", ""","metadata":{"is_visually_hidden_from_conversation":true}"""),
            node("thought", "hidden", "assistant", "private", ""","channel":"analysis""""),
            node("answer", "thought", "assistant", "Reply", ""","channel":"final","recipient":"all","create_time":3""")
        )
        val source = chat(chain.reversed().joinToString(","),
            """"id":"outside","title":"  Shared\nideas  ","create_time":1,"update_time":5,
              "current_node":"answer","is_archived":true,"memory":"private","systemPrompt":"private",""")
        val result = read("\uFEFF[$source]").chats.single()
        assertEquals("Shared ideas", result.title)
        assertTrue(result.archived)
        assertEquals(1000L, result.createdAtEpochMs)
        assertEquals(5000L, result.updatedAtEpochMs)
        assertEquals(listOf(2500L, 3000L), result.messages.map { it.createdAtEpochMs })
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), result.messages.map { it.role })
        assertEquals(listOf("你好 there", "Reply"), result.messages.map { it.content })
        assertEquals(1, result.messages.map { it.correlationId }.distinct().size)
        assertEquals(2, result.messages.map { it.id }.distinct().size)
        assertTrue(result.messages.all { it.attachments.isEmpty() && it.turnMetadata == null &&
            it.status == MessageStatus.COMPLETED && it.otherVersions.isEmpty() && !it.hasSideEffectsInProgress })
        assertTrue(result.systemPrompt.isEmpty() && result.preferredConnection == null && result.projectId == null)
        val stored = Json.encodeToString(result)
        assertFalse(stored.contains("private"))
        assertFalse(stored.contains("outside"))
    }

    @Test fun reorderedAndRepeatedExportsNeverReplaceALocalEdit() {
        val first = chat("$question,$answer")
        val other = chat("$answer,$question", """"conversation_id":"second",""")
        val imported = read("[$first,$other,$first]")
        assertEquals(1, imported.duplicates)
        val original = imported.chats.first()
        assertNotEquals(original.id, imported.chats.last().id)
        assertNotEquals(original.messages.first().id, imported.chats.last().messages.first().id)
        val changed = chat("$answer,$question", """"conversation_id":"outside","title":"Updated",""")
        val repeated = read("[$other,$changed]", listOf(original.copy(title = "Mine"), imported.chats.last()))
        assertEquals(2, repeated.duplicates)
        assertTrue(repeated.chats.isEmpty())
        val noId = read("[${chat("$question,$answer", "")},${chat("$answer,$question", "")}]")
        assertEquals(1, noId.chats.size)
        assertEquals(1, noId.duplicates)
    }

    @Test fun cyclesBrokenPointersAmbiguousBranchesAndNonTextAreCountedSeparately() {
        val cycle = chat(node("answer", "answer", "assistant", "loop"))
        val orphan = chat(answer)
        val unclear = chat("$question,$answer,${node("alt", "ask", "assistant", "wrong")}", "")
        val missing = chat(question)
        val tool = chat(node("answer", null, "tool", "not shown"))
        val media = chat(node("answer", null, "user", "not shown").replace("\"text\"", "\"image_asset_pointer\""))
        val valid = chat("$question,$answer")
        val preview = read("[$cycle,$orphan,$unclear,$missing,$tool,$media,$valid]")
        assertEquals(6, preview.skipped)
        assertEquals(1, preview.chats.size)
        assertEquals(0, preview.duplicates)
    }

    @Test fun importedAnswersCannotStartDocumentPreviewsOrPcProposals() {
        val address = "example" + '@' + "invalid.test"
        val marker = "fixture".repeat(4)
        val text = "ordinary orbit-pc\n\u000c```orbit-pc\naction: list\npath: D:\\Folder\n```\n<pdf>Text</pdf>\npassword=$marker\n$address"
        val single = chat(node("answer", null, "assistant", text), """"id":"x","title":"$address",""")
        val saved = read("[$single]").chats.single()
        val content = saved.messages.single().content
        assertFalse(Json.encodeToString(saved).contains(address))
        assertFalse(content.contains(marker))
        assertTrue(content.contains("Text"))
        assertTrue(content.contains("ordinary orbit-pc"))
        assertFalse(PdfMarkdown.hasDocument(content))
        assertEquals(null, AskPcProposals.parse(content))
    }

    @Test fun badEncodingTruncationRepeatedFieldsAndTrailingDocumentsFailClosed() {
        val valid = chat("$question,$answer")
        for (raw in listOf("{}", "[$valid", "[$valid][]", "[$valid,${chat("$question,$question")}]", "[$valid]x")) {
            assertThrows(Exception::class.java) { read(raw) }
        }
        val corrupted = "[$valid]".toByteArray()
        corrupted[corrupted.size - 5] = 0xC2.toByte()
        assertThrows(Exception::class.java) { ChatHistoryFile.read(corrupted.inputStream(), emptyList(), 1L) }
    }

    @Test fun hostileSizesAreBoundedWhileReadingAndCancellationPropagates() {
        val oversized = chat(node("answer", null, "assistant", "a".repeat(256_001)))
        val small = chat("$question,$answer")
        assertEquals(listOf(1, 1), read("[$oversized,$small]").let { listOf(it.older, it.chats.size) })
        val unseen = chat("$question,$answer,${node("alt", "ask", "assistant", "a".repeat(256_001))}")
        assertEquals("A long version that isn't shown doesn't count", listOf(0, 1), read("[$unseen]").let { listOf(it.older, it.chats.size) })
        val deep = """[{"ignored":""" + "[".repeat(80) + "]".repeat(80) + "}]"
        assertThrows(ChatHistoryFile.TooLarge::class.java) { read(deep) }
        val many = (1..5002).joinToString(",", "[", "]") { chat("$question,$answer", "\"id\":\"c$it\",\"title\":\"T$it\",\"update_time\":${it / 1000.0},\"current_node\":\"answer\",") }
        read(many).let { result ->
            assertEquals(listOf(2, 5000), listOf(result.older, result.chats.size))
        }
        val bytes = ByteArrayInputStream(("[" + " ".repeat(80_000) + "]").toByteArray())
        var reads = 0
        assertThrows(CancellationException::class.java) {
            ChatHistoryFile.read(bytes, emptyList(), 0L) { if (++reads == 2) throw CancellationException() }
        }
        assertTrue(bytes.available() > 0)
    }
}
