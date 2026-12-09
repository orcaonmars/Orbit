package com.hydrogen.ai.data

import com.hydrogen.ai.model.*
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NestedVersionRecoveryCountTest {
    @get:Rule val folder = TemporaryFolder()
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
    private fun damaged(): String {
        val root = ChatMessage("root", "root", MessageRole.USER, "VISIBLE_VERSION", 1L,
            otherVersions = listOf(MessageBranch(listOf(
                ChatMessage("nested-good", "nested", MessageRole.USER, "HIDDEN_VALID", 1L),
                ChatMessage("nested-bad", "nested", MessageRole.ASSISTANT, "HIDDEN_BROKEN", 2L)))))
        val chat = Conversation("chat", "Synthetic versions", 1L, 2L, messages = listOf(root,
            ChatMessage("keep", "keep", MessageRole.USER, "KEEP_THIS", 3L)))
        val raw = "{\"schemaVersion\":1,\"conversations\":[" + json.encodeToString(Conversation.serializer(), chat) + "]}"
        val changed = raw.replace("\"role\":\"ASSISTANT\",\"content\":\"HIDDEN_BROKEN\"", "\"role\":\"FUTURE_ROLE\",\"content\":\"HIDDEN_BROKEN\"")
        check(raw != changed)
        return changed
    }
    @Test fun discardedVersionRecordsAreIncludedInTheRecoveryCount() {
        val decoded = ConversationFileCodec.decode(damaged(), json)
        assertEquals(listOf("KEEP_THIS"), decoded.conversations.single().messages.map { it.content })
        assertEquals("The discarded visible message and its two hidden records were all left out", 3, decoded.problem?.skippedMessages)
    }
    @Test fun actualStoreReportsAllDiscardedRecordsAndKeepsOriginalBytes() = runTest {
        val root = folder.newFolder(); val bytes = damaged().toByteArray(); File(root, "conversations.json").writeBytes(bytes)
        val store = FileConversationStore(root)
        assertEquals("KEEP_THIS", store.loadConversations().single().messages.single().content)
        assertEquals(3, store.lastLoadProblem()?.skippedMessages)
        val kept = root.listFiles().orEmpty().single { it.name.startsWith("conversations.unreadable-") }
        assertArrayEquals(bytes, kept.readBytes())
    }
}
