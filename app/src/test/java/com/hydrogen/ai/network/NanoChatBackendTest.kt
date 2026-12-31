package com.hydrogen.ai.network

import com.hydrogen.ai.model.*
import com.hydrogen.ai.ondevice.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NanoChatBackendTest {
    private val config = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "nano")
    private val request = ChatDispatchRequest("q", "nano", listOf(ChatMessage("1", "q", MessageRole.USER, "Hello", 1)), emptyList())
    private open class Fake : PhoneModel {
        var closed = false
        override suspend fun status() = PhoneModelStatus.AVAILABLE
        override fun download() = emptyFlow<PhoneDownload>()
        override suspend fun answer(prompt: String): PhoneAnswer = PhoneAnswer.Text(prompt)
        override fun close() { closed = true }
    }

    @Test fun requiresConsentAndForegroundBeforeOpeningClient() = runBlocking {
        val visible = MutableStateFlow(false)
        var consent = true
        val fake = Fake()
        var opens = 0
        val backend = NanoChatBackend(visible, { consent }, { opens++; fake }, Int::toString)
        assertTrue(backend.sendChat(request, config, null) {} is ChatDispatchResult.Failure)
        visible.value = true
        consent = false
        assertTrue(backend.checkHealth(config, null) is RelayHealthResult.Failure)
        assertEquals(0, opens)
        consent = true
        val answer = backend.sendChat(request, config, null) {} as ChatDispatchResult.Success
        assertEquals("Hello", answer.assistantText)
        assertEquals("nano", answer.modelId)
        assertTrue(fake.closed)
    }

    @Test fun checksConsentAgainImmediatelyBeforeOpeningClient() = runBlocking {
        var reads = 0
        var opens = 0
        val backend = NanoChatBackend(MutableStateFlow(true), { ++reads == 1 }, { opens++; Fake() }, Int::toString)
        assertTrue(backend.checkHealth(config, null) is RelayHealthResult.Failure)
        assertEquals(0, opens)
        reads = 0
        assertTrue(backend.sendChat(request, config, null) {} is ChatDispatchResult.Failure)
        assertEquals(0, opens)
    }

    @Test fun leavingTheForegroundCancelsGenerationAndClosesClient() = runBlocking {
        val visible = MutableStateFlow(true)
        val entered = CompletableDeferred<Unit>()
        val fake = object : Fake() {
            override suspend fun answer(prompt: String): PhoneAnswer { entered.complete(Unit); awaitCancellation() }
        }
        val backend = NanoChatBackend(visible, { true }, { fake }, Int::toString)
        val work = async { backend.sendChat(request, config, null) { error("No partial answer") } }
        entered.await()
        visible.value = false
        work.join()
        assertTrue(work.isCancelled)
        assertTrue(fake.closed)
    }
}
