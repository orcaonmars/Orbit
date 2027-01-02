package com.hydrogen.ai.network

import com.hydrogen.ai.model.*
import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class OfflineBackendTest {
    @Test fun smallerTrainingWindowLimitsBothFitAndNativeContext() {
        assertEquals(2048, fitContext(4096, 2048))
        assertEquals(2048, fitContext(2048, 8192))
        assertEquals(4096, fitContext(4096, null))
        assertThrows(PhoneFailure::class.java) { fitContext(2048, 128) }
    }

    private val digest = "f".repeat(64)
    private val config = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = "gguf:$digest")
    private fun turn(role: MessageRole, text: String) = ChatMessage(text, "x", role, text, 1)
    private val turns = listOf(PhoneTurn("system", "Rule"), PhoneTurn("user", "Hi"),
        PhoneTurn("assistant", "Hello"), PhoneTurn("user", "Last"))
    @Test fun qwenGolden() {
        assertEquals("<|im_start|>system\nRule<|im_end|>\n<|im_start|>user\nHi<|im_end|>\n"+
            "<|im_start|>assistant\nHello<|im_end|>\n<|im_start|>user\nLast<|im_end|>\n<|im_start|>assistant\n",
            OfflinePrompt.fallback("Qwen 2B", turns))
    }
    @Test fun llama3Golden() {
        assertEquals("<|start_header_id|>system<|end_header_id|>\n\nRule<|eot_id|>"+
            "<|start_header_id|>user<|end_header_id|>\n\nHi<|eot_id|>"+
            "<|start_header_id|>assistant<|end_header_id|>\n\nHello<|eot_id|>"+
            "<|start_header_id|>user<|end_header_id|>\n\nLast<|eot_id|>"+
            "<|start_header_id|>assistant<|end_header_id|>\n\n", OfflinePrompt.fallback("Llama-3.2", turns))
    }
    @Test fun gemmaGolden() {
        assertEquals("<start_of_turn>user\nRule\n\nHi<end_of_turn>\n<start_of_turn>model\nHello<end_of_turn>\n"+
            "<start_of_turn>user\nLast<end_of_turn>\n<start_of_turn>model\n", OfflinePrompt.fallback("Gemma", turns))
    }
    @Test fun unknownFamilyNeverGuessesWhenTemplateIsMissing() {
        assertEquals(PhoneIssue.FORMAT, assertThrows(PhoneFailure::class.java) { OfflinePrompt.fallback("unlisted", turns) }.issue)
    }
    private class Session(private val onLoad: suspend () -> Unit = {}) : EngineSession {
        @Volatile override var bindingAlive = true
        var loadFailure = false; var dieDuringReply = false; var closed = false
        var loaded = 0; var prompt = ""; var cap = 0
        override suspend fun load(path: String, context: Int) {
            loaded++
            onLoad()
            if (loadFailure) throw PhoneFailure(PhoneIssue.DIED)
            cap = context
        }
        override suspend fun metadata() = "new unknown family" to "embedded model template"
        override suspend fun render(turns: List<PhoneTurn>) = turns.joinToString("|") { it.role + ":" + it.text }
        override suspend fun count(prompt: String) = prompt.length
        override suspend fun generate(prompt: String, limit: Int, emit: suspend (String) -> Unit) {
            this.prompt = prompt; emit("First ")
            if (dieDuringReply) throw PhoneFailure(PhoneIssue.DIED)
            emit("reply")
        }
        override fun close() { closed = true }
    }
    private class Marker : LoadMarker {
        val values = mutableMapOf<String, Int>()
        override fun blocked(id: String, context: Int) = values[id]?.let { context >= it } ?: false
        override fun begin(id: String, context: Int): Int? = values.put(id, context)
        override fun clear(id: String) { values.remove(id) }
    }
    private fun backend(session: Session, marker: Marker = Marker(), memory: Boolean = true) =
        OnDeviceBackend(null, { File("/example") }, { listOf(digest) }, PhoneFit { _, c -> FittedContext(c, memory) },
            { 2048 }, marker, { session }, { it.name })
    private val request = ChatDispatchRequest("x", config.modelId, listOf(turn(MessageRole.USER, "Hello")), emptyList())
    @Test fun routerUsesOnlyLocalStreamAndNoKey() = runBlocking {
        val session = Session()
        val local = backend(session)
        val network = object : ChatBackend by local {
            override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
                onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult = error("unexpected network")
        }
        val routed = RoutingChatBackend(network, network, network, localBackend = local)
        val chunks = mutableListOf<String>()
        val result = routed.sendChat(request, config, "unused") { chunks.add(it.textDelta) } as ChatDispatchResult.Success
        assertEquals(listOf("First ", "reply"), chunks)
        assertEquals("First reply", result.assistantText)
        assertEquals("user:Hello", session.prompt)
        assertTrue(session.closed)
        assertFalse(config.capabilities().supportsVision)
        assertEquals(config.modelId, ChatConnectionPreference.capture(config)?.applyTo(RelayConfig())?.modelId)
    }
    @Test fun routedHealthUsesTheSameContextAndCrashMarkerAsSendWithoutLoading() = runBlocking {
        val session = Session()
        val marker = Marker().also { it.begin(digest, 2048) }
        val local = backend(session, marker)
        val other = object : ChatBackend by local {
            override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
                error("unexpected network health check")
        }
        val router = RoutingChatBackend(other, other, other, localBackend = local)
        val blocked = router.checkHealth(config, null) as RelayHealthResult.Failure
        assertEquals("RESTART", blocked.error.userMessage)
        assertTrue(router.checkHealth(config.copy(maxContextTokensBudget = 1024), null) is RelayHealthResult.Reachable)
        assertEquals(mapOf(digest to 2048), marker.values)
        assertEquals(0, session.loaded)
    }

    @Test fun healthReportsInsufficientMemoryOrMissingFileWithoutOpeningEngine() = runBlocking {
        val marker = Marker()
        var resolutions = 0
        val local = OnDeviceBackend(null, { id -> resolutions++; if (id == digest) File("/example") else null },
            { listOf(digest) }, PhoneFit { _, c -> FittedContext(c, false) }, { 2048 }, marker,
            { error("health must not bind the service") }, { it.name })
        suspend fun reason(id: String) = (local.checkHealth(config.copy(modelId = id), null) as RelayHealthResult.Failure).error.userMessage
        assertEquals("NO_MEMORY", reason(config.modelId))
        assertEquals("NOT_INSTALLED", reason("gguf:" + "a".repeat(64)))
        assertEquals("NOT_INSTALLED", reason("gguf:../../example"))
        assertEquals(2, resolutions)
        assertTrue(marker.values.isEmpty())
    }

    @Test fun firstReplyCanFitWithoutLosingThePersonsInstructions() = runBlocking {
        val question = turn(MessageRole.USER, "Say a.")
        val notes = "Answer in French.\n\nSaved notes: keep this exact."
        val content = OrbitInstructions.compose(PersonalProfile(), null, notes)
        val messages = OrbitInstructions.applyTo(listOf(question), content, 1)
        val session = Session()
        // This fixture counts characters like the tiny model's byte vocabulary; the normal
        // 2048-token phone context reserves 512 tokens for the reply.
        assertTrue(content.length > 2048 - 512)
        val prompt = OfflinePrompt.prepare(session, messages, 2048, 512)
        assertTrue(prompt.endsWith(notes + "|user:Say a."))
        assertTrue(prompt.length <= 1536)
        // A larger context keeps Pagoda's detailed default unchanged.
        assertEquals("system:" + content + "|user:Say a.", OfflinePrompt.prepare(session, messages, 4096, 512))
    }

    @Test fun authoredInstructionsAndOverlongQuestionsAreNeverShortened() = runBlocking {
        val authored = turn(MessageRole.SYSTEM, OrbitInstructions.DEFAULT_STYLE)
        val question = turn(MessageRole.USER, "Say a.")
        val session = Session()
        suspend fun reason(messages: List<ChatMessage>) =
            runCatching { OfflinePrompt.prepare(session, messages, 2048, 512) }.exceptionOrNull()
        assertEquals(PhoneIssue.TOO_LONG, (reason(listOf(authored, question)) as PhoneFailure).issue)
        val large = OrbitInstructions.compose(PersonalProfile(), null, "x".repeat(1800))
        assertEquals(PhoneIssue.TOO_LONG, (reason(OrbitInstructions.applyTo(listOf(question), large, 1)) as PhoneFailure).issue)
        assertEquals(PhoneIssue.TOO_LONG, (reason(OrbitInstructions.applyTo(
            listOf(turn(MessageRole.USER, "y".repeat(2000))), OrbitInstructions.DEFAULT_STYLE, 1)) as PhoneFailure).issue)
    }

    @Test fun healthWhileLoadIsInFlightReportsBusyNotAnOldCrash() = runBlocking {
        val entered = kotlinx.coroutines.CompletableDeferred<Unit>()
        val release = kotlinx.coroutines.CompletableDeferred<Unit>()
        val session = object : EngineSession by Session() {
            override suspend fun load(path: String, context: Int) { entered.complete(Unit); release.await() }
        }
        val marker = Marker()
        val local = OnDeviceBackend(null, { File("/example") }, { listOf(digest) }, PhoneFit { _, c -> FittedContext(c, true) },
            { 2048 }, marker, { session }, { it.name })
        val send = async { local.sendChat(request, config, null) {} }
        try {
            kotlinx.coroutines.withTimeout(10_000) { entered.await() }
            assertEquals("BUSY", (local.checkHealth(config, null) as RelayHealthResult.Failure).error.userMessage)
        } finally { release.complete(Unit) }
        assertTrue(send.await() is ChatDispatchResult.Success)
        assertTrue(local.checkHealth(config, null) is RelayHealthResult.Reachable)
    }
    @Test fun oldTurnsRemovedButNewestQuestionAndSystemInstructionsNeverCut() = runBlocking {
        val session = Session()
        val history = listOf(turn(MessageRole.SYSTEM, "Rule"), turn(MessageRole.USER, "x".repeat(2500)),
            turn(MessageRole.ASSISTANT, "y"), turn(MessageRole.USER, "Latest"))
        assertTrue(backend(session).sendChat(request.copy(messages = history), config, null) {} is ChatDispatchResult.Success)
        assertEquals("system:Rule|user:Latest", session.prompt)
        assertEquals(2048, session.cap)
        assertEquals(2048, OfflinePrompt.context(8L shl 30))
        assertEquals(4096, OfflinePrompt.context(12L shl 30))
    }
    private suspend fun stopDuringLoad(marker: Marker, loadingConfig: RelayConfig, disconnectAtStop: Boolean = false) = coroutineScope {
        val loading = CompletableDeferred<Unit>()
        val interrupted = Session {
            loading.complete(Unit)
            awaitCancellation()
        }
        val job = launch { backend(interrupted, marker).sendChat(request, loadingConfig, null) {} }
        try {
            withTimeout(5_000) { loading.await() }
            assertTrue(marker.blocked(digest, minOf(2048, loadingConfig.maxContextTokensBudget)))
            if (disconnectAtStop) interrupted.bindingAlive = false
        } finally {
            job.cancelAndJoin()
        }
        assertTrue(job.isCancelled)
        assertTrue(interrupted.closed)
    }
    @Test fun stoppingWhileLoadingLetsTheSameModelRunAgain() = runBlocking {
        val marker = Marker()
        val other = "a".repeat(64)
        marker.begin(other, 2048)
        stopDuringLoad(marker, config)
        val retry = Session()
        val result = backend(retry, marker).sendChat(request, config, null) {}
        assertTrue("Stop must not block the same model at the same context: $result", result is ChatDispatchResult.Success)
        assertEquals(1, retry.loaded)
        assertEquals(mapOf(other to 2048), marker.values)
    }
    @Test fun stopRacingAnAlreadyLostBindingKeepsTheCrashMarker() = runBlocking {
        val marker = Marker()
        stopDuringLoad(marker, config, disconnectAtStop = true)
        val retry = Session()
        val result = backend(retry, marker).sendChat(request, config, null) {}
        assertTrue("An observed engine death must still block reload: $result", result is ChatDispatchResult.Failure)
        assertEquals("RESTART", (result as ChatDispatchResult.Failure).error.userMessage)
        assertEquals(0, retry.loaded)
    }
    @Test fun stoppingASmallerRetryPreservesThePreviouslyFailedContext() = runBlocking {
        val marker = Marker()
        marker.begin(digest, 2048)
        val smaller = config.copy(maxContextTokensBudget = 1024)
        stopDuringLoad(marker, smaller)
        assertEquals(mapOf(digest to 2048), marker.values)
        val retry = Session()
        val blocked = backend(retry, marker).sendChat(request, config, null) {} as ChatDispatchResult.Failure
        assertEquals("RESTART", blocked.error.userMessage)
        assertEquals(0, retry.loaded)
        assertTrue(backend(retry, marker).sendChat(request, smaller, null) {} is ChatDispatchResult.Success)
    }
    @Test fun crashDuringLoadPreventsNextStartFromReloadingIt() = runBlocking {
        val session = Session().apply { loadFailure = true }
        val marker = Marker()
        assertTrue(backend(session, marker).sendChat(request, config, null) {} is ChatDispatchResult.Failure)
        val fresh = Session()
        val second = backend(fresh, marker).sendChat(request, config, null) {} as ChatDispatchResult.Failure
        assertEquals("RESTART", second.error.userMessage)
        assertEquals(0, fresh.loaded)
        assertTrue(backend(fresh, marker).sendChat(request, config.copy(maxContextTokensBudget = 1024), null) {} is ChatDispatchResult.Success)
        assertTrue(marker.values.isEmpty())
    }
    @Test fun crashAfterLoadKeepsPartialAndOffersExistingStoppedReplyPath() = runBlocking {
        val session = Session().apply { dieDuringReply = true }
        val chunks = mutableListOf<StreamDelta>()
        var cancelled = false
        try { backend(session).sendChat(request, config, null) { chunks += it } }
        catch (_: CancellationException) { cancelled = true }
        assertTrue(cancelled); assertTrue(session.closed)
        assertEquals(listOf(StreamDelta(textDelta = "First "), StreamDelta(notice = "DIED")), chunks)
    }
    @Test fun noMemoryAndInvalidIdentifierCannotEnterEngine() = runBlocking {
        val session = Session()
        assertTrue(backend(session, memory = false).sendChat(request, config, null) {} is ChatDispatchResult.Failure)
        assertTrue(backend(session).sendChat(request, config.copy(modelId = "gguf:../file"), null) {} is ChatDispatchResult.Failure)
        assertEquals(0, session.loaded)
    }

    @Test fun anOlderPictureDoesNotStopATextQuestionButANewOneDoes() = runBlocking {
        val picture = AttachmentManifestItem("p", "tulip.jpg", "image/jpeg", 1L, "file:///p")
        val session = Session()
        val old = turn(MessageRole.USER, "What is this?").copy(attachments = listOf(picture))
        // The request lists pictures of the whole chat, not only of the new message.
        val result = backend(session).sendChat(request.copy(attachments = listOf(picture),
            messages = listOf(old, turn(MessageRole.ASSISTANT, "A tulip."), turn(MessageRole.USER, "How deep?"))), config, null)
        assertTrue(result is ChatDispatchResult.Success)
        assertEquals("user:What is this?\n\n[Attached here earlier, and not visible to you: tulip.jpg]|assistant:A tulip.|user:How deep?", session.prompt)
        val refused = backend(Session()).sendChat(request.copy(messages = listOf(old)), config, null) as ChatDispatchResult.Failure
        assertEquals("TEXT_ONLY", refused.error.userMessage)
    }
}
