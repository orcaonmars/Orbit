package com.hydrogen.ai.network

import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpRelayModelListTest {

    private fun withModelsServer(
        status: Int,
        body: String,
        seenAuth: AtomicReference<String?> = AtomicReference(null),
        block: (port: Int) -> Unit
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newSingleThreadExecutor()
        server.createContext("/v1/models") { exchange ->
            seenAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            block(server.address.port)
        } finally {
            server.stop(0)
        }
    }

    private fun config(baseUrl: String) = RelayConfig(ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl, "any")

    @Test
    fun localServerListsNormalizedSortedIdsWithoutToken() {
        val auth = AtomicReference<String?>("unset")
        withModelsServer(
            200,
            """{"object":"list","data":[{"id":"qwen2.5-7b"},{"id":" Llama-3 "},{"id":"qwen2.5-7b"},{"id":""}]}""",
            auth
        ) { port ->
            val result = runBlocking {
                HttpGeminiHydrogenRelayBackend().listModels(config("http://127.0.0.1:$port"), null)
            }
            assertEquals(ModelListResult.Success(listOf("Llama-3", "qwen2.5-7b")), result)
            assertNull("No bearer header should be sent without a token", auth.get())
        }
    }

    @Test
    fun remoteHostWithoutTokenFailsWithoutNetwork() {
        val result = runBlocking {
            HttpGeminiHydrogenRelayBackend().listModels(config("https://relay.example.invalid"), "  ")
        }
        assertTrue(result is ModelListResult.Failure)
        assertTrue((result as ModelListResult.Failure).message.contains("API key", ignoreCase = true))
    }

    @Test
    fun httpErrorAndEmptyListAreReportedAsFailures() {
        withModelsServer(401, """{"error":"unauthorized"}""") { port ->
            val result = runBlocking {
                HttpGeminiHydrogenRelayBackend().listModels(config("http://127.0.0.1:$port"), "test-only")
            }
            assertTrue(result is ModelListResult.Failure)
            // Plain words, not a status code: the 401 becomes "didn't accept the key".
            val message = (result as ModelListResult.Failure).message
            assertTrue(message, message.contains("key"))
            assertFalse(message, message.contains("HTTP"))
        }
        withModelsServer(200, """{"data":[]}""") { port ->
            val result = runBlocking {
                HttpGeminiHydrogenRelayBackend().listModels(config("http://127.0.0.1:$port"), null)
            }
            assertTrue(result is ModelListResult.Failure)
        }
    }

    @Test
    fun routingReportsUnsupportedForOtherRoutes() {
        val routing = RoutingChatBackend(HttpGeminiHydrogenRelayBackend(), HttpGeminiHydrogenRelayBackend())
        val offline = runBlocking {
            routing.listModels(RelayConfig(ProviderRoute.LOCAL_OFFLINE, "", "any"), null)
        }
        assertTrue(offline is ModelListResult.Failure)
    }

    /**
     * The server reads the request and never answers (read timeout here is 30s). Cancelling must close the socket and
     * surface as cancellation within a couple of seconds, not as a network-error result after the timeout.
     */
    private fun assertCancelUnblocksSilentServer(path: String, call: suspend (HttpGeminiHydrogenRelayBackend, Int) -> Any?) {
        val requestArrived = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newSingleThreadExecutor()
        server.createContext(path) { exchange ->
            requestArrived.countDown()
            releaseServer.await(30, TimeUnit.SECONDS)
            exchange.close()
        }
        server.start()
        try {
            val port = server.address.port
            val backend = HttpGeminiHydrogenRelayBackend(connectTimeoutMs = 5_000, readTimeoutMs = 30_000)
            runBlocking {
                val deferred = async(Dispatchers.IO) { call(backend, port) }
                assertTrue("request never reached the server", requestArrived.await(5, TimeUnit.SECONDS))
                Thread.sleep(200)
                val startedAt = System.nanoTime()
                deferred.cancel()
                var outcome: Throwable? = null
                withTimeout(5_000) {
                    try { deferred.await() } catch (t: Throwable) { outcome = t }
                }
                val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)
                assertTrue("cancel took ${elapsedMs}ms", elapsedMs < 2_000)
                assertTrue("expected CancellationException, got $outcome", outcome is CancellationException)
            }
        } finally {
            releaseServer.countDown()
            server.stop(0)
        }
    }

    @Test
    fun cancellingListModelsClosesSilentRequestPromptly() {
        assertCancelUnblocksSilentServer("/v1/models") { backend, port ->
            backend.listModels(config("http://127.0.0.1:$port"), null)
        }
    }

    @Test
    fun cancellingHealthCheckClosesSilentRequestPromptly() {
        assertCancelUnblocksSilentServer("/v1/gemini/status") { backend, port ->
            backend.checkHealth(config("http://127.0.0.1:$port"), null)
        }
    }
}
