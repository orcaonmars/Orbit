package com.hydrogen.ai.data

import com.hydrogen.ai.model.*
import org.junit.Assert.*
import org.junit.Test

class BranchBackupTest {
    @Test fun restoredLineageIsNavigableAndLocalAttachmentPathsAreNotExported() {
        val attachment = AttachmentManifestItem("i", "file.pdf", "application/pdf", 7L, "file:///private/secret.pdf")
        val parent = Conversation("root", "Root", 1, 1, messages = listOf(ChatMessage("q", "q", MessageRole.USER, "Read", 1, attachments = listOf(attachment))))
        var next = 0
        val child = ConversationBranch.forkAt(parent, "q", "child", 2) { "child-${next++}" }!!
        val ready = ChatBackupCodec.prepare(listOf(parent, child), 3) as ChatBackupFile.Ready
        val text = ready.open().bufferedReader().use { it.readText() }
        assertFalse(text.contains("/private/secret.pdf"))
        val restored = ChatBackupCodec.decode(text) as ChatBackupCodec.DecodeResult.Success
        assertEquals(listOf("root", "child"), ConversationBranchTree.rows(restored.conversations, "child").map { it.chatId })
        assertTrue(restored.conversations.all { it.messages.single().attachments.isEmpty() })
        assertTrue(restored.conversations.all { it.messages.single().missingFiles.single().displayName == "file.pdf" })
        assertEquals(ConversationForkOrigin("root", "q"), restored.conversations.single { it.id == "child" }.forkOrigin)
    }
}
