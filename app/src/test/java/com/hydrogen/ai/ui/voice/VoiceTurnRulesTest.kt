package com.hydrogen.ai.ui.voice

import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.ui.ChatUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceTurnRulesTest {
    @Test fun interruptDoesNotUnmuteOrReopenTheMicDuringAReply() {
        assertEquals(OrbTap.STOP_READING, orbTap(true, false, false, true))
        assertEquals(OrbTap.INTERRUPT_AND_TALK, orbTap(true, false, false, false))
        assertEquals(OrbTap.WAIT, orbTap(false, true, false, false))
        assertEquals(OrbTap.FINISH, orbTap(false, false, true, false))
        assertEquals(OrbTap.TALK, orbTap(false, false, false, true))
    }

    @Test fun speechMayOnlySendIntoTheSameUnchangedEmptyComposer() {
        val chat = ChatUiState(isLoading = false, activeConversationId = "original")
        assertTrue(chat.acceptsVoiceTurn("original"))
        assertFalse(chat.copy(activeConversationId = null).acceptsVoiceTurn(null))
        assertTrue(chat.copy(importingPhotoChats = setOf("other")).acceptsVoiceTurn("original"))
        val added = AttachmentManifestItem("image", "photo", "image/jpeg", 1L, "content://picker/photo")
        listOf(
            chat.copy(activeConversationId = "other"),
            chat.copy(activeConversationId = null),
            chat.copy(isLoading = true),
            chat.copy(isDeletingLocalData = true),
            chat.copy(isSending = true),
            chat.copy(importingPhotoChats = setOf("original")),
            chat.copy(editingMessageId = "previous"),
            chat.copy(draftText = "Keep this draft"),
            chat.copy(stagedAttachments = listOf(added))
        ).forEach { assertFalse(it.acceptsVoiceTurn("original")) }
    }
}
