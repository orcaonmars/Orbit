package com.hydrogen.ai.data

import com.hydrogen.ai.model.*
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ConversationLargeHistoryTest {
    @get:Rule val temporaryFolder = TemporaryFolder()
    @Test(timeout = 30000) fun twoThousandChatsWithVersionsRoundtripWithoutLoss() = runTest {
        val root = temporaryFolder.newFolder()
        val history = (0 until 2000).map { chat ->
            Conversation("chat-$chat", "Synthetic $chat", 1L, chat.toLong(), messages = (0 until 50).map { turn ->
                val id = "$chat-$turn"
                ChatMessage(id, id, if (turn % 2 == 0) MessageRole.USER else MessageRole.ASSISTANT,
                    "Synthetic content $id", turn.toLong(), otherVersions = if (turn == 0) listOf(MessageBranch(listOf(
                        ChatMessage("old-$id", id, MessageRole.USER, "Earlier version $id", 0L)
                    ))) else emptyList(), versionIndex = if (turn == 0) 1 else 0)
            })
        }.sortedByDescending { it.updatedAtEpochMs }
        val start = System.nanoTime()
        FileConversationStore(root).saveConversations(history)
        val written = System.nanoTime()
        val loaded = FileConversationStore(root).loadConversations()
        val read = System.nanoTime()
        assertEquals(history, loaded)
        assertEquals(102000, loaded.sumOf { MessageVersions.everyMessage(it.messages).count() })
        println("SYNTHETIC_HOST_LARGE_HISTORY chats=2000 visibleMessages=100000 totalMessages=102000 bytes=${File(root, "conversations.json").length()} saveMs=${(written-start)/1000000} loadMs=${(read-written)/1000000}")
    }
}
