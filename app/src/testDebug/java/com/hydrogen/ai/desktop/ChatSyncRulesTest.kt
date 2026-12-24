package com.hydrogen.ai.desktop

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.GeminiTurnMetadata
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.MessageVersions
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val REV = "0123456789abcdef0123456789abcdef"
internal fun said(id: String, text: String, role: MessageRole = if (id.startsWith("u")) MessageRole.USER else MessageRole.ASSISTANT,
    status: MessageStatus = MessageStatus.COMPLETED) = ChatMessage(id, id, role, text, 1L, status = status)
internal fun chatOf(vararg messages: ChatMessage) = Conversation("chat", "Garden plan", 1L, 1L, messages = messages.toList())

class ChatSyncRulesTest {
    private val example = Json.parseToJsonElement(requireNotNull(javaClass.getResourceAsStream("/desktop/chat-sync-v1.json"))
        .use { it.readBytes().decodeToString() }).jsonObject
    private val photo = AttachmentManifestItem("f", "bed.png", "image/png", 3L, "file:/bed.png")
    private fun theirs(vararg messages: ChatMessage, title: String = "Garden plan") = SyncedView("chat", title, REV,
        messages.map { SyncedMessage(it.id, it.role, it.content) })
    private fun shown(chat: Conversation) = chat.messages.map { it.id }

    /** The PC's tests read the same file, so both apps agree on the exact messages. */
    @Test fun matchesTheExampleBothAppsAreTestedWith() {
        val offered = example.getValue("list").syncedChats().single()
        val view = example.getValue("chat").syncedView(offered.id)
        assertEquals(offered.revision, view.revision)
        val here = ChatSyncRules.merge(Conversation(offered.id, view.title, 1L, 1L), view, 7L)
        assertEquals(listOf(MessageStatus.COMPLETED, MessageStatus.COMPLETED, MessageStatus.COMPLETED, MessageStatus.CANCELLED), here.messages.map { it.status })
        assertEquals(listOf("u1", "u1", "u2", "u2"), here.messages.map { it.correlationId })
        assertTrue(ChatSyncRules.matches(here, view))

        val put = example.getValue("put").jsonObject
        val next = here.copy(title = put.string("title"), messages = here.messages +
            ChatMessage("p-3", "p-3", MessageRole.USER, "那豌豆呢？", 8L) +
            ChatMessage("p-4", "p-3", MessageRole.ASSISTANT, "Two weeks earlier.", 9L, modelId = "claude-sonnet"))
        assertEquals(put.getValue("messages"), ChatSyncRules.wire(next))
        assertEquals(put.string("title"), ChatSyncRules.title(next))
        assertFalse(example.getValue("saved").syncReceipt().conflict)
        val after = example.getValue("after").syncedView(offered.id)
        assertTrue(ChatSyncRules.matches(next, after))
        assertSame(next, ChatSyncRules.merge(next, after, 10L))
    }

    @Test fun onlyFinishedWordsAndFileNamesTravel() {
        val chat = chatOf(
            said("s", "Be brief", MessageRole.SYSTEM), said("u1", "Look").copy(attachments = listOf(photo)),
            said("a1", "Nice bed.").copy(turnMetadata = GeminiTurnMetadata(thinkingSummary = "private thoughts")), said("c", "Other model").copy(comparison = true),
            said("u2", "Again"), said("a2", "Stil", status = MessageStatus.STREAMING)
        ).copy(systemPrompt = "Secret instructions")
        val sent = ChatSyncRules.wire(chat).toString()
        assertEquals(listOf("u1", "a1", "u2"), ChatSyncRules.view(chat).map { it.id })
        assertTrue(sent.contains("""Look\n\n[file: bed.png]"""))
        for (hidden in listOf("Be brief", "private thoughts", "Other model", "Stil", "Secret", "file:/")) assertFalse(hidden, sent.contains(hidden))
    }

    @Test fun addsWhatThePcAdded() {
        val chat = chatOf(said("u1", "Beans?"))
        val merged = ChatSyncRules.merge(chat, theirs(said("u1", "Beans?"), said("a1", "In May."), title = "Beans"), 5L)
        assertEquals(listOf("u1", "a1"), shown(merged))
        assertEquals("Beans", merged.title)
        assertEquals("Garden plan", ChatSyncRules.merge(chat, theirs(said("u1", "Beans?"), title = "Beans"), 5L, takeTitle = false).title)
    }

    @Test fun showsThePcVersionAndKeepsThePhonesBehindTheArrows() {
        val chat = chatOf(said("u1", "Beans?"), said("a1", "Phone answer"), said("u2", "Phone follow-up"))
        val merged = ChatSyncRules.merge(chat, theirs(said("u1", "Beans?"), said("b1", "PC answer"), said("u9", "PC follow-up")), 5L)
        assertEquals(listOf("u1", "b1", "u9"), shown(merged))
        assertEquals(2, MessageVersions.count(merged.messages[1]))
        assertEquals(listOf("u1", "a1", "u2"), MessageVersions.switchTo(merged.messages, 1, 0).map { it.id })
        // The PC goes back to the version the phone kept.
        assertEquals(listOf("u1", "a1", "u2"), shown(ChatSyncRules.merge(merged, theirs(said("u1", "Beans?"), said("a1", "Phone answer")), 6L)))
    }

    @Test fun neverRemovesAMessageThePcNoLongerShows() {
        val chat = chatOf(said("u1", "Beans?"), said("a1", "In May."))
        assertSame(chat, ChatSyncRules.merge(chat, theirs(said("u1", "Beans?")), 5L))
        assertSame(chat, ChatSyncRules.merge(chat, theirs(), 5L))
    }

    @Test fun keepsItsOwnWordsWhereThePcHidAKeyAndItsFilesWhenTheTextGrew() {
        val chat = chatOf(said("u1", "password: hunter22"), said("u2", "Look").copy(attachments = listOf(photo)))
        val view = SyncedView("chat", "Garden plan", REV, listOf(
            SyncedMessage("u1", MessageRole.USER, "password: [hidden]", hidden = true),
            SyncedMessage("u2", MessageRole.USER, "Look closer\n\n[file: bed.png]")))
        val merged = ChatSyncRules.merge(chat, view, 5L)
        assertEquals("password: hunter22", merged.messages[0].content)
        assertEquals("Look closer", merged.messages[1].content)
        assertEquals(listOf(photo), merged.messages[1].attachments)
        assertTrue(ChatSyncRules.matches(merged, view))
    }

    @Test fun noticesAChangedWordTitleOrMessageButNotAPin() {
        val chat = chatOf(said("u1", "Beans?"))
        val digest = ChatSyncRules.digest(chat)
        assertEquals(digest, ChatSyncRules.digest(chat.copy(pinned = true, archived = true, updatedAtEpochMs = 99L)))
        assertNotEquals(digest, ChatSyncRules.digest(chat.copy(title = "Beans")))
        assertNotEquals(digest, ChatSyncRules.digest(chatOf(said("u1", "Peas?"))))
        assertNotEquals(digest, ChatSyncRules.digest(chatOf(said("u1", "Beans?"), said("a1", "In May."))))
    }

    @Test fun aChatOverTheLimitsStaysHere() {
        assertNull(ChatSyncRules.wire(chatOf(said("u1", "x".repeat(200_001)))))
        assertNull(ChatSyncRules.wire(chatOf(*Array(2_001) { said("u$it", "x") })))
        assertNull(ChatSyncRules.wire(chatOf(*Array(20) { said("u$it", "語".repeat(60_000)) })))
        assertNull(ChatSyncRules.wire(chatOf(said("u 1", "x"))))
        assertEquals(100, ChatSyncRules.title(chatOf().copy(title = "x".repeat(300))).length)
    }

    @Test fun refusesAnswersThatDoNotFit() {
        val chat = example.getValue("chat").jsonObject
        fun bad(key: String, value: String) = assertThrows(IllegalArgumentException::class.java) {
            JsonObject(chat + (key to Json.parseToJsonElement(value))).syncedView(chat.string("id"))
        }
        assertThrows(IllegalArgumentException::class.java) { chat.syncedView("another") }
        bad("revision", "\"newest\"")
        bad("messages", """[{"id":"u1","role":"system","text":"Hi"}]""")
        bad("messages", """[{"id":"../x","role":"user","text":"Hi"}]""")
        bad("messages", """[{"id":"u1","role":"user","text":"Hi"},{"id":"u1","role":"user","text":"Hi"}]""")
        val twice = """{"id":"a","title":"A","updated":1,"revision":"$REV","count":1}"""
        assertThrows(IllegalArgumentException::class.java) { Json.parseToJsonElement("[$twice,$twice]").syncedChats() }
        assertThrows(IllegalArgumentException::class.java) {
            ChatSyncRules.merge(chatOf(said("u1", "Beans?")), theirs(said("u1", "Beans?", MessageRole.ASSISTANT)), 5L)
        }
    }
}
