package com.hydrogen.ai.benchmark

import android.graphics.BitmapFactory
import android.os.Looper
import androidx.lifecycle.viewModelScope
import com.hydrogen.ai.data.AndroidContentImagePayloadLoader
import com.hydrogen.ai.data.AndroidImageSheetComposer
import com.hydrogen.ai.data.AttachmentImportResult
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.InMemoryRelayCredentialStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.RelayConfigStore
import com.hydrogen.ai.data.resolveLocalAttachmentFile
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.MessageStatus
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.HttpAnthropicMessagesBackend
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.HttpGoogleAiStudioBackend
import com.hydrogen.ai.network.RoutingChatBackend
import com.hydrogen.ai.network.StreamDelta
import com.hydrogen.ai.ui.ChatViewModel
import com.hydrogen.ai.ui.answerPhotos
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.io.FileNotFoundException
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Sends piles of synthetic screenshots through the app's own import, batching, sending and saving code, and writes
 * what happened to build/photo-benchmark for scripts/photo_benchmark.py to score.
 *
 * By default a stand-in service on 127.0.0.1 answers. It only knows a picture when that picture's pixels reached it
 * under the right number, so it checks the pipeline. It says nothing about how well any model reads photos.
 * scripts/photo_benchmark.py can point the same run at a real model; see docs/PHOTO-BENCHMARK.md.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class PhotoBenchmarkTest {
    @get:Rule val folder = TemporaryFolder()

    private val json = Json { prettyPrint = true }
    private fun setting(name: String) = System.getenv("ORBIT_BENCHMARK_$name")?.trim()?.takeIf { it.isNotEmpty() }
    // A key or address alone never sends anything: the run must also be asked for.
    private val realModel = setting("SEND") == "yes"
    private val out = File(setting("OUT") ?: "build/photo-benchmark")

    @Test fun theCommittedKeyMatchesTheSets() {
        val made = JsonObject(PhotoBenchmarkSet.COMMITTED.associateWith { PhotoBenchmarkSet.of(it).key() })
        val written = File(out, "key.json").apply { parentFile!!.mkdirs(); writeText(json.encodeToString(JsonElement.serializer(), made) + "\n") }
        val saved = javaClass.getResource("/photo-benchmark/key.json")
        assertNotNull("Copy ${written.path} to src/testDebug/resources/photo-benchmark/key.json", saved)
        assertEquals("The sets changed. Review ${written.path}, then replace the committed key.",
            Json.parseToJsonElement(saved!!.readText()), made)
    }

    @Test fun everyPhotoIsCountedFromPickToSavedAnswer() {
        val names = setting("SETS")?.split(',')?.map { it.trim() } ?: PhotoBenchmarkSet.COMMITTED
        val runs = names.map { name ->
            val set = PhotoBenchmarkSet.of(name)
            if (setting("EXPORT") == "yes") export(set)
            else if (realModel) run(set, config(), null) else StandIn(set).use { run(set, it.config, it) }
        }
        if (setting("EXPORT") == "yes") return
        val report = buildJsonObject {
            put("provider", if (realModel) "real" else "stand-in")
            put("route", if (realModel) config().route.name else "127.0.0.1")
            put("model", if (realModel) config().modelId else "stand-in")
            put("runs", JsonArray(runs.filterIsInstance<JsonObject>()))
        }
        out.mkdirs()
        File(out, if (realModel) "report-real.json" else "report.json")
            .writeText(json.encodeToString(JsonElement.serializer(), report) + "\n")
    }

    /** For a check by hand on a phone. Unreadable photos are last in every set, so the numbers still match the key. */
    private fun export(set: PhotoBenchmarkSet) {
        val dir = File(out, "photos-${set.name}").apply { deleteRecursively(); mkdirs() }
        set.photos.dropLast(set.unavailable.size).forEachIndexed { i, shot ->
            File(dir, "photo-%03d.png".format(java.util.Locale.US, i + 1)).writeBytes(PhotoBenchmarkSet.draw(shot))
        }
        File(dir, "question.txt").writeText(set.message + "\n")
        File(dir, "key.json").writeText(json.encodeToString(JsonElement.serializer(), JsonObject(mapOf(set.name to set.key()))))
    }

    private fun config(): RelayConfig {
        val route = when (setting("ROUTE")) {
            "openai" -> ProviderRoute.GEMINI_HYDROGEN_RELAY
            "anthropic" -> ProviderRoute.ANTHROPIC_MESSAGES
            "google" -> ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
            else -> error("Set the route to openai, anthropic or google.")
        }
        return RelayConfig(route = route, baseUrl = setting("BASE_URL").orEmpty(), modelId = requireNotNull(setting("MODEL")))
    }

    /** Counts what each request really carried, and stops a real run before it passes its request limit. */
    private class Counter(private val backend: ChatBackend, private val grids: File, private val limit: Int) : ChatBackend by backend {
        val requests = AtomicInteger()
        val images = mutableListOf<Int>()
        val active = AtomicInteger()
        val mostActive = AtomicInteger()
        var mostGrids = 0
        var mostGridBytes = 0L

        /** A send the app stopped while preparing it never reached the service. */
        fun forgetStoppedSend() {
            requests.decrementAndGet()
            images.removeAt(images.lastIndex)
        }

        override suspend fun sendChat(request: ChatDispatchRequest, config: RelayConfig, bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit): ChatDispatchResult {
            check(requests.incrementAndGet() <= limit) { "The benchmark's request limit of $limit was reached." }
            mostActive.accumulateAndGet(active.incrementAndGet(), ::maxOf)
            val files = grids.listFiles().orEmpty()
            mostGrids = maxOf(mostGrids, files.size)
            mostGridBytes = maxOf(mostGridBytes, files.sumOf { it.length() })
            images += request.messages.last { it.role == MessageRole.USER }.attachments.count { it.id !in request.omittedAttachmentIds }
            try {
                return backend.sendChat(request, config, bearerToken, onStreamDelta)
            } finally {
                active.decrementAndGet()
            }
        }
    }

    private fun waitFor(what: String, minutes: Long = 2, done: () -> Boolean) {
        val end = System.nanoTime() + minutes * 60_000_000_000L
        while (!done()) {
            check(System.nanoTime() < end) { "Timed out waiting for $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    private fun run(set: PhotoBenchmarkSet, config: RelayConfig, standIn: StandIn?): JsonObject {
        val app = RuntimeEnvironment.getApplication()
        val root = folder.newFolder()
        val attachments = File(root, "attachments")
        val grids = File(root, "grids")
        val storage = LocalAttachmentStorage(attachments)
        val loader = AndroidContentImagePayloadLoader(app)
        val counter = Counter(RoutingChatBackend(HttpGeminiHydrogenRelayBackend(imageLoader = loader),
            HttpGoogleAiStudioBackend(imageLoader = loader), HttpAnthropicMessagesBackend(imageLoader = loader)),
            grids, setting("MAX_REQUESTS")?.toInt() ?: 100)
        val vm = ChatViewModel(FileConversationStore(File(root, "chats")), object : RelayConfigStore {
            override fun loadConfig() = config
            override fun saveConfig(config: RelayConfig) = Unit
        }, InMemoryRelayCredentialStore().apply { setting("KEY")?.takeIf { realModel }?.let { setToken(config, it) } },
            counter, onDeleteLocalAttachment = { storage.deleteIfOwned(it) },
            imageSheetComposer = AndroidImageSheetComposer(app, grids))
        val started = System.nanoTime()
        try {
            waitFor("the chat") { !vm.uiState.value.isLoading }

            // Picked: the pile, one repeat, one address the app must refuse, one oversize file and one not downloaded.
            fun uri(name: Any) = "content://orbit.benchmark/$name"
            val offered = set.photos.indices.map { uri(it) }.toMutableList()
            offered.add(5, uri("offline"))
            offered.add(1, uri("oversize"))
            offered += listOf(uri(0), "file:///sdcard/private.png")
            val shared = ShareIntentParser.parse(ShareIntentParser.ACTION_SEND_MULTIPLE, "image/*", null, null, offered)!!
            assertEquals(set.photos.size + 2, shared.imageUris.size)
            val reasons = mutableListOf<String>()
            vm.receiveShare(shared) { index ->
                val name = shared.imageUris[index].substringAfterLast('/')
                val result = when (name) {
                    "oversize" -> storage.importFromStream(name, "image/png", 21L * 1024 * 1024) { error("Never opened") }
                    "offline" -> storage.importFromStream(name, "image/png") { throw FileNotFoundException("Not downloaded") }
                    else -> storage.importFromStream("$name.png", "image/png") {
                        val number = name.toInt() + 1
                        if (number == set.damaged) "not an image".byteInputStream()
                        else PhotoBenchmarkSet.draw(set.photos[number - 1]).inputStream()
                    }
                }
                if (result is AttachmentImportResult.Failure) reasons += name
                result
            }
            waitFor("the copies") { !vm.uiState.value.importingPhotos }
            val copied = vm.uiState.value.stagedAttachments
            assertEquals(set.photos.size, copied.size)
            assertEquals(set.photos.indices.map { "$it.png" }, copied.map { it.displayName })
            assertEquals(listOf("oversize", "offline"), reasons)
            set.deleted?.let { assertTrue(resolveLocalAttachmentFile(copied[it - 1].localUri)!!.delete()) }

            vm.updateDraft(set.message)
            vm.sendMessage()
            var planned = 1
            fun settle() {
                vm.uiState.value.photoJobPrompt?.let { planned = it.review.requests; vm.confirmPhotoJob(it) }
                waitFor("the answer", minutes = 30) { !vm.uiState.value.isSending && !vm.uiState.value.isLoading }
            }
            settle()
            // In a small pile the app sends nothing until the damaged photo, named in the error, is taken out.
            fun chat() = vm.uiState.value.activeConversation!!.messages
            val stopped = chat().last().error?.userMessage?.contains("\"${set.damaged - 1}.png\"") == true
            if (stopped) {
                standIn?.let { assertEquals("Nothing was sent", 0, it.requests.get()) }
                counter.forgetStoppedSend()
                vm.startEditingMessage(chat().last { it.role == MessageRole.USER }.id)
                vm.removeStagedAttachment(copied[set.damaged - 1].id)
                vm.sendMessage()
                settle()
            }

            val messages = chat()
            val reply = messages.last { it.role == MessageRole.ASSISTANT }
            val question = messages.last { it.role == MessageRole.USER }
            val answered = reply.status == MessageStatus.COMPLETED && reply.content.isNotBlank()

            // Reopen from disk: same numbers, and each cited number opens the exact picture it had when attached.
            var reopened = false
            waitFor("the saved chat") {
                runBlocking { FileConversationStore(File(root, "chats")).loadConversations() }
                    .any { saved -> saved.messages.any { it.id == reply.id && it.status == reply.status && it.content == reply.content } }
                    .also { reopened = it }
            }
            val saved = runBlocking { FileConversationStore(File(root, "chats")).loadConversations() }
                .first { chat -> chat.messages.any { it.id == reply.id } }
            assertEquals(question.attachments.map { it.id }, saved.messages.last { it.role == MessageRole.USER }.attachments.map { it.id })
            if (answered) {
                val sources = answerPhotos(saved.id, saved.messages, saved.messages.indexOfFirst { it.id == reply.id })!!.photos
                sources.forEachIndexed { i, photo ->
                    val file = resolveLocalAttachmentFile(photo.localUri)
                    if (i + 1 == set.deleted) assertEquals(null, file)
                    else if (i + 1 != set.damaged) assertArrayEquals("photo ${i + 1}", PhotoBenchmarkSet.draw(set.photos[i]), file!!.readBytes())
                }
            }
            val reported = reply.photoCoverage?.missing.orEmpty()
            val removed = set.photos.size - question.attachments.size

            if (standIn != null) {
                standIn.failure.get()?.let { throw AssertionError("The stand-in service failed", it) }
                assertTrue("${reply.status} ${reply.error?.userMessage}", answered)
                // Every readable photo arrived in readable detail, under its own number, and none was invented.
                val readable = (1..set.photos.size - set.unavailable.size).toList()
                assertEquals(readable.associateWith { set.photos[it - 1].strip }, standIn.detailed.toSortedMap())
                assertEquals(set.unavailable.drop(removed), reported)
                assertEquals(emptyList<Int>(), reply.photoCoverage?.overviewOnly.orEmpty())
                assertEquals(planned, standIn.requests.get())
                assertEquals(planned, counter.requests.get())
                val cap = ImageLimits.batchCap(config)
                assertTrue(counter.images.max() <= cap)
                assertTrue(counter.mostGrids <= cap)
                assertEquals("One request at a time", 1, counter.mostActive.get())
            }
            assertTrue("Temporary grids are gone", grids.listFiles().orEmpty().isEmpty())

            return buildJsonObject {
                put("set", set.name)
                put("key", set.key())
                put("answer", if (answered) reply.content else "")
                put("error", reply.error?.category?.name?.let(::JsonPrimitive) ?: JsonNull)
                put("counts", buildJsonObject {
                    put("picked", offered.size)
                    put("repeated", 1)
                    put("refused", shared.droppedItems)
                    put("too_large", 1)
                    put("could_not_open", 1)
                    put("copied", copied.size)
                    put("removed_after_block", removed)
                    put("stopped_before_sending", stopped)
                    // A real service never says which photos it read, so this stays unknown for one.
                    put("read_in_detail", standIn?.detailed?.size?.let(::JsonPrimitive) ?: JsonNull)
                    put("reported_missing", JsonArray(reported.map(::JsonPrimitive)))
                    put("planned_requests", planned)
                    put("requests", counter.requests.get())
                    put("most_images_in_a_request", counter.images.maxOrNull() ?: 0)
                    put("most_requests_at_once", counter.mostActive.get())
                    put("most_temporary_grids", counter.mostGrids)
                    put("most_temporary_grid_bytes", counter.mostGridBytes)
                    put("largest_request_bytes", standIn?.largest?.get()?.let(::JsonPrimitive) ?: JsonNull)
                    put("answered", answered)
                    put("saved_and_reopened", reopened)
                })
                put("estimated_usd_nanos", reply.spend.mapNotNull { it.estimatedNanoUsd }.takeIf { it.isNotEmpty() }?.sum()
                    ?.let(::JsonPrimitive) ?: JsonNull)
                put("seconds_on_this_computer", (System.nanoTime() - started) / 1_000_000_000)
            }
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    /** An OpenAI-compatible service on this computer that only reports pictures whose pixels it was sent. */
    private class StandIn(private val set: PhotoBenchmarkSet) : AutoCloseable {
        val requests = AtomicInteger()
        val largest = AtomicInteger()
        val failure = AtomicReference<Throwable?>()
        /** Photo number to the picture read from it, from requests that show every photo at a readable size. */
        val detailed = java.util.concurrent.ConcurrentHashMap<Int, Int>()
        private val shots = set.photos.associateBy { it.strip }
        private val threads = Executors.newCachedThreadPool { Thread(it, "photo-benchmark").apply { isDaemon = true } }
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = threads
            createContext("/") { exchange ->
                val body = exchange.requestBody.use { it.readBytes() }
                val (type, reply) = try {
                    if (exchange.requestMethod == "GET") "application/json" to """{"object":"list","data":[{"id":"stand-in","object":"model"}]}"""
                    else answer(body)
                } catch (error: Throwable) {
                    failure.compareAndSet(null, error)
                    "application/json" to "{}"
                }
                val bytes = reply.toByteArray()
                exchange.responseHeaders.add("Content-Type", type)
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            start()
        }
        // The first small pile uses grids; the second sends each photo alone, where a damaged one stops the send.
        val config = RelayConfig(baseUrl = "http://127.0.0.1:${server.address.port}/v1", modelId = "stand-in",
            maxImagesPerRequest = if (set.name == "10-b") 20 else 8)

        private fun answer(body: ByteArray): Pair<String, String> {
            requests.incrementAndGet()
            largest.accumulateAndGet(body.size, ::maxOf)
            val root = Json.parseToJsonElement(body.toString(Charsets.UTF_8)).jsonObject
            val parts = root.getValue("messages").jsonArray.last { it.jsonObject["role"]?.jsonPrimitive?.content == "user" }
                .jsonObject.getValue("content").jsonArray.map { it.jsonObject }
            val text = parts.mapNotNull { it["text"]?.jsonPrimitive?.contentOrNull }.joinToString("\n")
            var label: IntRange? = null
            val seen = sortedMapOf<Int, Int>()
            for (part in parts) {
                part["text"]?.jsonPrimitive?.contentOrNull?.let { words ->
                    label = Regex("""Photos? (\d+)(?: to (\d+))?:""").matchEntire(words)?.let { match ->
                        match.groupValues[1].toInt()..(match.groupValues[2].ifEmpty { match.groupValues[1] }).toInt()
                    }
                }
                val url = part["image_url"]?.jsonObject?.get("url")?.jsonPrimitive?.content ?: continue
                val numbers = requireNotNull(label) { "An image came without its photo number" }
                val bytes = Base64.getDecoder().decode(url.substringAfter("base64,"))
                val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "An image could not be decoded" }
                try {
                    val count = numbers.count()
                    // Past four tiles a grid is only an overview.
                    numbers.forEachIndexed { i, number ->
                        if (count <= 4) PhotoBenchmarkSet.readStrip(image, i, count)?.let { seen[number] = it }
                    }
                } finally {
                    image.recycle()
                }
                label = null
            }
            val reading = text.contains("Don't answer my message yet.")
            val fromNotes = Regex("""Photo (\d+): \[strip (\d+)]""").findAll(text)
                .associate { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
            // The answer uses notes for a set read in parts, and its own images otherwise.
            val known = if (reading || fromNotes.isEmpty()) seen else fromNotes
            if (reading || fromNotes.isEmpty()) detailed += seen
            val reply = if (reading) known.entries.joinToString("\n") { "Photo ${it.key}: [strip ${it.value}]" }
                else set.answerFrom(known.mapValues { shots.getValue(it.value) })
            fun choice(name: String, finish: String?) = buildJsonObject {
                put("id", "stand-in")
                put("choices", JsonArray(listOf(buildJsonObject {
                    put("index", 0)
                    put(name, buildJsonObject { put("role", "assistant"); if (finish == null || name == "message") put("content", reply) })
                    put("finish_reason", finish?.let(::JsonPrimitive) ?: JsonNull)
                })))
            }
            return if (root["stream"]?.jsonPrimitive?.content == "true")
                "text/event-stream" to "data: ${choice("delta", null)}\n\ndata: ${choice("delta", "stop")}\n\ndata: [DONE]\n\n"
            else "application/json" to choice("message", "stop").toString()
        }

        override fun close() {
            server.stop(0)
            threads.shutdownNow()
        }
    }
}
