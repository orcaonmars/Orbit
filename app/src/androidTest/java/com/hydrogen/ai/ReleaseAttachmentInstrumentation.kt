package com.hydrogen.ai

import android.app.Activity
import android.app.Instrumentation
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Base64
import androidx.core.content.FileProvider
import com.hydrogen.ai.data.*
import com.hydrogen.ai.model.FileAttachPolicy
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*

/** Real ContentResolver/FileProvider, Android image decoding and PdfRenderer; synthetic fixtures only. */
class ReleaseAttachmentInstrumentation : Instrumentation() {
    private var disposable = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        disposable = arguments?.getString("disposableSynthetic") == "true"
        start()
    }
    private fun pdf(pages: Int, text: Boolean): ByteArray {
        val objects = mutableListOf<String>()
        val font = 3 + pages * 2
        objects += "<< /Type /Catalog /Pages 2 0 R >>"
        objects += "<< /Type /Pages /Count $pages /Kids [${(0 until pages).joinToString(" ") { "${3 + it * 2} 0 R" }}] >>"
        repeat(pages) { page ->
            objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] /Resources << /Font << /F1 $font 0 R >> >> /Contents ${4 + page * 2} 0 R >>"
            val content = if (text) "BT /F1 12 Tf 10 360 Td (SYNTHETIC_PDF_PAGE_${page + 1}) Tj ET" else "0 0 0 rg 10 10 40 40 re f"
            objects += "<< /Length ${content.length} >>\nstream\n$content\nendstream"
        }
        objects += "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"
        val output = ByteArrayOutputStream()
        fun write(s: String) { output.write(s.toByteArray(Charsets.US_ASCII)) }
        write("%PDF-1.4\n")
        val offsets = objects.mapIndexed { index, obj -> val offset = output.size(); write("${index + 1} 0 obj\n$obj\nendobj\n"); offset }
        val xref = output.size()
        write("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { write(it.toString().padStart(10, '0') + " 00000 n \n") }
        write("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return output.toByteArray()
    }
    private fun word(): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            val entries = mapOf(
                "[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>",
                "word/document.xml" to "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body><w:p><w:r><w:t>SYNTHETIC_WORD_TEXT</w:t></w:r></w:p></w:body></w:document>"
            )
            entries.forEach { (name, value) -> zip.putNextEntry(ZipEntry(name).apply { time = 0L }); zip.write(value.toByteArray()); zip.closeEntry() }
        }
        return output.toByteArray()
    }
    /** A valid ZIP/DOCX at an exact byte boundary; padding is stored, not compressed zeros. */
    private fun paddedWord(file: File, targetBytes: Int): File {
        fun write(padding: Int) {
            ZipOutputStream(file.outputStream().buffered()).use { zip ->
                java.util.zip.ZipInputStream(word().inputStream()).use { original ->
                    while (true) {
                        val entry = original.nextEntry ?: break
                        zip.putNextEntry(ZipEntry(entry.name).apply { time = 0L })
                        original.copyTo(zip); zip.closeEntry()
                    }
                }
                val zeros = ByteArray(64 * 1024)
                val crc = java.util.zip.CRC32()
                var remaining = padding
                while (remaining > 0) { val count = minOf(remaining, zeros.size); crc.update(zeros, 0, count); remaining -= count }
                zip.putNextEntry(ZipEntry("word/media/synthetic-padding.bin").apply {
                    time = 0L; method = ZipEntry.STORED; size = padding.toLong(); compressedSize = size; this.crc = crc.value
                })
                remaining = padding
                while (remaining > 0) { val count = minOf(remaining, zeros.size); zip.write(zeros, 0, count); remaining -= count }
                zip.closeEntry()
            }
        }
        write(0); val overhead = file.length().toInt(); check(targetBytes >= overhead)
        write(targetBytes - overhead); check(file.length() == targetBytes.toLong())
        java.util.zip.ZipFile(file).use { zip ->
            check(zip.getInputStream(zip.getEntry("word/document.xml")).bufferedReader().use { it.readText() }.contains("SYNTHETIC_WORD_TEXT"))
            check(zip.getEntry("word/media/synthetic-padding.bin").method == ZipEntry.STORED)
        }
        return file
    }
    private fun image(jpeg: Boolean): ByteArray {
        val bitmap = Bitmap.createBitmap(96, 64, Bitmap.Config.ARGB_8888)
        return try {
            bitmap.eraseColor(android.graphics.Color.rgb(20, 100, 180))
            ByteArrayOutputStream().also { bitmap.compress(if (jpeg) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG, 95, it) }.toByteArray()
        } finally { bitmap.recycle() }
    }
    /** Real Android import -> payload decoder -> HTTP request, with a loopback-only receiver. */
    private fun verifyWire(result: DocumentImportResult, expectRequest: Boolean = true): JsonObject {
        val images = (result as? DocumentImportResult.Images)?.items.orEmpty()
        val text = (result as? DocumentImportResult.Text)?.draftText ?: "SYNTHETIC_IMAGE_PROMPT"
        val received = java.util.concurrent.atomic.AtomicReference<JsonObject?>()
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val accepted = java.util.concurrent.atomic.AtomicBoolean(false)
        val socket = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).apply {
            soTimeout = if (expectRequest) 5000 else 1000
        }
        val correlation = "native-attachment-wire"
        val worker = kotlin.concurrent.thread(isDaemon = true, name = "orbit-native-attachment-fixture") {
            try {
                socket.accept().use { peer ->
                    accepted.set(true)
                    peer.soTimeout = 5000
                    val input = peer.getInputStream().buffered()
                    fun line(): String {
                        val bytes = ByteArrayOutputStream()
                        while (true) {
                            val next = input.read()
                            check(next >= 0) { "Fixture HTTP header ended early" }
                            if (next == 10) break
                            check(bytes.size() < 8192) { "Fixture HTTP header too long" }
                            if (next != 13) bytes.write(next)
                        }
                        return bytes.toString("US-ASCII")
                    }
                    check(line() == "POST /v1/chat/completions HTTP/1.1")
                    val headers = mutableMapOf<String, String>()
                    var headerCount = 0
                    while (true) {
                        val header = line()
                        if (header.isEmpty()) break
                        check(++headerCount <= 64) { "Too many fixture headers" }
                        val split = header.indexOf(':')
                        check(split > 0)
                        headers[header.substring(0, split).lowercase()] = header.substring(split + 1).trim()
                    }
                    val length = headers["content-length"]?.toIntOrNull() ?: error("Missing fixture content length")
                    check(length in 1..2_097_152)
                    check(headers["idempotency-key"] == correlation && headers["x-correlation-id"] == correlation)
                    check(headers["authorization"] == null) { "Keyless native fixture unexpectedly used a credential" }
                    val body = ByteArray(length)
                    var offset = 0
                    while (offset < body.size) {
                        val count = input.read(body, offset, body.size - offset)
                        check(count > 0)
                        offset += count
                    }
                    val parsed = Json.parseToJsonElement(body.toString(Charsets.UTF_8)).jsonObject
                    received.set(parsed)
                    val response = """{"model":"native-attachment-fixture","choices":[{"message":{"role":"assistant","content":"NATIVE_ATTACHMENT_WIRE_OK"},"finish_reason":"stop"}]}""".toByteArray()
                    peer.getOutputStream().use { output ->
                        output.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${response.size}\r\nConnection: close\r\n\r\n").toByteArray())
                        output.write(response); output.flush()
                    }
                }
            } catch (timeout: java.net.SocketTimeoutException) {
                if (expectRequest) failure.set(timeout)
            } catch (error: Throwable) { failure.set(error) }
        }
        var primaryFailure: Throwable? = null
        try {
            val request = com.hydrogen.ai.network.ChatDispatchRequest(
                correlationId = correlation, modelId = "native-attachment-fixture",
                messages = listOf(com.hydrogen.ai.model.ChatMessage("native-user", correlation,
                    com.hydrogen.ai.model.MessageRole.USER, text, 1L, attachments = images)),
                attachments = images, stream = false
            )
            val config = com.hydrogen.ai.model.RelayConfig(com.hydrogen.ai.model.ProviderRoute.GEMINI_HYDROGEN_RELAY,
                "http://127.0.0.1:${socket.localPort}/v1", "native-attachment-fixture", streamingEnabled = false)
            val answer = runBlocking {
                com.hydrogen.ai.network.HttpGeminiHydrogenRelayBackend(AndroidContentImagePayloadLoader(targetContext),
                    connectTimeoutMs = 1500, readTimeoutMs = 3000).sendChat(request, config, null)
            }
            if (expectRequest) check(answer is com.hydrogen.ai.network.ChatDispatchResult.Success) {
                "Valid native import failed before the expected HTTP response: $answer"
            }
            worker.join(6000)
            check(!worker.isAlive) { "Native fixture receiver did not finish" }
            failure.get()?.let { throw it }
            if (!expectRequest) {
                check(answer is com.hydrogen.ai.network.ChatDispatchResult.Failure && answer.error.sourceLayer == "client")
                check(answer.error.category == com.hydrogen.ai.model.ProviderErrorCategory.BAD_REQUEST_400)
                check(answer.error.userMessage == "\"broken.png\" couldn't be read, so nothing was sent. Remove it or attach it again.")
                check(!accepted.get() && received.get() == null) { "Unreadable current image reached HTTP" }
                return buildJsonObject { put("requestPrevented", true); put("sourceLayer", "client"); put("errorCategory", answer.error.category.name); put("errorMessage", answer.error.userMessage) }
            }
            check(answer is com.hydrogen.ai.network.ChatDispatchResult.Success && answer.assistantText == "NATIVE_ATTACHMENT_WIRE_OK")
            val body = checkNotNull(received.get()) { "No native HTTP body observed" }
            check(body.getValue("model").jsonPrimitive.content == "native-attachment-fixture")
            val user = body.getValue("messages").jsonArray.single().jsonObject
            val content = user.getValue("content")
            if (images.isEmpty()) check(content.jsonPrimitive.content == text)
            else {
                val parts = content.jsonArray.map { it.jsonObject }
                check(parts.first().getValue("text").jsonPrimitive.content == text)
                val encoded = parts.filter { it["type"]?.jsonPrimitive?.content == "image_url" }
                check(encoded.size == images.size)
                encoded.forEachIndexed { index, part ->
                    val url = part.getValue("image_url").jsonObject.getValue("url").jsonPrimitive.content
                    check(url.startsWith("data:image/"))
                    val bytes = Base64.decode(url.substringAfter(";base64,"), Base64.DEFAULT)
                    val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                    try {
                        check(bitmap.width > 0 && bitmap.height > 0)
                        when (images[index].displayName) {
                            "synthetic.png" -> check(bitmap.width == 96 && bitmap.height == 64)
                            "rotated.jpg" -> check(bitmap.width == 64 && bitmap.height == 96)
                            "scan-three-pages-p1.jpg", "scan-three-pages-p2.jpg", "scan-three-pages-p3.jpg" ->
                                check(bitmap.width * 4 == bitmap.height * 3 && bitmap.height <= 1600)
                            else -> error("Unexpected image fixture ${images[index].displayName}")
                        }
                    } finally { bitmap.recycle() }
                }
                check(images.none { body.toString().contains(it.localUri) })
            }
            return buildJsonObject {
                put("httpBodySha256", MessageDigest.getInstance("SHA-256").digest(body.toString().toByteArray()).joinToString("") { "%02x".format(it) })
                put("imageParts", images.size); put("exactImportedText", true); put("keylessLoopback", true)
                put("correlationHeadersVerified", true); put("responseVerified", true)
            }
        } catch (error: Throwable) {
            primaryFailure = error; throw error
        } finally {
            socket.close(); worker.join(1500)
            if (worker.isAlive) {
                val cleanup = IllegalStateException("Native fixture thread leaked")
                if (primaryFailure != null) primaryFailure.addSuppressed(cleanup) else throw cleanup
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val report = Bundle()
        val results = mutableListOf<JsonObject>()
        var fixtureDir: File? = null
        var importedDir: File? = null
        try {
            check(disposable && Build.HARDWARE in listOf("ranchu", "goldfish") &&
                targetContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) { "Disposable debug emulator required" }
            fixtureDir = File(targetContext.cacheDir, "documents/release-attachments-${System.nanoTime()}").apply { check(mkdirs()) }
            importedDir = File(targetContext.filesDir, "release-attachment-storage-${System.nanoTime()}")
            val storage = LocalAttachmentStorage(importedDir)
            val importer = DocumentImporter(storage)
            fun fixture(name: String, data: ByteArray): File = File(fixtureDir, name).apply { writeBytes(data) }
            fun execute(file: File, verify: (DocumentImportResult) -> Unit) {
                val start = SystemClock.elapsedRealtime()
                val uri = FileProvider.getUriForFile(targetContext, targetContext.packageName + ".fileprovider", file)
                val result = runBlocking { importer.import(targetContext, uri, 8) }
                verify(result)
                val wire = when (result) {
                    is DocumentImportResult.Text -> verifyWire(result)
                    is DocumentImportResult.Images -> verifyWire(result, expectRequest = file.name != "broken.png")
                    is DocumentImportResult.Failure -> null
                }
                val elapsed = SystemClock.elapsedRealtime() - start
                check(elapsed < 10000) { "Import exceeded 10 seconds: ${file.name}" }
                results += buildJsonObject {
                    put("fixture", file.name); put("bytes", file.length()); put("elapsedMs", elapsed)
                    put("sha256", MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) })
                    put("outcome", result.javaClass.simpleName); put("passed", true)
                    wire?.let { put("wire", it) }
                }
                File(targetContext.filesDir, "release-attachments.json").writeText(JsonArray(results).toString())
            }
            execute(fixture("synthetic.png", image(false))) { result ->
                val images = result as DocumentImportResult.Images
                check(images.items.size == 1 && images.items.single().mimeType == "image/png")
                val encoded = runBlocking { AndroidContentImagePayloadLoader(targetContext).loadImage(images.items.single().localUri, "image/png") } as ImageLoadResult.Success
                check(encoded.payload.sizeBytes > 0)
            }
            val jpeg = image(true)
            val exif = "FFE1002245786966000049492A0008000000010012010300010000000600000000000000"
                .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            val rotated = jpeg.copyOfRange(0, 2) + exif + jpeg.copyOfRange(2, jpeg.size)
            execute(fixture("rotated.jpg", rotated)) { result ->
                val item = (result as DocumentImportResult.Images).items.single()
                val encoded = runBlocking { AndroidContentImagePayloadLoader(targetContext).loadImage(item.localUri, item.mimeType) } as ImageLoadResult.Success
                val bytes = Base64.decode(encoded.payload.base64Data, Base64.DEFAULT)
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                try { check(decoded.width == 64 && decoded.height == 96) { "EXIF orientation was not applied" } } finally { decoded.recycle() }
            }
            execute(fixture("text-three-pages.pdf", pdf(3, true))) { result ->
                val text = result as DocumentImportResult.Text
                check(text.draftText.contains("SYNTHETIC_PDF_PAGE_1") && text.draftText.contains("SYNTHETIC_PDF_PAGE_3"))
            }
            execute(fixture("scan-three-pages.pdf", pdf(3, false))) { result ->
                val pages = (result as DocumentImportResult.Images).items
                check(pages.size == 3 && pages.all { it.mimeType == "image/jpeg" && it.sizeBytes > 0 })
            }
            execute(fixture("synthetic.docx", word())) { result -> check((result as DocumentImportResult.Text).draftText.contains("SYNTHETIC_WORD_TEXT")) }
            execute(fixture("broken.png", "SYNTHETIC_INVALID_FILE".toByteArray())) { result ->
                // Storage preserves original bytes. Actual decoding is deliberately deferred to payload preparation.
                val item = (result as DocumentImportResult.Images).items.single()
                check(runBlocking { AndroidContentImagePayloadLoader(targetContext).loadImage(item.localUri, item.mimeType) } is ImageLoadResult.MissingOrUnreadable)
            }
            execute(fixture("broken.pdf", "SYNTHETIC_INVALID_FILE".toByteArray())) {
                check(it is DocumentImportResult.Failure && it.reason == "'broken.pdf' is not a readable PDF.")
            }
            execute(fixture("broken.docx", "SYNTHETIC_INVALID_FILE".toByteArray())) {
                check(it is DocumentImportResult.Failure && it.reason == "'broken.docx' is not a readable Word file.")
            }
            execute(paddedWord(File(fixtureDir, "at-limit.docx"), FileAttachPolicy.MAX_WORD_BYTES)) {
                check(it is DocumentImportResult.Text && it.draftText.contains("SYNTHETIC_WORD_TEXT") && !it.truncated)
            }
            execute(paddedWord(File(fixtureDir, "oversized.docx"), FileAttachPolicy.MAX_WORD_BYTES + 1)) {
                check(it is DocumentImportResult.Failure && it.reason == "'oversized.docx' is too big. Attach a Word file under 24 MB.")
            }
            report.putString("stream", "ORBIT_RELEASE_ATTACHMENTS_PASS: ${results.size} native import cases")
            finish(Activity.RESULT_OK, report)
        } catch (failure: Throwable) {
            report.putString("stream", "ORBIT_RELEASE_ATTACHMENTS_FAIL: ${failure.stackTraceToString()}")
            finish(Activity.RESULT_CANCELED, report)
        } finally { fixtureDir?.deleteRecursively(); importedDir?.deleteRecursively() }
    }
}
