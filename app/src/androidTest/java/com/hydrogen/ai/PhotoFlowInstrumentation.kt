package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import com.hydrogen.ai.data.FileChatDraftStore
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.SharedPrefsAppVersionStore
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.data.StoredChatDraft
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatConnectionPreference
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PhotoReadingPlan
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The large photo set flow, end to end on a disposable debug emulator: 40 staged photos on a connection that takes 8
 * per message. Pagoda talks to a keyless fake OpenAI-compatible server on this device's loopback, so no real service
 * or key is involved. It checks, through the real UI:
 * 1. the tray says the photos will be read in parts;
 * 2. after Send, the reply shows "Reading photos 1 to 20 of 40", then "21 to 40", with a progress bar that moves;
 * 3. Stop during the second part, then Retry, reads only the second part again, then shows the answer;
 * 4. no request carries more than 8 images, and the answer request carries the notes from both parts.
 *
 * Run it with `gradlew :app:photoFlowDeviceTest` (see docs/BUILDING.md). The Gradle task clears the debug app's data
 * first, and only on an emulator. Receipt: files/photo-flow.json in the debug app.
 */
class PhotoFlowInstrumentation : Instrumentation() {
    private var disposable = false
    private var scenario = SCENARIO_RETRY

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        scenario = arguments?.getString("scenario") ?: SCENARIO_RETRY
        start()
    }

    private fun nodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        if (root == null) return emptyList()
        // Before clearCache(), a reused node can still report the first part after the next one starts.
        if (Build.VERSION.SDK_INT < 34 && !root.refresh()) return emptyList()
        val list = mutableListOf(root)
        for (index in 0 until root.childCount) list += nodes(root.getChild(index))
        return list
    }

    private fun screen(): List<AccessibilityNodeInfo> {
        if (Build.VERSION.SDK_INT >= 34) uiAutomation.clearCache()
        return nodes(uiAutomation.rootInActiveWindow)
    }

    private fun AccessibilityNodeInfo.said(): String =
        listOfNotNull(text?.toString(), contentDescription?.toString()).joinToString(" | ")

    /** Saves what is on screen, for reading after a failure. */
    private fun capture(name: String) {
        runCatching {
            File(targetContext.filesDir, "photo-flow-$name-nodes.txt").writeText(screen().joinToString("\n") {
                "${it.className}\tvisible=${it.isVisibleToUser}\trange=${it.rangeInfo?.current}\t${it.text}\t${it.contentDescription}"
            })
            uiAutomation.takeScreenshot()?.let { shot ->
                File(targetContext.filesDir, "photo-flow-$name.png").outputStream().use {
                    shot.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                shot.recycle()
            }
        }
    }

    private fun waitFor(
        what: String,
        timeoutMs: Long = 20_000,
        find: (List<AccessibilityNodeInfo>) -> AccessibilityNodeInfo?
    ): AccessibilityNodeInfo {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            find(screen())?.let { return it }
            Thread.sleep(100)
        }
        capture("timeout")
        throw IllegalStateException("Timed out waiting for $what")
    }

    private fun waitUntil(what: String, timeoutMs: Long = 20_000, done: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (done()) return
            Thread.sleep(100)
        }
        capture("timeout")
        throw IllegalStateException("Timed out waiting for $what")
    }

    private fun click(node: AccessibilityNodeInfo, what: String) {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        check(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Could not press $what" }
        // No waitForIdleSync here: the reading spinner keeps the main thread busy drawing frames.
        Thread.sleep(300)
    }

    private fun reviewPhotos(accept: Boolean) {
        val title = targetContext.getString(R.string.photo_job_title)
        val choice = targetContext.getString(if (accept) R.string.photo_job_send else R.string.photo_job_not_now)
        waitFor(title) { all -> all.firstOrNull { it.text?.toString() == title } }
        click(waitFor(choice) { all -> all.firstOrNull { it.text?.toString() == choice } }, choice)
    }

    private fun swatch(dir: File, index: Int): AttachmentManifestItem {
        val file = File(dir, "photo-flow-%02d.png".format(index))
        val bitmap = Bitmap.createBitmap(160, 120, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.HSVToColor(floatArrayOf(index * 9f, 0.8f, 0.9f)))
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
        return AttachmentManifestItem("photo-flow-$index", file.name, "image/png", file.length(), file.toURI().toString())
    }

    override fun onStart() {
        super.onStart()
        val report = Bundle()
        var activity: Activity? = null
        val fake = FakeProvider()
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                "This test requires disposableSynthetic=true on a disposable debug emulator"
            }
            check(scenario == SCENARIO_RETRY || scenario == SCENARIO_CANCEL) { "Unknown scenario: $scenario" }
            val total = 40
            val cap = 8
            val rounds = PhotoReadingPlan.rounds(total, cap)
            check(rounds == listOf(0..19, 20..39)) { "Expected two parts of 20, got $rounds" }

            // Synthetic setup: a keyless connection to the fake server that takes 8 photos per message, one saved
            // chat, and 40 photos staged in its composer.
            val config = RelayConfig(
                route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
                baseUrl = fake.baseUrl,
                modelId = "synthetic-photos",
                maxImagesPerRequest = cap,
                streamingEnabled = false
            )
            SharedPrefsRelayConfigStore(targetContext).saveConfig(config)
            val chat = Conversation(
                "photo-flow", "Synthetic photo flow", 1L, 2L, modelId = config.modelId,
                preferredConnection = checkNotNull(ChatConnectionPreference.capture(config)),
                messages = listOf(
                    ChatMessage("q0", "q0", MessageRole.USER, "Synthetic earlier question", 1L),
                    ChatMessage("a0", "q0", MessageRole.ASSISTANT, "Synthetic earlier answer", 2L)
                )
            )
            runBlocking {
                FileConversationStore(File(targetContext.filesDir, "hydrogen_chats")).saveConversations(listOf(chat))
            }
            val photoDir = File(targetContext.filesDir, "hydrogen_attachments").apply { check(isDirectory || mkdirs()) }
            val photos = (1..total).map { swatch(photoDir, it) }
            runBlocking {
                FileChatDraftStore(targetContext.filesDir).save(
                    mapOf(chat.id to StoredChatDraft("Sort these swatches by color.", photos))
                )
            }
            // Hold the first part, and the first try of the second part, until the test has looked at the screen.
            val firstPart = CountDownLatch(1)
            val secondPartFirstTry = CountDownLatch(1)
            fake.holds[Kind.PART_1] = firstPart
            fake.holds[Kind.PART_2] = secondPartFirstTry

            declineUpdateChecks(targetContext)
            // Seeded history opens the sheet on the first run. A repeat may have dismissed it already.
            val expectUpdate = SharedPrefsAppVersionStore(targetContext).lastSeenVersion() < BuildConfig.VERSION_CODE
            activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            waitForIdleSync()
            if (expectUpdate) {
                val label = targetContext.getString(R.string.ui_start_chatting)
                val startChatting = waitFor(label) { all -> all.firstOrNull { it.isVisibleToUser && it.text?.toString() == label } }
                capture("whats-new")
                click(startChatting, label)
            }

            // 1. The tray explains the parts before anything is sent.
            val trayText = PhotoReadingPlan.trayText(total, cap, rounds.size)
            waitFor("the tray text \"$trayText\"") { all -> all.firstOrNull { it.text?.toString() == trayText } }
            capture("tray")
            check(fake.seen.none { it.kind != Kind.MODELS }) { "Something was sent before Send was pressed" }

            // Declining the review must keep both the draft and the tray, without starting a request.
            fun send() = click(waitFor("Send") { all ->
                all.firstOrNull { it.contentDescription?.toString() == "Send message" }
            }, "Send")
            send()
            reviewPhotos(accept = false)
            waitFor("original photo draft") { all ->
                all.firstOrNull { it.isEditable && it.text?.toString() == "Sort these swatches by color." }
            }
            waitFor("original tray") { all -> all.firstOrNull { it.text?.toString() == trayText } }
            check(fake.seen.none { it.kind != Kind.MODELS }) { "A photo left before confirmation" }

            // 2. Send: the reply shows which photos are being read, with a progress bar.
            send()
            reviewPhotos(accept = true)
            waitFor("the first part's label") { all ->
                all.firstOrNull { it.contentDescription?.toString() == "Pagoda is reading photos 1 to 20 of 40" }
            }
            val firstBar = waitFor("the progress bar") { all ->
                all.firstOrNull { it.contentDescription?.toString() == PROGRESS_LABEL && it.rangeInfo != null }
            }
            val firstProgress = firstBar.rangeInfo.current
            check(firstProgress < 0.25f) { "The bar should start near empty, was $firstProgress" }
            waitUntil("the first part's request") { fake.count(Kind.PART_1) == 1 }
            capture("part-1")

            if (scenario == SCENARIO_CANCEL) {
                stopDuringFirstPartAndLeave(fake, firstPart)
                fake.failure.get()?.let { throw IllegalStateException("Fake server failed", it) }
                val receipt = buildJsonObject {
                    put("photos", total)
                    put("perRequest", cap)
                    put("stoppedIn", "part 1 of ${rounds.size}")
                    put("requests", JsonArray(fake.seen.filter { it.kind != Kind.MODELS }.map { seen ->
                        buildJsonObject { put("kind", seen.kind.name); put("images", seen.images) }
                    }))
                    put("passed", true)
                }
                File(targetContext.filesDir, "photo-cancel.json").writeText(receipt.toString())
                report.putString("stream", "ORBIT_PHOTO_CANCEL_PASS: stopped during part 1 of ${rounds.size} with " +
                    "$total photos; no later part or answer was requested, and Retry stayed available\n")
                finish(Activity.RESULT_OK, report)
                return
            }

            firstPart.countDown()
            waitFor("the second part's label") { all ->
                all.firstOrNull { it.contentDescription?.toString() == "Pagoda is reading photos 21 to 40 of 40" }
            }
            waitFor("the bar at half way", timeoutMs = 5_000) { all ->
                all.firstOrNull {
                    it.contentDescription?.toString() == PROGRESS_LABEL && (it.rangeInfo?.current ?: 0f) >= 0.45f
                }
            }
            waitUntil("the second part's request") { fake.count(Kind.PART_2) == 1 }
            capture("part-2")

            // 3. Stop while the second part is out, then Retry.
            click(waitFor("Stop") { all -> all.firstOrNull { it.contentDescription?.toString() == "Stop reply" } }, "Stop")
            val retry = waitFor("Retry after stopping") { all -> all.firstOrNull { it.text?.toString() == "Try again" } }
            check(screen().none { it.contentDescription?.toString()?.startsWith("Pagoda is reading photos") == true }) {
                "The reading label stayed after Stop"
            }
            capture("stopped")
            check(fake.count(Kind.ANSWER) == 0) { "The answer was asked for although reading was stopped" }
            // Let the second part through from now on, and free the held first try.
            fake.holds.remove(Kind.PART_2)
            secondPartFirstTry.countDown()

            click(retry, "Retry")
            reviewPhotos(accept = true)
            val answer = waitFor("the answer", timeoutMs = 30_000) { all ->
                all.firstOrNull { it.said().contains(ANSWER_TEXT) }
            }
            capture("answer")
            check(answer.isVisibleToUser) { "The answer isn't visible" }

            // 4. What the fake server saw.
            fake.failure.get()?.let { throw IllegalStateException("Fake server failed", it) }
            val chats = fake.seen.filter { it.kind != Kind.MODELS }
            check(fake.count(Kind.PART_1) == 1) { "The first part was read ${fake.count(Kind.PART_1)} times; Retry must reuse it" }
            check(fake.count(Kind.PART_2) == 2) { "The second part was read ${fake.count(Kind.PART_2)} times, expected 2" }
            check(fake.count(Kind.ANSWER) == 1) { "The answer was asked for ${fake.count(Kind.ANSWER)} times" }
            check(chats.all { it.images in 1..cap || it.kind == Kind.OTHER }) {
                "A request went over $cap images: ${chats.map { "${it.kind}=${it.images}" }}"
            }
            val answerBody = fake.seen.single { it.kind == Kind.ANSWER }.text
            for (note in listOf("PART_ONE_NOTE_1:", "PART_ONE_NOTE_20:", "PART_TWO_NOTE_21:", "PART_TWO_NOTE_40:")) {
                check(answerBody.contains(note)) { "The answer request is missing $note" }
            }
            check(chats.none { it.authorized }) { "A request carried a key to the fake server" }

            val receipt = buildJsonObject {
                put("photos", total)
                put("perRequest", cap)
                put("trayText", trayText)
                put("firstProgress", firstProgress.toDouble())
                put("requests", JsonArray(chats.map { seen ->
                    buildJsonObject { put("kind", seen.kind.name); put("images", seen.images) }
                }))
                put("passed", true)
            }
            File(targetContext.filesDir, "photo-flow.json").writeText(receipt.toString())
            report.putString("stream", "ORBIT_PHOTO_FLOW_PASS: tray, part labels, progress bar, stop and retry " +
                "without rereading part 1, answer shown; requests=${chats.map { "${it.kind}:${it.images}" }}\n")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            capture("failure")
            val marker = if (scenario == SCENARIO_CANCEL) "ORBIT_PHOTO_CANCEL_FAIL" else "ORBIT_PHOTO_FLOW_FAIL"
            report.putString("stream", "$marker: ${failure.message}\n${failure.stackTraceToString()}\n" +
                "Seen by the fake server: ${fake.seen.map { "${it.kind}:${it.images}" }}\n")
            finish(Activity.RESULT_CANCELED, report)
        } finally {
            fake.close()
            activity?.let { runOnMainSync { it.finish() } }
        }
    }

    /**
     * Stop while the first part is out, then leave it. Nothing may read the second part or ask for the answer after
     * Stop, and Retry must still be offered. The held first try is released only after Stop, so its reply has no
     * connection to land on.
     */
    private fun stopDuringFirstPartAndLeave(fake: FakeProvider, firstPart: CountDownLatch) {
        click(waitFor("Stop") { all -> all.firstOrNull { it.contentDescription?.toString() == "Stop reply" } }, "Stop")
        waitFor("Retry after stopping") { all -> all.firstOrNull { it.text?.toString() == "Try again" } }
        check(screen().none { it.contentDescription?.toString()?.startsWith("Pagoda is reading photos") == true }) {
            "The reading label stayed after Stop"
        }
        check(screen().none { it.contentDescription?.toString() == PROGRESS_LABEL }) {
            "The progress bar stayed after Stop"
        }
        capture("cancelled")
        firstPart.countDown()
        // A background reader would show up within a few seconds; give it that long.
        Thread.sleep(4_000)
        check(fake.count(Kind.PART_1) == 1) { "The first part was read ${fake.count(Kind.PART_1)} times" }
        check(fake.count(Kind.PART_2) == 0) { "The second part was read after Stop" }
        check(fake.count(Kind.ANSWER) == 0) { "The answer was asked for after Stop" }
        check(screen().none { it.said().contains(ANSWER_TEXT) }) { "An answer appeared after Stop" }
        check(screen().any { it.text?.toString() == "Try again" }) { "Retry went away without a retry" }
        capture("cancelled-later")
    }

    enum class Kind { MODELS, PART_1, PART_2, ANSWER, OTHER }

    /** One request the fake server answered. */
    class Seen(val kind: Kind, val images: Int, val text: String, val authorized: Boolean)

    /**
     * A small OpenAI-compatible chat server on 127.0.0.1 with no keys. It tells the reading parts and the answer
     * apart by their text, can hold a kind of request until the test releases it, and answers each with fixed text.
     */
    private class FakeProvider : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val seen = CopyOnWriteArrayList<Seen>()
        val holds = ConcurrentHashMap<Kind, CountDownLatch>()
        val failure = AtomicReference<Throwable?>()
        private val peers = CopyOnWriteArrayList<Thread>()
        private val acceptor = thread(isDaemon = true, name = "orbit-photo-flow-fake") {
            while (!server.isClosed) {
                val peer = try { server.accept() } catch (_: IOException) { break }
                peers += thread(isDaemon = true, name = "orbit-photo-flow-peer") { serve(peer) }
            }
        }

        val baseUrl: String get() = "http://127.0.0.1:${server.localPort}/v1"

        fun count(kind: Kind): Int = seen.count { it.kind == kind }

        private fun readLine(input: InputStream): String {
            val bytes = ByteArrayOutputStream()
            while (true) {
                val next = input.read()
                check(next >= 0 && bytes.size() < 16_384) { "Bad request line" }
                if (next == '\n'.code) break
                if (next != '\r'.code) bytes.write(next)
            }
            return bytes.toString("US-ASCII")
        }

        private fun readExactly(input: InputStream, count: Int): ByteArray {
            check(count in 0..MAX_BODY) { "Body too large: $count" }
            val body = ByteArray(count)
            var read = 0
            while (read < count) {
                val n = input.read(body, read, count - read)
                check(n > 0) { "Body ended early" }
                read += n
            }
            return body
        }

        private fun serve(peer: Socket) {
            try {
                peer.use { socket ->
                    socket.soTimeout = 90_000
                    val input = socket.getInputStream().buffered()
                    val requestLine = readLine(input)
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = readLine(input)
                        if (line.isEmpty()) break
                        check(headers.size < 64) { "Too many headers" }
                        headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':').trim()
                    }
                    val body = when {
                        headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> {
                            val out = ByteArrayOutputStream()
                            while (true) {
                                val size = readLine(input).substringBefore(';').trim().toInt(16)
                                if (size == 0) { readLine(input); break }
                                out.write(readExactly(input, size))
                                readLine(input)
                                check(out.size() <= MAX_BODY) { "Body too large" }
                            }
                            out.toByteArray()
                        }
                        else -> readExactly(input, headers["content-length"]?.toIntOrNull() ?: 0)
                    }
                    val authorized = headers["authorization"] != null || headers["x-api-key"] != null
                    val output = socket.getOutputStream()
                    if (requestLine.startsWith("GET ")) {
                        seen += Seen(Kind.MODELS, 0, requestLine, authorized)
                        val models = """{"object":"list","data":[{"id":"synthetic-photos","object":"model"}]}"""
                        respond(output, 200, "application/json", models)
                        return
                    }
                    check(requestLine.startsWith("POST ") && requestLine.contains("/chat/completions")) {
                        "Unexpected request: $requestLine"
                    }
                    val json = kotlinx.serialization.json.Json.parseToJsonElement(body.toString(Charsets.UTF_8)).jsonObject
                    val texts = mutableListOf<String>()
                    var images = 0
                    for (message in json["messages"]?.jsonArray.orEmpty()) {
                        when (val content = message.jsonObject["content"]) {
                            is JsonPrimitive -> content.contentOrNull?.let(texts::add)
                            is JsonArray -> for (part in content) {
                                val obj = part as? JsonObject ?: continue
                                when (obj["type"]?.jsonPrimitive?.contentOrNull) {
                                    "text" -> obj["text"]?.jsonPrimitive?.contentOrNull?.let(texts::add)
                                    "image_url" -> images++
                                }
                            }
                            else -> Unit
                        }
                    }
                    val text = texts.joinToString("\n")
                    val kind = when {
                        text.contains("This part has photos 1 to 20.") -> Kind.PART_1
                        text.contains("This part has photos 21 to 40.") -> Kind.PART_2
                        text.contains("[Pagoda note:") -> Kind.ANSWER
                        else -> Kind.OTHER
                    }
                    seen += Seen(kind, images, text, authorized)
                    holds[kind]?.await(60, TimeUnit.SECONDS)
                    val reply = when (kind) {
                        Kind.PART_1 -> (1..20).joinToString("\n") { "Photo $it: PART_ONE_NOTE_$it: a colored swatch." }
                        Kind.PART_2 -> (21..40).joinToString("\n") { "Photo $it: PART_TWO_NOTE_$it: a colored swatch." }
                        Kind.ANSWER -> "$ANSWER_TEXT: the 40 swatches run from red through green to blue."
                        else -> "Synthetic reply."
                    }
                    val stream = json["stream"]?.jsonPrimitive?.contentOrNull == "true"
                    if (stream) {
                        val delta = buildJsonObject {
                            put("choices", JsonArray(listOf(buildJsonObject {
                                put("index", 0)
                                put("delta", buildJsonObject { put("content", reply) })
                            })))
                        }
                        val done = buildJsonObject {
                            put("choices", JsonArray(listOf(buildJsonObject {
                                put("index", 0)
                                put("delta", buildJsonObject {})
                                put("finish_reason", "stop")
                            })))
                        }
                        respond(output, 200, "text/event-stream", "data: $delta\n\ndata: $done\n\ndata: [DONE]\n\n")
                    } else {
                        val completion = buildJsonObject {
                            put("id", "synthetic-${seen.size}")
                            put("object", "chat.completion")
                            put("model", "synthetic-photos")
                            put("choices", JsonArray(listOf(buildJsonObject {
                                put("index", 0)
                                put("message", buildJsonObject { put("role", "assistant"); put("content", reply) })
                                put("finish_reason", "stop")
                            })))
                        }
                        respond(output, 200, "application/json", completion.toString())
                    }
                }
            } catch (_: IOException) {
                // The app closed the connection, as Stop does. Nothing to answer.
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
            }
        }

        private fun respond(output: java.io.OutputStream, status: Int, type: String, body: String) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            output.write(("HTTP/1.1 $status OK\r\nContent-Type: $type; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
            output.write(bytes)
            output.flush()
        }

        override fun close() {
            holds.values.forEach { it.countDown() }
            runCatching { server.close() }
            acceptor.join(2_000)
            peers.forEach { it.join(2_000) }
        }

        companion object {
            const val MAX_BODY = 64 * 1024 * 1024
        }
    }

    companion object {
        /** Matches PHOTO_READING_PROGRESS_LABEL in ChatScreen.kt. */
        const val PROGRESS_LABEL = "Photo reading progress"
        const val ANSWER_TEXT = "SYNTHETIC_PHOTO_ANSWER"
        /** The default: read all 40 photos, stop once, retry, and get the answer. */
        const val SCENARIO_RETRY = "retry"
        /** Stop during part 1 and leave it: nothing else is read and no answer is asked for. */
        const val SCENARIO_CANCEL = "cancel"
    }
}
