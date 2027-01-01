package com.hydrogen.ai.desktop

import com.hydrogen.ai.data.CredentialBinding
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.MessageDestination
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PcServer
import com.hydrogen.ai.model.PhotoJobCost
import com.hydrogen.ai.model.PrivacySummary
import com.hydrogen.ai.model.ProviderErrorCategory
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SavedConnections
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.ModelListResult
import com.hydrogen.ai.network.PcModelBackend
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.ReplyPricing
import com.hydrogen.ai.network.RoutingChatBackend
import com.hydrogen.ai.network.StreamDelta
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chats with the PC's models over the real encrypted link, against a stand-in PC on this computer. */
class PcModelBackendTest {
    private class Vault(private val target: DeskTarget?, private val key: ByteArray) : DeskStorage {
        override var generation = 0L
        override fun load() = target?.let { DeskPair(it, DeskIdentity(key.copyOf())) }
        override fun forget() = error("Unexpected forget")
        override fun save(pair: DeskPair, expectedGeneration: Long) = error("Unexpected write")
    }

    private val config = RelayConfig(route = ProviderRoute.PC_MODEL, baseUrl = PcServer.LM_STUDIO.url, modelId = "qwen/qwen3.8-27b")
    private val listed = """{"running":["lmstudio","vllm"],"models":[{"server":"lmstudio","model":"qwen/qwen3.8-27b"},
        {"server":"vllm","model":"later"},{"server":"ollama","model":"gemma4:31b"}]}"""

    private fun says(role: MessageRole, text: String, id: String = text) = ChatMessage(id, id, role, text, 1L)
    private fun request(vararg messages: ChatMessage) =
        ChatDispatchRequest("c", config.modelId, messages.toList(), emptyList())
    private val question = request(says(MessageRole.SYSTEM, "Be brief."), says(MessageRole.USER, "When do I plant tulips?"),
        says(MessageRole.ASSISTANT, "In autumn."), says(MessageRole.USER, "How deep?"))

    /** Pairs once, then runs [use] against a PC that follows [scenario]. */
    private fun withPc(models: Boolean = true, silenceMs: Long = 120_000, firstWordMs: Long = 300_000, scenario: DeskEndpoint.() -> Unit, use: suspend (ChatBackend) -> Unit) = runBlocking {
        withTimeout(30_000) {
            DeskTestPeer().use { peer ->
                val key = DeskIdentity.create().privateKey
                val host = async(Dispatchers.IO) {
                    peer.accept { expectClose() }
                    peer.accept(pairing = false, pcModels = models, scenario = scenario)
                }
                try {
                    DeskIdentity(key.copyOf()).use { me ->
                        DeskClient().use { client -> client.run(peer.target, me, peer.offer, {}) { throw Paired() } }
                    }
                } catch (_: Paired) { }
                val pc = PcModelBackend(PcModelLink(Vault(peer.target, key)), firstWordMs, silenceMs) { it.detail ?: it.issue.name }
                use(RoutingChatBackend(Never, Never, Never, pcBackend = pc))
                host.await()
            }
        }
    }

    private class Paired : Exception()
    private object Never : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?) = error("Wrong route")
        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit) = error("Wrong route")
    }

    private fun DeskEndpoint.event(run: String, rest: String) = send("""{"type":"event","event":"model","run":"$run",$rest}""")

    @Test fun streamsAReplyOverTheEncryptedLink() = withPc(scenario = {
        val chat = read("models.chat")
        assertEquals(setOf("id", "type", "run", "server", "model", "system", "messages"), chat.keys)
        assertEquals("lmstudio", chat.string("server"))
        assertEquals("qwen/qwen3.8-27b", chat.string("model"))
        assertEquals("Be brief.", chat.string("system"))
        assertEquals(listOf("user" to "When do I plant tulips?", "assistant" to "In autumn.", "user" to "How deep?"),
            chat.getValue("messages").jsonArray.map { it.jsonObject.string("role") to it.jsonObject.string("text") })
        reply()
        val run = chat.string("run")
        event(run, """"thinking":"Bulb size."""")
        event("another", """"delta":"Not for this chat"""")
        event(run, """"delta":"Three times """")
        event(run, """"delta":"its height."""")
        event(run, """"done":true""")
        expectClose()
    }) { backend ->
        val seen = mutableListOf<StreamDelta>()
        val result = backend.sendChat(question, config, "never-sent") { seen += it } as ChatDispatchResult.Success
        assertEquals("Three times its height.", result.assistantText)
        assertEquals("Bulb size.", result.turnMetadata?.thinkingSummary)
        assertEquals(config.modelId, result.modelId)
        assertEquals(listOf("Three times ", "its height."), seen.map { it.textDelta }.filter { it.isNotEmpty() })
        assertEquals(0L, ReplyPricing.capture(config, result, 1L).estimatedNanoUsd)
    }

    @Test fun saysWhenTheModelReachedItsLengthLimit() = withPc(scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        event(run, """"delta":"Half an ans"""")
        event(run, """"done":true,"cutOff":true""")
        expectClose()
    }) { backend ->
        val result = backend.sendChat(question, config, null) as ChatDispatchResult.Success
        assertEquals("length", result.turnMetadata?.finishReason)
        assertTrue(result.turnMetadata!!.isTruncated)
    }

    @Test fun stoppingHangsUpSoThePcStopsTheModel() {
        val writing = CompletableDeferred<Unit>()
        withPc(scenario = {
            val run = read("models.chat").also { reply() }.string("run")
            event(run, """"delta":"One"""")
            expectClose()
        }) { backend ->
            runBlocking {
                val job = launch(Dispatchers.IO) { backend.sendChat(question, config, null) { writing.complete(Unit) } }
                writing.await()
                job.cancelAndJoin()
            }
        }
    }

    @Test fun aLostConnectionIsNeverSentAgain() = withPc(scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        event(run, """"delta":"One"""")
    }) { backend ->
        val result = backend.sendChat(question, config, null) as ChatDispatchResult.Failure
        assertEquals(ProviderErrorCategory.INTERRUPTED, result.error.category)
        assertTrue(result.unsafeToRepeat)
    }

    @Test fun wordsThatArrivedBeforeTheLinkDroppedAreKept() = withPc(scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        for (word in listOf("One ", "two ", "three")) event(run, "\"delta\":\"$word\"")
    }) { backend ->
        val seen = StringBuilder()
        val result = backend.sendChat(question, config, null) {
            // Still busy with the first word while the rest arrives and the link drops.
            if (seen.isEmpty()) Thread.sleep(500)
            seen.append(it.textDelta)
        } as ChatDispatchResult.Failure
        assertEquals("One two three", seen.toString())
        assertEquals(ProviderErrorCategory.INTERRUPTED, result.error.category)
        assertTrue(result.unsafeToRepeat)
    }

    /** A busy phone: each step starts up to 4 ms late, so a dropped link can overtake a word that is on its way. */
    private object Busy : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = Dispatchers.IO.dispatch(context) {
            Thread.sleep(Random.nextLong(5))
            block.run()
        }
    }

    @Test fun aWordHandedOverAsTheLinkDropsIsNotLost() = repeat(40) { round ->
        withPc(scenario = {
            val run = read("models.chat").also { reply() }.string("run")
            repeat(5) { event(run, "\"delta\":\"$it \"") }
        }) { backend ->
            val seen = StringBuilder()
            withContext(Busy) { backend.sendChat(question, config, null) { seen.append(it.textDelta) } }
            assertEquals("Round $round", "0 1 2 3 4 ", seen.toString())
        }
    }

    @Test fun aProblemWhileShowingAReplyIsNotBlamedOnThePc() = withPc(scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        event(run, "\"delta\":\"One\"")
        expectClose()
    }) { backend ->
        val problem = runCatching { backend.sendChat(question, config, null) { throw java.io.IOException("No space left") } }.exceptionOrNull()
        assertEquals("No space left", problem?.message)
    }

    @Test fun aReplyThatEndedBeforeTheLinkDroppedIsComplete() = withPc(scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        event(run, "\"delta\":\"One \"")
        event(run, "\"delta\":\"two\"")
        event(run, "\"done\":true")
    }) { backend ->
        var first = true
        val result = backend.sendChat(question, config, null) { if (first) Thread.sleep(500); first = false }
        assertEquals("One two", (result as ChatDispatchResult.Success).assistantText)
    }

    @Test fun eachRefusalSaysWhatToDo() {
        for ((code, issue) in listOf("denied" to PcModelIssue.TURNED_OFF, "unsupported" to PcModelIssue.UPDATE_PC,
            "not-found" to PcModelIssue.MODEL_GONE, "busy" to PcModelIssue.BUSY,
            "failed" to PcModelIssue.FAILED, "rate-limited" to PcModelIssue.FAILED, "bad-request" to PcModelIssue.FAILED)) {
            withPc(scenario = { read("models.chat"); deny(code); expectClose() }) { backend ->
                val failure = backend.sendChat(question, config, null) as ChatDispatchResult.Failure
                assertEquals(code, issue.name, failure.error.userMessage)
                assertFalse(code, failure.unsafeToRepeat)
            }
        }
    }

    @Test fun theModelsOwnProblemIsShown() = withPc(scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        event(run, """"error":"Not enough memory to load this model."""")
        expectClose()
    }) { backend ->
        val failure = backend.sendChat(question, config, null) as ChatDispatchResult.Failure
        assertEquals("Not enough memory to load this model.", failure.error.userMessage)
    }

    @Test fun anOlderPcIsNeverAsked() = withPc(models = false, scenario = { expectClose() }) { backend ->
        val failure = backend.sendChat(question, config, null) as ChatDispatchResult.Failure
        assertEquals("UPDATE_PC", failure.error.userMessage)
    }

    @Test fun listsOnlyModelsThisVersionCanUse() {
        val list = Json.parseToJsonElement(listed).pcModels()
        assertEquals(listOf(PcServer.LM_STUDIO), list.running)
        assertEquals(listOf(PcModel(PcServer.LM_STUDIO, "qwen/qwen3.8-27b"), PcModel(PcServer.OLLAMA, "gemma4:31b")), list.models)
        withPc(scenario = { read("models.list"); reply(listed); expectClose() }) { backend ->
            assertEquals(ModelListResult.Success(listOf("qwen/qwen3.8-27b")), backend.listModels(config, null))
        }
        withPc(scenario = { read("models.list"); reply(listed); expectClose() }) { backend ->
            assertTrue(backend.checkHealth(config, null) is RelayHealthResult.Reachable)
        }
        withPc(scenario = { read("models.list"); reply(listed); expectClose() }) { backend ->
            val gone = backend.checkHealth(config.copy(modelId = "deleted"), null) as RelayHealthResult.Failure
            assertEquals("MODEL_GONE", gone.error.userMessage)
        }
    }

    @Test fun nothingLeavesThePhoneWithoutAPairingOrWithFiles() = runBlocking {
        val unpaired = PcModelBackend(PcModelLink(Vault(null, ByteArray(32)))) { it.issue.name }
        assertEquals("NOT_PAIRED", (unpaired.sendChat(question, config, null) as ChatDispatchResult.Failure).error.userMessage)
        val photo = AttachmentManifestItem(id = "p", displayName = "tulip.jpg", mimeType = "image/jpeg", sizeBytes = 1L, localUri = "p")
        val withPhoto = request(says(MessageRole.USER, "What is this?").copy(attachments = listOf(photo)))
        assertEquals("TEXT_ONLY", (unpaired.sendChat(withPhoto, config, null) as ChatDispatchResult.Failure).error.userMessage)
        val long = request(says(MessageRole.USER, "x".repeat(1_000_001)))
        assertEquals("TOO_LONG", (unpaired.sendChat(long, config, null) as ChatDispatchResult.Failure).error.userMessage)
    }

    @Test fun theConnectionHoldsNoAddressAndNoKey() {
        assertTrue(config.isConfigured)
        assertFalse(config.copy(baseUrl = "http://192.168.1.4:1234").isConfigured)
        assertEquals("", config.copy(baseUrl = "http://192.168.1.4:1234").effectiveBaseUrl)
        assertNull(CredentialBinding.forConfig(config))
        assertNull(SavedConnections.from(config, false, 1L))
        val kept = assertNotNullValue(ChatConnectionPreference.capture(config))
        assertEquals(config.modelId, kept.applyTo(RelayConfig())?.modelId)
        assertEquals(config.baseUrl, kept.applyTo(RelayConfig())?.effectiveBaseUrl)
        assertEquals(MessageDestination.PAIRED_PC, PrivacySummary.destinationOf(ProviderRoute.PC_MODEL, config.effectiveBaseUrl))
        val answer = says(MessageRole.ASSISTANT, "Hi").copy(spend = listOf(ReplyPricing.unfinished(config, false)))
        assertEquals(0, PhotoJobCost.unpricedRequests(listOf(answer)))
    }

    private fun <T : Any> assertNotNullValue(value: T?): T { assertNotNull(value); return value!! }

    @Test fun anOlderPictureBecomesANoteForATextModel() = withPc(scenario = {
        val chat = read("models.chat")
        assertEquals(listOf("What is this?\n\n[Attached here earlier, and not visible to you: tulip.jpg]", "A tulip.", "How deep?"),
            chat.getValue("messages").jsonArray.map { it.jsonObject.string("text") })
        assertFalse(chat.toString().contains("file:///"))
        reply()
        event(chat.string("run"), """"delta":"Three times its height."""")
        event(chat.string("run"), """"done":true""")
        expectClose()
    }) { backend ->
        val photo = AttachmentManifestItem(id = "p", displayName = "tulip.jpg", mimeType = "image/jpeg", sizeBytes = 1L, localUri = "file:///p")
        val chat = request(says(MessageRole.USER, "What is this?").copy(attachments = listOf(photo)),
            says(MessageRole.ASSISTANT, "A tulip."), says(MessageRole.USER, "How deep?")).copy(attachments = listOf(photo))
        assertEquals("Three times its height.", (backend.sendChat(chat, config, null) as ChatDispatchResult.Success).assistantText)
    }

    @Test fun silenceAfterAWordEndsAsALostLinkAndHangsUp() = withPc(silenceMs = 300, scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        event(run, """"delta":"One"""")
        expectClose()
    }) { backend ->
        val seen = StringBuilder()
        val result = backend.sendChat(question, config, null) { seen.append(it.textDelta) } as ChatDispatchResult.Failure
        assertEquals("One", seen.toString())
        assertEquals(ProviderErrorCategory.INTERRUPTED, result.error.category)
        assertTrue(result.unsafeToRepeat)
    }

    @Test fun aModelThatIsStillLoadingHasLongerThanOneThatStoppedWriting() = withPc(silenceMs = 100, scenario = {
        val run = read("models.chat").also { reply() }.string("run")
        Thread.sleep(600)
        event(run, """"delta":"Ready"""")
        event(run, """"done":true""")
        expectClose()
    }) { backend ->
        assertEquals("Ready", (backend.sendChat(question, config, null) as ChatDispatchResult.Success).assistantText)
    }
}
