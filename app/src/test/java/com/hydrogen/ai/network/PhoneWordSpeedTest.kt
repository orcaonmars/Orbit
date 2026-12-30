package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class PhoneWordSpeedTest {
    private val id = "gguf:" + "a".repeat(64)
    private val config = RelayConfig(route = ProviderRoute.LOCAL_OFFLINE, modelId = id)
    private val mark = object : LoadMarker {
        private val loads = mutableMapOf<String, Int>()
        override fun blocked(id: String, context: Int) = loads[id]?.let { context >= it } == true
        override fun begin(id: String, context: Int) = loads.put(id, context)
        override fun clear(id: String) { loads.remove(id) }
    }

    private class Engine : EngineSession {
        override val bindingAlive = true
        var blockLoad: (suspend () -> Unit)? = null
        var clock = 0L
        var stop = false
        var prompt = ""
        var emitted = listOf("ca", "fé, ", "日", "本", "! 4")
        override suspend fun load(path: String, context: Int) { blockLoad?.invoke(); clock += 20_000_000_000L }
        override suspend fun metadata() = "example" to "native"
        override suspend fun render(turns: List<PhoneTurn>) = turns.single().text
        override suspend fun count(prompt: String) = 4
        override suspend fun generate(prompt: String, limit: Int, emit: suspend (String) -> Unit) {
            this.prompt = prompt
            clock += 2_000_000_000L
            emitted.forEach { emit(it) }
            if (stop) throw CancellationException("stop")
        }
        override fun close() {}
    }

    private fun backend(engine: Engine, lock: kotlinx.coroutines.sync.Mutex = kotlinx.coroutines.sync.Mutex(), record: (String, Double) -> Boolean) = OnDeviceBackend(
        null, { File("registered.gguf") }, { listOf(id.removePrefix("gguf:")) },
        PhoneFit { _, c -> FittedContext(c, true) }, { 2048 }, mark, { engine }, { it.name },
        now = { engine.clock }, recordSpeed = record, lock = lock
    )

    @Test fun countsVisibleWordsNotTokensChunksPunctuationOrEmoji() {
        assertEquals(3.0, PhoneWordSpeed.rate("Café, naïve! ４.", 1_000_000_000L)!!, 0.0)
        assertEquals(2.0, PhoneWordSpeed.rate("你好 🌱 再见", 1_000_000_000L)!!, 0.0)
        assertNull(PhoneWordSpeed.rate("  🪴!? ", 1_000_000_000L))
        assertNull(PhoneWordSpeed.rate("", 1_000_000_000L))
        assertNull(PhoneWordSpeed.rate("yes", 1))
        assertNull(PhoneWordSpeed.rate("yes", -1))
    }

    @Test fun realAnswerAndShortFixedPromptUseTheSameLocalMeasurement() = runBlocking {
        val engine = Engine().also { it.emitted = listOf("Two", "wo", "rds ", "here.") }
        val samples = mutableListOf<Pair<String, Double>>()
        val backend = backend(engine) { k, v -> samples.add(k to v) }
        val basic = PhoneModelSpeedTest.request(id)!!
        val real = basic.copy(messages = listOf(basic.messages.single().copy(content = "Different question")))
        val answer = backend.sendChat(real, config, null) {} as ChatDispatchResult.Success
        assertEquals("Twowords here.", answer.assistantText)
        assertEquals("Different question", engine.prompt)
        assertEquals(listOf(id to 1.0), samples)
        assertEquals(1.0, backend.testSpeed(id)!!, 0.0)
        assertEquals(basic.messages.single().content, engine.prompt)
        assertEquals(48, basic.completionTokenBudget)
        assertTrue(basic.attachments.isEmpty() && basic.tools.isEmpty())
        assertEquals(listOf(id to 1.0, id to 1.0), samples)
    }

    @Test fun nanoChatAndSpeedTestCountOnlyGenerationNotClientOrAvailabilityChecks() = runBlocking {
        var clock = 0L
        val nano = NanoChatBackend(kotlinx.coroutines.flow.MutableStateFlow(true), { true }, {
            clock += 3_000_000_000L
            com.hydrogen.ai.ondevice.MlKitPhoneModel({ true }, now = { clock }) {
                object : com.hydrogen.ai.ondevice.PhoneModelCalls {
                    override suspend fun status(): Int {
                        clock += 10_000_000_000L
                        return com.google.mlkit.genai.common.FeatureStatus.AVAILABLE
                    }
                    override fun download() = kotlinx.coroutines.flow.emptyFlow<com.google.mlkit.genai.common.DownloadStatus>()
                    override suspend fun generate(text: String): String {
                        clock += 2_000_000_000L
                        return "Two words"
                    }
                    override fun close() {}
                }
            }
        }, Int::toString)
        val samples = mutableListOf<Double>()
        val local = OnDeviceBackend(nano, { null }, { emptyList() }, PhoneFit { _, _ -> error("not GGUF") },
            { 2048 }, mark, { error("not GGUF") }, { it.name }, now = { clock },
            recordSpeed = { key, rate -> assertEquals("nano", key); samples.add(rate) })
        val nanoConfig = config.copy(modelId = "nano")
        val result = local.sendChat(PhoneModelSpeedTest.request("nano")!!, nanoConfig, null) {}
        assertTrue(result is ChatDispatchResult.Success)
        assertEquals(1.0, local.testSpeed("nano")!!, 0.0)
        assertEquals(listOf(1.0, 1.0), samples)
    }

    @Test fun stoppingTheBenchmarkDuringLoadStillAllowsANormalReply() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val engine = Engine().apply { blockLoad = { entered.complete(Unit); awaitCancellation() } }
        val saved = mutableListOf<Double>()
        val local = backend(engine) { _, rate -> saved.add(rate) }
        val task = launch { local.testSpeed(id) }
        try {
            withTimeout(5_000) { entered.await() }
        } finally { task.cancelAndJoin() }
        assertTrue(saved.isEmpty())
        engine.blockLoad = null
        assertTrue(local.sendChat(PhoneModelSpeedTest.request(id)!!, config, null) {} is ChatDispatchResult.Success)
        assertEquals(1, saved.size)
    }

    @Test fun silentInterruptedOrUnsavedRunsDoNotProduceABenchmarkResult() = runBlocking {
        val engine = Engine().apply { emitted = listOf("!") }
        var writes = 0
        val backend = backend(engine) { _, _ -> writes++; false }
        assertNull(backend.testSpeed(id))
        assertEquals(0, writes)
        engine.emitted = listOf("one")
        engine.stop = true
        try { backend.testSpeed(id); fail() } catch (_: CancellationException) {}
        assertEquals(0, writes)
        engine.stop = false
        assertNull(backend.testSpeed(id))
        assertEquals(1, writes)
        val inaccessible = backend(engine) { _, _ -> throw IOException() }
        assertNull(inaccessible.testSpeed(id))
        val result = inaccessible.sendChat(PhoneModelSpeedTest.request(id)!!, config, null) {}
        assertTrue(result is ChatDispatchResult.Success)
        val revoked = backend(engine) { _, _ -> throw SecurityException() }
        assertNull(revoked.testSpeed(id))
        assertTrue(revoked.sendChat(PhoneModelSpeedTest.request(id)!!, config, null) {} is ChatDispatchResult.Success)
    }

    @Test fun aBenchmarkCannotEnterWhileTheConversationOwnsThePhoneEngine() = runBlocking {
        val gate = kotlinx.coroutines.sync.Mutex(locked = true)
        val engine = Engine()
        val local = backend(engine, gate) { _, _ -> true }
        assertNull(local.testSpeed(id))
        assertEquals(0L, engine.clock)
        gate.unlock()
        assertNotNull(local.testSpeed(id))
    }

    @Test fun rejectsHostedAndMalformedTargetsWithoutOpeningAnyEngine() = runBlocking {
        val engine = Engine()
        val backend = backend(engine) { _, _ -> error("unexpected write") }
        for (bad in listOf("openrouter/free", "gguf:../../a", "", "nano:host", "gguf:A")) {
            assertNull(PhoneModelSpeedTest.request(bad))
            assertNull(backend.testSpeed(bad))
        }
        assertNull(backend.testSpeed("nano")) // No available, consented Nano backend.
        assertEquals(0, engine.clock)
    }
}
