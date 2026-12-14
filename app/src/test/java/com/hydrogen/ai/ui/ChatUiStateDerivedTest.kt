package com.hydrogen.ai.ui

import com.hydrogen.ai.companion.CompanionSession
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.Project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The values the screens read from the chat and companion state rather than storing themselves. */
class ChatUiStateDerivedTest {

    private fun chat(id: String, projectId: String? = null, temporary: Boolean = false) = Conversation(
        id = id,
        title = "Chat $id",
        createdAtEpochMs = 1L,
        updatedAtEpochMs = 1L,
        projectId = projectId,
        temporary = temporary
    )

    private val session = CompanionSession(
        baseUrl = "http://127.0.0.1:18812",
        deviceId = "dev",
        deviceName = "Phone",
        keyId = "key",
        sessionKeyBytes = ByteArray(32),
        encryptedTransport = "x25519-hkdf-aes256gcm",
        pairedAtEpochSec = 1L
    )

    @Test fun companionIsPairedOnlyWithASession() {
        assertFalse(CompanionUiState().isPaired)
        assertTrue(CompanionUiState(session = session).isPaired)
    }

    @Test fun companionWorkIsBusyWhileAnyStepRuns() {
        val idle = CompanionUiState()
        assertFalse(idle.isWorkBusy)
        assertTrue(idle.copy(isRequestingApproval = true).isWorkBusy)
        assertTrue(idle.copy(isPollingApproval = true).isWorkBusy)
        assertTrue(idle.copy(isRunningWorkTask = true).isWorkBusy)
        assertTrue(idle.copy(isCancellingWorkTask = true).isWorkBusy)
    }

    @Test fun pairingAndHealthChecksAreNotWork() {
        val busyElsewhere = CompanionUiState(isPairing = true, isCheckingHealth = true, isRevoking = true)
        assertFalse(busyElsewhere.isWorkBusy)
    }

    @Test fun theActiveConversationIsFoundById() {
        val a = chat("a")
        val b = chat("b")
        val state = ChatUiState(conversations = listOf(a, b), activeConversationId = "b")
        assertSame(b, state.activeConversation)
    }

    @Test fun noOrAnUnknownIdMeansNoActiveConversation() {
        val chats = listOf(chat("a"))
        assertNull(ChatUiState(conversations = chats).activeConversation)
        assertNull(ChatUiState(conversations = chats, activeConversationId = "missing").activeConversation)
        assertFalse(ChatUiState(conversations = chats, activeConversationId = "missing").isTemporaryChat)
    }

    @Test fun aTemporaryChatIsLeftOutOfTheSavedList() {
        val saved = chat("saved")
        val temp = chat("temp", temporary = true)
        val state = ChatUiState(conversations = listOf(saved, temp), activeConversationId = "temp")
        assertEquals(listOf(saved), state.savedConversations)
        assertTrue(state.isTemporaryChat)
        assertFalse(state.copy(activeConversationId = "saved").isTemporaryChat)
    }

    @Test fun theActiveProjectMustStillExist() {
        val project = Project(id = "p1", name = "Trip")
        val inProject = chat("a", projectId = "p1")
        val orphan = chat("b", projectId = "gone")
        val loose = chat("c")
        val state = ChatUiState(conversations = listOf(inProject, orphan, loose), projects = listOf(project))

        assertSame(project, state.copy(activeConversationId = "a").activeProject)
        assertNull(state.copy(activeConversationId = "b").activeProject)
        assertNull(state.copy(activeConversationId = "c").activeProject)
        assertNull(state.activeProject)
    }
}
