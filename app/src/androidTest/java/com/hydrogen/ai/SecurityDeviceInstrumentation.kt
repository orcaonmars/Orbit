package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.view.accessibility.AccessibilityNodeInfo
import com.hydrogen.ai.data.DocumentImportResult
import com.hydrogen.ai.data.DocumentImporter
import com.hydrogen.ai.data.FileConversationStore
import com.hydrogen.ai.data.LocalAttachmentStorage
import com.hydrogen.ai.data.SharedPrefsRelayConfigStore
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.Conversation
import com.hydrogen.ai.model.FileAttachPolicy
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.PdfTextExtractor
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.ShareIntentParser
import com.hydrogen.ai.network.ChatBackend
import com.hydrogen.ai.network.ChatDispatchRequest
import com.hydrogen.ai.network.ChatDispatchResult
import com.hydrogen.ai.network.HttpAnthropicMessagesBackend
import com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend
import com.hydrogen.ai.network.HttpGoogleAiStudioBackend
import com.hydrogen.ai.network.ModelListResult
import com.hydrogen.ai.network.RelayHealthResult
import com.hydrogen.ai.network.RoutingChatBackend
import com.hydrogen.ai.network.SecretRedactor
import com.hydrogen.ai.network.StreamDelta
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.Deflater
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Device checks for three security fixes, on a disposable debug emulator, with fake keys and a fake server on this
 * device's loopback only. No real service, key or file of the user's is involved.
 *
 * 1. FileProvider: another app can't make Pagoda read its own camera or document cache. The real provider is checked
 *    (not exported, refuses paths outside its two folders), the share guard refuses Pagoda's own authority in every
 *    spelling for both shipped app IDs, and a real share into the running app attaches another app's photo but not
 *    Pagoda's own cached files.
 * 2. Keys: when a server rejects a key and echoes it back, no failure leaving the real router carries it, for the
 *    OpenAI-compatible and Anthropic connections (chat with and without streaming, health check, model list) and for
 *    Google's model list. Google chat and health always go to Google's own address, so they stay covered by the JVM
 *    test (RoutingKeyRedactionTest) and are never called here.
 * 3. PDFs: a small file of many compressed parts that would expand past a gigabyte imports in bounded time with its
 *    first page's text and is marked partial; a file over 16 MB is read only up to 16 MB and marked partial; a
 *    20-page scanned PDF stages at most 8 page images.
 *
 * Run it with `gradlew :app:securityDeviceTest` (see docs/BUILDING.md). The Gradle task clears the debug app's data
 * first, and only on an emulator. Receipt: files/security-device.json in the debug app.
 */
class SecurityDeviceInstrumentation : Instrumentation() {
    private var disposable = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }

    /** One check's outcome; [notes] go into the receipt. */
    private class Outcome(val name: String) {
        val notes = linkedMapOf<String, String>()
        var error: Throwable? = null
        val passed: Boolean get() = error == null
    }

    override fun onStart() {
        super.onStart()
        val report = Bundle()
        val outcomes = mutableListOf<Outcome>()
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                "This test requires disposableSynthetic=true on a disposable debug emulator"
            }
            outcomes += runCheck("fileProviderCache") { ownCacheIsNotShareable(it) }
            outcomes += runCheck("keyRedaction") { echoedKeysStayHidden(it) }
            outcomes += runCheck("pdfImport") { pdfImportsStayBounded(it) }

            val receipt = buildJsonObject {
                put("sdk", Build.VERSION.SDK_INT)
                put("heapLimitMb", Runtime.getRuntime().maxMemory() / (1024 * 1024))
                put("checks", buildJsonArray {
                    for (outcome in outcomes) add(buildJsonObject {
                        put("name", outcome.name)
                        put("passed", outcome.passed)
                        outcome.error?.let { put("error", it.message ?: it.javaClass.simpleName) }
                        put("notes", JsonObject(outcome.notes.mapValues { JsonPrimitive(it.value) }))
                    })
                })
                put("passed", outcomes.all { it.passed })
            }
            File(targetContext.filesDir, "security-device.json").writeText(receipt.toString())
            val summary = outcomes.joinToString("\n") { outcome ->
                (if (outcome.passed) "PASS " else "FAIL ") + outcome.name +
                    (outcome.error?.let { ": ${it.message}\n${it.stackTraceToString()}" } ?: "")
            }
            if (outcomes.all { it.passed }) {
                report.putString("stream", "ORBIT_SECURITY_DEVICE_PASS\n$summary\nReceipt: $receipt\n")
                finish(Activity.RESULT_OK, report)
            } else {
                report.putString("stream", "ORBIT_SECURITY_DEVICE_FAIL\n$summary\nReceipt: $receipt\n")
                finish(Activity.RESULT_CANCELED, report)
            }
        } catch (failure: Throwable) {
            report.putString("stream", "ORBIT_SECURITY_DEVICE_FAIL: ${failure.message}\n${failure.stackTraceToString()}\n")
            finish(Activity.RESULT_CANCELED, report)
        }
    }

    private fun runCheck(name: String, body: (MutableMap<String, String>) -> Unit): Outcome {
        val outcome = Outcome(name)
        try {
            body(outcome.notes)
        } catch (failure: Throwable) {
            outcome.error = failure
            capture(name)
        }
        return outcome
    }

    // ---- 1. Pagoda's own FileProvider files can't be shared back into Pagoda ----

    private fun ownCacheIsNotShareable(notes: MutableMap<String, String>) {
        val pkg = targetContext.packageName
        val authority = "$pkg.fileprovider"
        @Suppress("DEPRECATION")
        val provider = checkNotNull(targetContext.packageManager.resolveContentProvider(authority, 0)) {
            "Pagoda's FileProvider $authority isn't installed"
        }
        check(!provider.exported) { "Pagoda's FileProvider is exported" }
        notes["provider"] = "$authority, exported=false"

        // Private files in the two shareable cache folders, reachable through Pagoda's real provider.
        val cameraFile = File(targetContext.cacheDir, "camera/orbit-security-private.jpg")
        val documentFile = File(targetContext.cacheDir, "documents/orbit-security-private.pdf")
        val probeFile = File(targetContext.filesDir, "orbit-security-probe.txt")
        try {
            writeJpeg(cameraFile, Color.RED)
            documentFile.parentFile?.mkdirs()
            documentFile.writeText("%PDF-1.4\n% ORBIT_PRIVATE_CACHE_MARKER\n%%EOF\n")
            probeFile.writeText("ORBIT_PRIVATE_FILES_MARKER")
            val cameraUri = Uri.parse("content://$authority/camera/${cameraFile.name}")
            val documentUri = Uri.parse("content://$authority/documents/${documentFile.name}")
            // The URIs are live: Pagoda itself can read them, so accepting one would really expose the file.
            check(readAll(cameraUri).contentEquals(cameraFile.readBytes())) { "The camera URI doesn't open the camera file" }
            check(readAll(documentUri).contentEquals(documentFile.readBytes())) { "The document URI doesn't open the PDF" }

            // The provider itself refuses anything outside cache/camera and cache/documents.
            for (escape in listOf(
                "content://$authority/camera/../../files/${probeFile.name}",
                "content://$authority/camera/..%2F..%2Ffiles%2F${probeFile.name}",
                "content://$authority/files/${probeFile.name}"
            )) {
                val opened = runCatching { readAll(Uri.parse(escape)) }.getOrNull()
                check(opened == null) { "Pagoda's FileProvider opened $escape" }
            }
            notes["providerPaths"] = "refused 3 paths outside camera/ and documents/"

            // The share guard refuses Pagoda's own authority, in every spelling, for both shipped app IDs.
            val authorities = linkedSetOf(authority, "com.hydrogen.ai.fileprovider", "io.github.orcaonmars.orbit.fileprovider")
            val refused = mutableListOf(cameraUri.toString(), documentUri.toString())
            for (own in authorities) {
                refused += listOf(
                    "content://$own/camera/x.jpg",
                    "content://${own.uppercase()}/camera/x.jpg",
                    "content://someone@$own/camera/x.jpg",
                    "content://$own:443/documents/x.pdf",
                    "content://$own./camera/x.jpg",
                    "content://${own.replace(".", "%2E")}/camera/x.jpg",
                    "content://$own\\@media/camera/x.jpg",
                    "CONTENT://$own/documents/x.pdf"
                )
            }
            for (uri in refused) {
                check(!ShareIntentParser.isAcceptableStream(uri, pkg)) { "The share guard accepted $uri" }
            }
            // Control: other apps' providers are still accepted, so the guard isn't refusing everything.
            val accepted = listOf(
                "content://media/external/images/media/1",
                "content://com.android.providers.media.documents/document/image%3A1",
                "content://com.example.gallery.fileprovider/shared/photo.jpg"
            )
            for (uri in accepted) {
                check(ShareIntentParser.isAcceptableStream(uri, pkg)) { "The share guard refused another app's $uri" }
            }
            notes["shareGuard"] = "refused ${refused.size} spellings of Pagoda's own authority, accepted ${accepted.size} others"

            shareIntoTheApp(cameraUri, documentUri, cameraFile, notes)
        } finally {
            cameraFile.delete()
            documentFile.delete()
            probeFile.delete()
        }
    }

    /**
     * Shares Pagoda's two private files and, where Android allows it, one photo this test puts in the phone's gallery,
     * into the running app. The text arrives in the composer and only the gallery photo is attached.
     */
    private fun shareIntoTheApp(cameraUri: Uri, documentUri: Uri, cameraFile: File, notes: MutableMap<String, String>) {
        val server = LoopbackServer { request ->
            if (request.method == "GET") Response(200, """{"object":"list","data":[{"id":"synthetic-security","object":"model"}]}""")
            else Response(500, """{"error":{"message":"The security test sends nothing."}}""")
        }
        var activity: Activity? = null
        var galleryUri: Uri? = null
        val attachmentsDir = File(targetContext.filesDir, "hydrogen_attachments")
        try {
            SharedPrefsRelayConfigStore(targetContext).saveConfig(
                RelayConfig(
                    route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
                    baseUrl = server.baseUrl,
                    modelId = "synthetic-security",
                    streamingEnabled = false
                )
            )
            val chat = Conversation(
                "security-share", "Synthetic share check", 1L, 2L, modelId = "synthetic-security",
                messages = listOf(
                    ChatMessage("q0", "q0", MessageRole.USER, "Synthetic earlier question", 1L),
                    ChatMessage("a0", "q0", MessageRole.ASSISTANT, "Synthetic earlier answer", 2L)
                )
            )
            runBlocking {
                FileConversationStore(File(targetContext.filesDir, "hydrogen_chats")).saveConversations(listOf(chat))
            }
            check(stagedFiles(attachmentsDir).isEmpty()) { "Attachments existed before the share" }

            galleryUri = galleryPhoto()
            val streams = arrayListOf(cameraUri, documentUri)
            galleryUri?.let { streams += it }
            val share = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                setClassName(targetContext, "com.hydrogen.ai.MainActivity")
                type = "image/jpeg"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, streams)
                putExtra(Intent.EXTRA_TEXT, SHARE_MARKER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity = startActivitySync(share)
            waitForIdleSync()
            // Seeded history opens the update sheet. Its button can appear after the first frame.
            val startLabel = targetContext.getString(R.string.ui_start_chatting)
            var dismissedSheet = false
            waitUntil("the shared text in the composer") {
                val visible = screen().filter { it.isVisibleToUser }
                val start = visible.firstOrNull { it.text?.toString() == startLabel }
                if (start != null) {
                    if (!dismissedSheet) {
                        click(start, startLabel)
                        dismissedSheet = true
                        notes["updateSheet"] = "dismissed"
                    }
                    false
                } else {
                    visible.any { it.said().contains(SHARE_MARKER) }
                }
            }
            if (galleryUri != null) {
                waitUntil("the gallery photo to be attached") { stagedFiles(attachmentsDir).isNotEmpty() }
            }
            // Give a second import, if any were going to happen, time to land.
            Thread.sleep(2_000)
            capture("share")
            val staged = stagedFiles(attachmentsDir)
            val privateBytes = cameraFile.readBytes()
            check(staged.none { it.readBytes().contentEquals(privateBytes) }) { "Pagoda attached its own camera cache file" }
            if (galleryUri != null) {
                val galleryBytes = readAll(galleryUri)
                check(staged.size == 1 && staged.single().readBytes().contentEquals(galleryBytes)) {
                    "Expected only the gallery photo to be attached, found ${staged.map { it.name }}"
                }
                notes["share"] = "text reached the composer; gallery photo attached; Pagoda's own camera and PDF files not attached"
            } else {
                check(staged.isEmpty()) { "Something was attached from Pagoda's own cache: ${staged.map { it.name }}" }
                notes["share"] = "text reached the composer; nothing attached (gallery control needs Android 10 or later)"
            }
        } finally {
            activity?.let { runOnMainSync { it.finish() } }
            galleryUri?.let { uri -> runCatching { targetContext.contentResolver.delete(uri, null, null) } }
            server.close()
        }
    }

    /** A blue photo in the phone's gallery, owned by this app so it can read it back; null before Android 10. */
    private fun galleryPhoto(): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = targetContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "orbit-security-gallery-${SystemClock.uptimeMillis()}.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/OrbitSecurityTest")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)) {
            "Could not add the control photo to the gallery"
        }
        checkNotNull(resolver.openOutputStream(uri)) { "Could not write the control photo" }.use { out ->
            out.write(jpegBytes(Color.BLUE))
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri
    }

    // ---- 2. A key a server echoes back never leaves the router ----

    private fun echoedKeysStayHidden(notes: MutableMap<String, String>) {
        val seenKeys = CopyOnWriteArrayList<String>()
        val server = LoopbackServer { request -> echoTheKey(request, seenKeys) }
        try {
            val relay = HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 4_000, readTimeoutMs = 15_000)
            val anthropic = HttpAnthropicMessagesBackend(connectTimeoutMs = 4_000, readTimeoutMs = 15_000)
            val google = HttpGoogleAiStudioBackend(
                connectTimeoutMs = 4_000,
                readTimeoutMs = 15_000,
                openModelConnection = { url ->
                    check(url.host == "generativelanguage.googleapis.com") { "Unexpected Google address ${url.host}" }
                    URL("http", "127.0.0.1", server.port, url.file).openConnection() as HttpURLConnection
                }
            )
            val router = RoutingChatBackend(
                relayBackend = relay,
                googleAiStudioBackend = GoogleModelListOnly(google),
                anthropicBackend = anthropic
            )
            val random = SecureRandom()
            fun noise(length: Int) = buildString {
                repeat(length) { append(ALPHANUMERIC[random.nextInt(ALPHANUMERIC.length)]) }
            }
            // Fake keys, new each run: one with no known shape, which only the sent-key rule can hide, and three in
            // the shapes of real services.
            val keys = linkedMapOf(
                "no known shape" to "orbitfake-${noise(24)}",
                "OpenAI shape" to "sk-proj-ORBITFAKE${noise(32)}",
                "Anthropic shape" to "sk-ant-api03-ORBITFAKE${noise(32)}",
                "Google shape" to "AIzaORBITFAKE${noise(26)}"
            )
            val message = ChatMessage("u1", "u1", MessageRole.USER, "Synthetic question", 1L)
            var calls = 0
            var hiddenMarks = 0
            for ((shape, key) in keys) {
                val relayConfig = RelayConfig(
                    route = ProviderRoute.GEMINI_HYDROGEN_RELAY,
                    baseUrl = "${server.baseUrl}/v1",
                    modelId = "synthetic-security"
                )
                val anthropicConfig = RelayConfig(
                    route = ProviderRoute.ANTHROPIC_MESSAGES,
                    baseUrl = server.baseUrl,
                    modelId = "synthetic-security"
                )
                for ((route, config) in listOf("OpenAI-compatible" to relayConfig, "Anthropic" to anthropicConfig)) {
                    val before = seenKeys.count { it == key }
                    for (stream in listOf(true, false)) {
                        val request = ChatDispatchRequest(
                            correlationId = "security-${++calls}",
                            modelId = "synthetic-security",
                            messages = listOf(message),
                            attachments = emptyList(),
                            stream = stream
                        )
                        val sent = runBlocking { router.sendChat(request, config.copy(streamingEnabled = stream), key) { _: StreamDelta -> } }
                        check(sent is ChatDispatchResult.Failure) { "$route chat succeeded against a server that refuses every key" }
                        assertHidden(key, "$route chat (stream=$stream, $shape)", sent.toString())
                        if (sent.error.technicalDetail.contains(SecretRedactor.HIDDEN)) hiddenMarks++
                    }
                    val health = runBlocking { router.checkHealth(config, key) }
                    assertHidden(key, "$route health check ($shape)", health.toString())
                    val models = runBlocking { router.listModels(config, key) }
                    check(models is ModelListResult.Failure) { "$route model list succeeded against a server that refuses every key" }
                    assertHidden(key, "$route model list ($shape)", models.toString())
                    check(seenKeys.count { it == key } > before) { "$route never sent the key to the fake server ($shape)" }
                }
                val googleConfig = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT, modelId = "gemini-synthetic")
                val before = seenKeys.count { it == key }
                val googleModels = runBlocking { router.listModels(googleConfig, key) }
                check(googleModels is ModelListResult.Failure) { "Google model list succeeded against a server that refuses every key" }
                assertHidden(key, "Google model list ($shape)", googleModels.toString())
                check(seenKeys.count { it == key } > before) { "Google's model list never sent the key to the fake server ($shape)" }
            }
            server.failure.get()?.let { throw IllegalStateException("Fake server failed", it) }
            notes["keys"] = keys.keys.joinToString()
            notes["routes"] = "OpenAI-compatible and Anthropic chat (stream and not), health, model list; Google model list"
            notes["requestsWithKey"] = seenKeys.size.toString()
            notes["chatDetailsShowingHidden"] = "$hiddenMarks of $calls"
        } finally {
            server.close()
        }
    }

    private fun assertHidden(key: String, where: String, text: String) {
        val forms = setOf(key, URLEncoder.encode(key, "UTF-8"), key.substring(key.length - 16))
        for (form in forms) check(!text.contains(form)) { "The key showed in $where" }
    }

    /** Answers every request with a refusal that repeats the key it carried, in the reporting service's shape. */
    private fun echoTheKey(request: Request, seenKeys: MutableList<String>): Response {
        val bearer = request.headers["authorization"]?.substringAfter(' ', "")?.trim().orEmpty()
        val queryKey = request.target.substringAfter("key=", "").substringBefore('&')
        val key = request.headers["x-api-key"] ?: request.headers["x-goog-api-key"]
            ?: bearer.ifEmpty { null } ?: queryKey.ifEmpty { null }
            ?: return Response(401, """{"error":{"message":"No key was sent.","type":"invalid_request_error"}}""")
        seenKeys += key
        val echo = "The key $key was not accepted. Sent as '$key' (${URLEncoder.encode("$key/", "UTF-8")})."
        return when {
            request.headers.containsKey("x-api-key") -> Response(401, buildJsonObject {
                put("type", "error")
                put("error", buildJsonObject { put("type", "authentication_error"); put("message", echo) })
            }.toString(), headers = mapOf("X-Rejected-Key" to key))
            request.headers.containsKey("x-goog-api-key") -> Response(400, buildJsonObject {
                put("error", buildJsonObject {
                    put("code", 400)
                    put("message", "API key not valid. $echo")
                    put("status", "INVALID_ARGUMENT")
                })
            }.toString())
            else -> Response(401, buildJsonObject {
                put("error", buildJsonObject {
                    put("message", "Incorrect API key provided. $echo")
                    put("type", "invalid_request_error")
                    put("code", "invalid_api_key")
                })
            }.toString(), headers = mapOf("X-Rejected-Key" to key))
        }
    }

    /** The Google slot of the router: only the model list, whose address this test redirects to the fake server. */
    private class GoogleModelListOnly(private val google: HttpGoogleAiStudioBackend) : ChatBackend {
        override suspend fun checkHealth(config: RelayConfig, bearerToken: String?): RelayHealthResult =
            error("The security test never sends a key to Google's own address")

        override suspend fun listModels(config: RelayConfig, bearerToken: String?): ModelListResult =
            google.listModels(config, bearerToken)

        override suspend fun sendChat(
            request: ChatDispatchRequest,
            config: RelayConfig,
            bearerToken: String?,
            onStreamDelta: suspend (StreamDelta) -> Unit
        ): ChatDispatchResult = error("The security test never sends a key to Google's own address")
    }

    // ---- 3. Hostile and oversized PDFs import safely ----

    private fun pdfImportsStayBounded(notes: MutableMap<String, String>) {
        val documents = File(targetContext.cacheDir, "documents").apply { check(isDirectory || mkdirs()) }
        val attachmentsDir = File(targetContext.filesDir, "hydrogen_attachments")
        val storage = LocalAttachmentStorage(attachmentsDir)
        val importer = DocumentImporter(storage)
        val authority = "${targetContext.packageName}.fileprovider"
        fun uriOf(file: File) = Uri.parse("content://$authority/documents/${file.name}")
        fun import(file: File) = runBlocking { importer.import(targetContext, uriOf(file), FileAttachPolicy.MAX_PDF_PAGES) }
        val stagedBefore = stagedFiles(attachmentsDir).map { it.name }.toSet()
        val files = mutableListOf<File>()
        try {
            // Control: the same first page on its own is read whole.
            val plain = File(documents, "orbit-security-plain.pdf").also { files += it }
            plain.writeBytes(pdf(listOf(raw("BT /F1 12 Tf 72 720 Td ($FIRST_PAGE) Tj ET"))))
            val plainResult = import(plain)
            check(plainResult is DocumentImportResult.Text && plainResult.draftText.contains(FIRST_PAGE) && !plainResult.truncated) {
                "The plain PDF wasn't read whole: $plainResult"
            }

            // A small file of many compressed parts that would expand to well over a gigabyte without the cap.
            val bomb = File(documents, "orbit-security-many-parts.pdf").also { files += it }
            val filler = deflate(ByteArray(BOMB_PART_BYTES) { ' '.code.toByte() })
            val objectFiller = deflate(ByteArray(BOMB_PART_BYTES) { if (it < 4) "1 0 "[it].code.toByte() else ' '.code.toByte() })
            val parts = mutableListOf(raw("BT /F1 12 Tf 72 720 Td ($FIRST_PAGE) Tj ET"))
            repeat(OBJECT_STREAM_BOMBS) { parts += Part("/Type /ObjStm /N 1 /First 4 /Filter /FlateDecode", objectFiller) }
            repeat(CONTENT_BOMBS) { parts += Part("/Filter /FlateDecode", filler) }
            parts += Part("/Filter /FlateDecode", deflate("BT /F1 12 Tf ($PAST_BUDGET) Tj ET".toByteArray(Charsets.ISO_8859_1)))
            bomb.writeBytes(pdf(parts))
            val uncappedMb = (OBJECT_STREAM_BOMBS + CONTENT_BOMBS).toLong() * BOMB_PART_BYTES / (1024 * 1024)
            check(bomb.length() < 4L * 1024 * 1024) { "The many-part PDF should stay small on disk, was ${bomb.length()} bytes" }

            val direct = PdfTextExtractor.extract(bomb.readBytes(), FileAttachPolicy.MAX_TEXT_CHARS)
            check(direct.reason == null && direct.text.contains(FIRST_PAGE) && !direct.text.contains(PAST_BUDGET) && direct.truncated) {
                "The extractor didn't stop at the budget: reason=${direct.reason}, truncated=${direct.truncated}"
            }
            System.gc()
            val started = SystemClock.elapsedRealtime()
            val bombResult = import(bomb)
            val elapsedMs = SystemClock.elapsedRealtime() - started
            check(bombResult is DocumentImportResult.Text) { "The many-part PDF didn't import as text: $bombResult" }
            check(bombResult.draftText.contains(FIRST_PAGE)) { "The first page's text is missing" }
            check(!bombResult.draftText.contains(PAST_BUDGET)) { "A part past the expansion budget was read" }
            check(bombResult.truncated) { "The many-part PDF wasn't marked partial" }
            check(elapsedMs < 30_000) { "Importing the many-part PDF took ${elapsedMs} ms" }
            notes["manyParts"] = "${bomb.length() / 1024} KB on disk, about $uncappedMb MB uncapped; imported as partial text in $elapsedMs ms"

            // A file over the 16 MB read limit: its first page is read and the import is marked partial.
            val large = File(documents, "orbit-security-large.pdf").also { files += it }
            large.outputStream().buffered().use { out ->
                out.write(pdf(listOf(raw("BT /F1 12 Tf 72 720 Td ($FIRST_PAGE) Tj ET"))).let { bytes ->
                    // Drop the closing marker so the padding sits inside the file, then close it after the padding.
                    val text = String(bytes, Charsets.ISO_8859_1)
                    text.substring(0, text.lastIndexOf("%%EOF")).toByteArray(Charsets.ISO_8859_1)
                })
                val line = ("%" + " ".repeat(1022) + "\n").toByteArray(Charsets.ISO_8859_1)
                repeat(LARGE_FILE_PADDING_KB) { out.write(line) }
                out.write("%%EOF\n".toByteArray(Charsets.ISO_8859_1))
            }
            check(large.length() > FileAttachPolicy.MAX_PDF_BYTES_FOR_TEXT) { "The large PDF isn't over the read limit" }
            val largeResult = import(large)
            check(largeResult is DocumentImportResult.Text && largeResult.draftText.contains(FIRST_PAGE) && largeResult.truncated) {
                "The large PDF wasn't read as partial text: $largeResult"
            }
            notes["large"] = "${large.length() / (1024 * 1024)} MB file read up to the 16 MB limit and marked partial"
            check(stagedFiles(attachmentsDir).map { it.name }.toSet() == stagedBefore) { "A text import staged files" }

            // A 20-page scanned PDF (no text) is attached as page images, at most 8 of them.
            val scanned = File(documents, "orbit-security-scanned.pdf").also { files += it }
            writeScannedPdf(scanned, SCANNED_PAGES)
            val scannedResult = import(scanned)
            check(scannedResult is DocumentImportResult.Images) { "The scanned PDF didn't import as pages: $scannedResult" }
            try {
                check(scannedResult.totalPages == SCANNED_PAGES) { "Expected $SCANNED_PAGES pages, saw ${scannedResult.totalPages}" }
                check(scannedResult.items.size == FileAttachPolicy.MAX_PDF_PAGES) {
                    "Expected ${FileAttachPolicy.MAX_PDF_PAGES} page images, got ${scannedResult.items.size}"
                }
                check(scannedResult.items.all { it.mimeType == "image/jpeg" && it.sizeBytes > 0 }) { "A page image is empty" }
                val newFiles = stagedFiles(attachmentsDir).filter { it.name !in stagedBefore }
                check(newFiles.size == FileAttachPolicy.MAX_PDF_PAGES) {
                    "Expected ${FileAttachPolicy.MAX_PDF_PAGES} staged page files, found ${newFiles.size}"
                }
                notes["scanned"] = "$SCANNED_PAGES pages, ${scannedResult.items.size} page images staged"
            } finally {
                scannedResult.items.forEach { storage.deleteIfOwned(it.localUri) }
            }
            check(stagedFiles(attachmentsDir).map { it.name }.toSet() == stagedBefore) { "Page images were left behind" }
        } finally {
            files.forEach { it.delete() }
        }
    }

    private class Part(val dict: String, val data: ByteArray)

    private fun raw(text: String) = Part("", text.toByteArray(Charsets.ISO_8859_1))

    private fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (!deflater.finished()) out.write(buffer, 0, deflater.deflate(buffer))
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    /** A minimal PDF: one page whose content is the first part, then every other part as an unreferenced object. */
    private fun pdf(parts: List<Part>): ByteArray {
        val out = ByteArrayOutputStream()
        fun w(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        w("%PDF-1.4\n")
        w("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        w("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n")
        w("3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R " +
            "/Resources << /Font << /F1 << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> >> >> >>\nendobj\n")
        parts.forEachIndexed { index, part ->
            w("${index + 4} 0 obj\n<< ${part.dict} /Length ${part.data.size} >>\nstream\n")
            out.write(part.data)
            w("\nendstream\nendobj\n")
        }
        w("trailer\n<< /Root 1 0 R /Size ${parts.size + 4} >>\n%%EOF\n")
        return out.toByteArray()
    }

    private fun writeScannedPdf(file: File, pages: Int) {
        val document = PdfDocument()
        try {
            val paint = Paint().apply { color = Color.DKGRAY }
            for (number in 1..pages) {
                val page = document.startPage(PdfDocument.PageInfo.Builder(300, 400, number).create())
                page.canvas.drawColor(Color.WHITE)
                page.canvas.drawRect(20f, 20f + number * 10f, 280f, 60f + number * 10f, paint)
                document.finishPage(page)
            }
            file.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
        }
    }

    // ---- Shared helpers ----

    private fun readAll(uri: Uri): ByteArray =
        checkNotNull(targetContext.contentResolver.openInputStream(uri)) { "Could not open $uri" }.use { it.readBytes() }

    private fun jpegBytes(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            return ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun writeJpeg(file: File, color: Int) {
        file.parentFile?.mkdirs()
        file.writeBytes(jpegBytes(color))
    }

    /** Finished attachment files (not in-progress temp files). */
    private fun stagedFiles(dir: File): List<File> =
        dir.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".tmp") }

    private fun nodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        if (root == null) return emptyList()
        val list = mutableListOf(root)
        for (index in 0 until root.childCount) list += nodes(root.getChild(index))
        return list
    }

    private fun screen(): List<AccessibilityNodeInfo> = nodes(uiAutomation.rootInActiveWindow)

    private fun AccessibilityNodeInfo.said(): String =
        listOfNotNull(text?.toString(), contentDescription?.toString()).joinToString(" | ")

    /** Saves what is on screen, for reading after a failure. */
    private fun capture(name: String) {
        runCatching {
            File(targetContext.filesDir, "security-device-$name-nodes.txt").writeText(screen().joinToString("\n") {
                "${it.className}\tvisible=${it.isVisibleToUser}\t${it.text}\t${it.contentDescription}"
            })
            uiAutomation.takeScreenshot()?.let { shot ->
                File(targetContext.filesDir, "security-device-$name.png").outputStream().use {
                    shot.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                shot.recycle()
            }
        }
    }

    private fun waitUntil(what: String, timeoutMs: Long = 20_000, done: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            if (done()) return
            Thread.sleep(100)
        }
        throw IllegalStateException("Timed out waiting for $what")
    }

    private fun click(node: AccessibilityNodeInfo, what: String) {
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        check(target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { "Could not press $what" }
        Thread.sleep(300)
    }

    /** One request the fake server read. */
    private class Request(val method: String, val target: String, val headers: Map<String, String>)

    private class Response(val status: Int, val body: String, val headers: Map<String, String> = emptyMap())

    /** A tiny HTTP server on 127.0.0.1 that answers each request with [handler]. Nothing leaves the device. */
    private class LoopbackServer(private val handler: (Request) -> Response) : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val failure = AtomicReference<Throwable?>()
        private val peers = CopyOnWriteArrayList<Thread>()
        private val acceptor = thread(isDaemon = true, name = "orbit-security-fake") {
            while (!server.isClosed) {
                val peer = try { server.accept() } catch (_: IOException) { break }
                peers += thread(isDaemon = true, name = "orbit-security-peer") { serve(peer) }
            }
        }

        val port: Int get() = server.localPort
        val baseUrl: String get() = "http://127.0.0.1:$port"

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

        private fun skipExactly(input: InputStream, count: Int) {
            check(count in 0..MAX_BODY) { "Body too large: $count" }
            val buffer = ByteArray(8 * 1024)
            var left = count
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size, left))
                check(n > 0) { "Body ended early" }
                left -= n
            }
        }

        private fun serve(peer: Socket) {
            try {
                peer.use { socket ->
                    socket.soTimeout = 30_000
                    val input = socket.getInputStream().buffered()
                    val requestLine = readLine(input)
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = readLine(input)
                        if (line.isEmpty()) break
                        check(headers.size < 64) { "Too many headers" }
                        headers[line.substringBefore(':').trim().lowercase()] = line.substringAfter(':').trim()
                    }
                    // The body is read and dropped: the answers depend only on the headers and address.
                    if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
                        while (true) {
                            val size = readLine(input).substringBefore(';').trim().toInt(16)
                            if (size == 0) { readLine(input); break }
                            skipExactly(input, size)
                            readLine(input)
                        }
                    } else {
                        skipExactly(input, headers["content-length"]?.toIntOrNull() ?: 0)
                    }
                    val request = Request(
                        method = requestLine.substringBefore(' '),
                        target = requestLine.substringAfter(' ').substringBeforeLast(' '),
                        headers = headers
                    )
                    respond(socket.getOutputStream(), handler(request))
                }
            } catch (_: IOException) {
                // The app closed the connection. Nothing to answer.
            } catch (error: Throwable) {
                failure.compareAndSet(null, error)
            }
        }

        private fun respond(output: OutputStream, response: Response) {
            val bytes = response.body.toByteArray(Charsets.UTF_8)
            val reason = when (response.status) {
                200 -> "OK"
                400 -> "Bad Request"
                401 -> "Unauthorized"
                else -> "Error"
            }
            val extra = response.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" }
            output.write(("HTTP/1.1 ${response.status} $reason\r\nContent-Type: application/json; charset=utf-8\r\n" +
                extra + "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
            output.write(bytes)
            output.flush()
        }

        override fun close() {
            runCatching { server.close() }
            acceptor.join(2_000)
            peers.forEach { it.join(2_000) }
        }

        companion object {
            const val MAX_BODY = 64 * 1024 * 1024
        }
    }

    companion object {
        const val SHARE_MARKER = "ORBIT_SECURITY_SHARE_TEXT"
        const val FIRST_PAGE = "ORBIT_SECURITY_FIRST_PAGE"
        const val PAST_BUDGET = "ORBIT_SECURITY_PAST_THE_BUDGET"
        const val ALPHANUMERIC = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"

        /** Each compressed part expands to 7 MB, under the 8 MB per-part cap, so only the 48 MB file budget stops it. */
        const val BOMB_PART_BYTES = 7 * 1024 * 1024
        const val OBJECT_STREAM_BOMBS = 10
        const val CONTENT_BOMBS = 200
        const val LARGE_FILE_PADDING_KB = 17 * 1024
        const val SCANNED_PAGES = 20
    }
}
