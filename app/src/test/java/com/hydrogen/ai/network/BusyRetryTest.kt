package com.hydrogen.ai.network

import com.hydrogen.ai.data.EncodedImagePayload
import com.hydrogen.ai.data.ImageLoadResult
import com.hydrogen.ai.data.ImagePayloadLoader
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.OpenAiProtocol
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.model.SystemPromptPolicy
import com.sun.net.httpserver.HttpServer
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Counts the requests a busy service really receives, through the same code a chat uses. A hosted service may charge
 * for a reply it has begun, so only a refusal it sent instead of a reply is asked again. Every address, hosted ones
 * included, is answered by a server on 127.0.0.1.
 */
class BusyRetryTest {
    private val paths = listOf("chat", "responses", "anthropic", "google")
    private val bodies = CopyOnWriteArrayList<String>()
    private var server: HttpServer? = null

    @After fun tearDown() { server?.stop(0) }

    /** Answers every request with [status] and [body]; the replies after the first can differ with [then]. */
    private fun serve(status: Int, body: String, then: Pair<Int, String> = status to body): String {
        server?.stop(0)
        bodies.clear()
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/") { ex ->
            bodies += ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val (code, text) = if (bodies.size == 1) status to body else then
            val bytes = text.toByteArray()
            ex.responseHeaders.add("Content-Type", if (text.startsWith("{")) "application/json" else "text/event-stream")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    private val loader = object : ImagePayloadLoader {
        override suspend fun loadImage(localUri: String, expectedMimeType: String): ImageLoadResult =
            ImageLoadResult.Success(EncodedImagePayload("image/jpeg", "AAAA", 3L))
    }

    private fun router(local: String): RoutingChatBackend {
        // A hosted address keeps its name, and the local server answers for it as a plain HTTP proxy.
        val here = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", URL(local).port))
        val answeredHere = { url: URL ->
            if (LocalServerPresets.isPrivateServer(url.toString())) URL(local + url.path).openConnection(Proxy.NO_PROXY) as HttpURLConnection
            else URL("http://${url.host}${url.path}").openConnection(here) as HttpURLConnection
        }
        return RoutingChatBackend(
            HttpGeminiHydrogenRelayBackend(loader, lanDialAddress = { byteArrayOf(127, 0, 0, 1) }, openChatConnection = answeredHere),
            HttpGoogleAiStudioBackend(loader, openChatConnection = answeredHere),
            HttpAnthropicMessagesBackend(loader), retryPause = {}
        )
    }

    private fun config(path: String, base: String, stream: Boolean = true) = RelayConfig(
        route = when (path) {
            "anthropic" -> ProviderRoute.ANTHROPIC_MESSAGES
            "google" -> ProviderRoute.GOOGLE_AI_STUDIO_DIRECT
            else -> ProviderRoute.GEMINI_HYDROGEN_RELAY
        },
        baseUrl = base, modelId = "m", streamingEnabled = stream,
        openAiProtocol = if (path == "responses") OpenAiProtocol.RESPONSES else OpenAiProtocol.CHAT_COMPLETIONS
    )

    /** Anthropic's address is the local server itself; its route never counts as the user's own server. */
    private fun hosted(path: String, local: String) =
        config(path, if (path == "anthropic") local else "https://api.example.com")

    private fun send(config: RelayConfig, local: String, messages: List<ChatMessage> = listOf(message("u", MessageRole.USER, "Hi"))) =
        runBlocking {
            router(local).sendChat(ChatDispatchRequest("c", "m", messages, emptyList(), stream = config.streamingEnabled), config, "key") {}
        }

    private fun message(id: String, role: MessageRole, text: String, photos: List<AttachmentManifestItem> = emptyList()) =
        ChatMessage(id = id, correlationId = "c", role = role, content = text, createdAtEpochMs = 1L, attachments = photos)

    @Test fun aHostedServiceThatTurnsAChatAwayIsAskedOnceMore() {
        for (path in paths) for (status in listOf(429, 503, 529)) {
            val local = serve(status, BUSY_BODY)
            assertTrue(send(hosted(path, local), local) is ChatDispatchResult.Failure)
            assertEquals("$path $status", 2, bodies.size)
        }
    }

    @Test fun aBusyErrorInsideAHostedReplyIsNotAskedAgain() {
        for (path in paths) for (body in listOf(BUSY_EVENT, RATE_EVENT, BUSY_BODY)) {
            val local = serve(200, body)
            assertTrue("$path $body", send(hosted(path, local), local) is ChatDispatchResult.Failure)
            assertEquals("$path $body", 1, bodies.size)
        }
    }

    @Test fun onlyAHostedReplyThatBeganSaysItMayBeCounted() {
        fun says(path: String, status: Int, body: String, own: Boolean = false): Int {
            val local = serve(status, body)
            val failure = send(if (own) config(path, local) else hosted(path, local), local) as ChatDispatchResult.Failure
            return failure.error.userMessage.split(NetworkErrorClassifier.MAY_COUNT_IT).size - 1
        }
        // Anthropic's address in these tests is the local server, so it can't stand for a hosted one here.
        for (path in paths - "anthropic") {
            val begun = if (path == "responses") listOf(RESPONSES_BUSY) else listOf(BUSY_EVENT, RATE_EVENT, BUSY_BODY)
            for (body in begun) assertEquals("$path $body", 1, says(path, 200, body))
            assertEquals(path, 0, says(path, 503, BUSY_BODY))
        }
        assertEquals(0, says("chat", 200, BUSY_EVENT, own = true))
    }

    /** What the chat's spending keeps as a request with an unknown cost, through the code that really sends it. */
    @Test fun onlyAHostedRequestThatWasNotClearlyRefusedMayBeCharged() {
        fun charged(path: String, status: Int, body: String, own: Boolean = false): Boolean {
            val local = serve(status, body)
            val failure = send(if (own) config(path, local) else hosted(path, local), local) as ChatDispatchResult.Failure
            return failure.mayBeCharged
        }
        val plain = "{\"error\":{\"message\":\"No\"}}"
        for (path in paths - "anthropic") {
            for (status in listOf(400, 401, 403, 404, 413, 429, 503, 529)) assertFalse("$path $status", charged(path, status, plain))
            for (status in listOf(408, 500, 502, 504)) assertTrue("$path $status", charged(path, status, plain))
            for (body in listOf(BUSY_BODY, "", "{}")) assertTrue("$path 200 '$body'", charged(path, 200, body))
        }
        for (path in listOf("chat", "responses")) {
            assertFalse(path, charged(path, 500, plain, own = true))
            assertFalse(path, charged(path, 200, "{}", own = true))
        }
    }

    @Test fun aClearRefusalInsideA200ReplyCostsNoMoreThanWithItsOwnStatus() {
        fun failed(path: String, status: Int, body: String, then: Pair<Int, String> = status to body): ChatDispatchResult.Failure {
            val local = serve(status, body, then)
            return send(hosted(path, local), local) as ChatDispatchResult.Failure
        }
        fun error(code: Int, message: String) = "{\"error\":{\"code\":$code,\"message\":\"$message\"}}"
        val refusals = listOf(error(401, "Bad key"), error(402, "Payment required"), error(403, "Not allowed"),
            error(404, "No such model"), error(429, "insufficient_quota"))
        for (path in paths - "anthropic") {
            for (body in refusals) for (failure in listOf(failed(path, 200, body), failed(path, 503, BUSY_BODY, then = 200 to body))) {
                assertFalse("$path $body ${failure.error.category}", failure.mayBeCharged)
                assertFalse("$path $body", failure.error.userMessage.contains(NetworkErrorClassifier.MAY_COUNT_IT))
            }
            // Not clear: the model may have started on it.
            assertTrue(path, failed(path, 200, error(400, "Something is wrong")).mayBeCharged)
        }
        // With some of the answer already written, it was more than a refusal, and the error says so too.
        val cut = failed("chat", 200, "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Half an ans\"}}]}\n\n" +
            "data: ${error(429, "insufficient_quota")}\n\n")
        assertTrue(cut.mayBeCharged)
        assertTrue(cut.error.userMessage, cut.error.userMessage.contains(NetworkErrorClassifier.MAY_COUNT_IT))
    }

    @Test fun anAnthropicReplyThatBeganAndThenFailedAsBusyIsNotAskedAgain() {
        val local = serve(200, BEGUN)
        val failure = send(hosted("anthropic", local), local) as ChatDispatchResult.Failure
        assertEquals(1, bodies.size)
        assertTrue(failure.started)
    }

    @Test fun aRefusalThenABusyErrorInsideTheNextReplyStopsThere() {
        val local = serve(503, BUSY_BODY, then = 200 to BUSY_EVENT)
        assertTrue((send(hosted("chat", local), local) as ChatDispatchResult.Failure).started)
        assertEquals(2, bodies.size)
    }

    @Test fun theUsersOwnServerIsStillAskedAgainEitherWay() {
        for ((status, body) in listOf(503 to BUSY_BODY, 200 to BUSY_EVENT)) {
            val local = serve(status, body)
            send(config("chat", local), local)
            assertEquals("$status", 2, bodies.size)
        }
    }

    @Test fun aModelServerOnTheWifiGetsOneMoreRequestAtMost() {
        fun posts(status: Int, body: String, withInstructions: Boolean = false): Int {
            val local = serve(status, body)
            val messages = listOfNotNull(
                message(SystemPromptPolicy.MESSAGE_ID, MessageRole.SYSTEM, "Be brief.").takeIf { withInstructions },
                message("u", MessageRole.USER, "Hi"))
            assertTrue(send(config("chat", "http://192.168.77.10:${server!!.address.port}", stream = false), local, messages)
                is ChatDispatchResult.Failure)
            return bodies.size
        }
        assertEquals(1, posts(500, """{"error":{"message":"Something broke"}}""", withInstructions = true))
        assertEquals(1, posts(408, "{}"))
        assertEquals(2, posts(503, BUSY_BODY))
        assertEquals("A template with no system role", 2,
            posts(500, """{"error":"Error rendering prompt with jinja template: System role not supported"}""", withInstructions = true))
        assertTrue(bodies[0].contains("\"system\""))
        assertFalse(bodies[1].contains("\"system\""))
    }

    /** Sends 40 photos in two parts through [path]; every part fails the same way. */
    private fun readPhotos(path: String, status: Int, body: String): ProviderFailure {
        val local = serve(status, body)
        val config = hosted(path, local)
        val backend = router(local)
        val photos = (1..40).map { AttachmentManifestItem("p$it", "p$it.jpg", "image/jpeg", 3L, "file:/tmp/p$it.jpg") }
        val outcome = runBlocking {
            PhotoBatchReader(DispatchImagePacker(Sheets)) {}.prepare(
                ChatDispatchRequest("c", "m", listOf(message("u", MessageRole.USER, "Read", photos)), photos), 8, "s",
                send = { part -> backend.sendChat(part, config, "key") {} })
        }
        return ProviderFailure(bodies.size, (outcome as PhotoBatchReader.Outcome.Failed).failure.error.userMessage)
    }

    private class ProviderFailure(val posts: Int, val message: String)

    @Test fun aHostedPhotoPartIsSentTwiceAtMostAndOnlyAfterARefusal() {
        for (path in paths) {
            for (status in listOf(429, 503, 529)) {
                val refused = readPhotos(path, status, BUSY_BODY)
                assertEquals("$path $status: two parts, two sends each", 4, refused.posts)
                assertFalse(refused.message, refused.message.contains(PhotoBatchReader.MAY_STILL_COUNT))
            }
            for (body in listOf(BUSY_EVENT, BUSY_BODY)) {
                val begun = readPhotos(path, 200, body)
                assertEquals("$path: two parts, one send each", 2, begun.posts)
                assertTrue(begun.message, begun.message.contains(PhotoBatchReader.MAY_STILL_COUNT))
            }
        }
    }

    private object Sheets : ImageSheetComposer {
        override suspend fun compose(items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit) =
            AttachmentManifestItem("sheet$firstNumber", "grid", "image/jpeg", 3L, "file:/tmp/sheet$firstNumber.jpg")
        override fun discard(item: AttachmentManifestItem) = Unit
    }

    private companion object {
        const val BUSY_BODY = """{"error":{"type":"overloaded_error","message":"Busy"}}"""
        const val BUSY_EVENT = "event: error\ndata: {\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Busy\"}}\n\n"
        const val RESPONSES_BUSY = "data: {\"type\":\"error\",\"code\":\"overloaded_error\",\"message\":\"Busy\"}\n\n"
        const val RATE_EVENT = "event: error\ndata: {\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\",\"message\":\"Too many requests per minute\"}}\n\n"
        const val BEGUN = "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"id\":\"m\"," +
            "\"usage\":{\"input_tokens\":900,\"output_tokens\":1}}}\n\n" + BUSY_EVENT
    }
}
