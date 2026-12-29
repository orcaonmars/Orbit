package com.hydrogen.ai.network

import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.GoogleModelCatalog
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

/** Executes the production discovery method against synthetic connections, never the Google service. */
class GoogleModelDiscoveryTransportTest {
    private data class Reply(val status: Int = 200, val body: String, val readFailure: String? = null)
    private val config = RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)
    private fun page(id: String, next: String? = null) = "{\"models\":[{\"name\":\"models/$id\",\"supportedGenerationMethods\":[\"generateContent\"]}]" +
        (next?.let { ",\"nextPageToken\":\"$it\"" } ?: "") + "}"
    private class Connection(url: URL, private val reply: Reply) : HttpURLConnection(url) {
        val sentBody = ByteArrayOutputStream()
        override fun getOutputStream() = sentBody
        override fun getContentType() = "application/json"
        var disconnects = 0
        override fun connect() { }
        override fun disconnect() { disconnects++ }
        override fun usingProxy() = false
        override fun getResponseCode() = reply.status
        override fun getInputStream(): InputStream { reply.readFailure?.let { throw IOException(it) }; return ByteArrayInputStream(reply.body.toByteArray()) }
        override fun getErrorStream() = ByteArrayInputStream(reply.body.toByteArray())
    }
    private fun backend(seen: MutableList<Connection>, response: (Int) -> Reply) = HttpGoogleAiStudioBackend(openModelConnection = { url ->
        assertEquals("generativelanguage.googleapis.com", url.host)
        Connection(url, response(seen.size)).also { seen += it }
    })

    @Test fun freeSetupChatKeepsBothKeyFormatsInTheGoogleHeaderOnly() = runTest {
        val model = GoogleModelCatalog.FREE_SETUP_MODEL
        val prompt = ChatMessage("u", "fixture", MessageRole.USER, "First question", 1L)
        val body = """{"candidates":[{"content":{"parts":[{"text":"Fixture answer"}]},"finishReason":"STOP"}]}"""
        for (key in listOf("AQ.made-up-fixture-for-tests", "AIza" + "x".repeat(35))) {
            lateinit var seen: Connection
            val backend = HttpGoogleAiStudioBackend(openChatConnection = { url ->
                Connection(url, Reply(body = body)).also { seen = it }
            })
            val result = backend.sendChat(
                ChatDispatchRequest("fixture", model, listOf(prompt), emptyList(), stream = false),
                config.copy(modelId = model, streamingEnabled = false), key
            ) {} as ChatDispatchResult.Success
            assertEquals("Fixture answer", result.assistantText)
            assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent", seen.url.toString())
            assertEquals(key, seen.getRequestProperty("x-goog-api-key"))
            assertNull(seen.getRequestProperty("Authorization"))
            assertFalse(seen.sentBody.toString("UTF-8").contains(key))
        }
    }

    @Test fun followsEncodedPageTokenAndSortsTheCombinedCatalog() = runTest {
        val seen = mutableListOf<Connection>()
        val token = "next +/&?"
        val backend = backend(seen) { index -> Reply(body = if (index == 0) page("gemini-2.0-flash", token) else page("gemini-2.5-pro")) }
        val result = backend.listModels(config, "synthetic-key") as ModelListResult.Success
        assertEquals(listOf("gemini-2.5-pro", "gemini-2.0-flash"), result.modelIds)
        assertEquals(2, seen.size)
        assertEquals(token, URLDecoder.decode(seen[1].url.query.substringAfter("pageToken="), "UTF-8"))
        assertTrue(seen.all { it.disconnects == 1 && it.getRequestProperty("x-goog-api-key") == "synthetic-key" })
        assertTrue(seen.all { it.url.query.startsWith("pageSize=1000") })
    }

    @Test fun repeatedPageTokenFailsWithoutLoopingOrClaimingACompleteCatalog() = runTest {
        val seen = mutableListOf<Connection>()
        val result = backend(seen) { Reply(body = page("gemini-2.5-flash", "same-token")) }.listModels(config, "synthetic-key")
        assertTrue(result is ModelListResult.Failure)
        assertEquals(2, seen.size)
        assertEquals("Google returned a repeated or invalid model page token. Try again, or type the model name.", (result as ModelListResult.Failure).message)
    }

    @Test fun secondPage429DoesNotBecomeSuccessWithASilentPartialCatalog() = runTest {
        val seen = mutableListOf<Connection>()
        val result = backend(seen) { index -> if (index == 0) Reply(body = page("gemini-2.5-flash", "second"))
            else Reply(429, "{\"error\":{\"code\":429,\"status\":\"RESOURCE_EXHAUSTED\",\"message\":\"Rate limit exceeded\"}}")
        }.listModels(config, "synthetic-key")
        assertTrue(result is ModelListResult.Failure)
        assertEquals(2, seen.size)
        val message = (result as ModelListResult.Failure).message
        assertTrue(message, Regex("limit|quota|requests|wait", RegexOption.IGNORE_CASE).containsMatchIn(message))
    }

    @Test fun secondPage200ErrorDoesNotReturnEarlierModelsOrFollowAnotherToken() = runTest {
        val seen = mutableListOf<Connection>()
        val failure = backend(seen) { index ->
            when (index) {
                0 -> Reply(body = page("gemini-2.5-flash", "second"))
                1 -> Reply(body = """{"models":[],"nextPageToken":"unused","error":{"code":401,"message":"Invalid API key"}}""")
                else -> error("An error envelope must stop pagination")
            }
        }.listModels(config, "synthetic-key") as ModelListResult.Failure

        assertTrue(failure.message, failure.message.contains("key", ignoreCase = true))
        assertFalse(failure.message, failure.message.contains("no chat models", ignoreCase = true))
        assertEquals(2, seen.size)
        assertTrue(seen.all { it.disconnects == 1 })
    }

    @Test fun catalogRequestCountIsBoundedEvenWhenEveryPageHasANewToken() = runTest {
        val seen = mutableListOf<Connection>()
        val result = backend(seen) { index -> Reply(body = page("gemini-2.5-flash", "page-${index + 1}")) }.listModels(config, "synthetic-key")
        assertTrue(result is ModelListResult.Failure)
        assertEquals(10, seen.size)
        assertEquals("Google's model list has too many pages. Type the model name instead.", (result as ModelListResult.Failure).message)
    }

    @Test fun http200ErrorEnvelopeKeepsKeyFailureInsteadOfClaimingNoModels() = runTest {
        val seen = mutableListOf<Connection>()
        val result = backend(seen) { Reply(body = "{\"error\":{\"code\":401,\"message\":\"Invalid API key\"}}") }.listModels(config, "synthetic-key")
        val message = (result as ModelListResult.Failure).message
        assertTrue(message, message.contains("key", ignoreCase = true))
        assertFalse(message, message.contains("no chat models", ignoreCase = true))
    }

    @Test fun malformedAndEmptyCatalogsAreFailuresWithoutAdditionalRequests() = runTest {
        for (body in listOf("not json", "{\"models\":null}", "{\"models\":[]}")) {
            val seen = mutableListOf<Connection>()
            val failure = backend(seen) { Reply(body = body) }.listModels(config, "synthetic-key") as ModelListResult.Failure
            val expected = if (body == "{\"models\":[]}") "Google returned no chat models for this key. Type the model name instead."
                else "Google returned an unreadable model list. Try again, or type the model name."
            assertEquals(expected, failure.message)
            assertEquals(1, seen.size)
        }
    }

    @Test fun malformedOrOversizedTokensStopBeforeAnotherRequest() = runTest {
        for (token in listOf("17", "{}", "[]", "\"${"x".repeat(4097)}\"")) {
            val seen = mutableListOf<Connection>()
            val body = page("gemini-2.5-flash").dropLast(1) + ",\"nextPageToken\":$token}"
            val failure = backend(seen) { Reply(body = body) }.listModels(config, "synthetic-key") as ModelListResult.Failure
            assertEquals(if (token.startsWith("\"")) "Google returned a repeated or invalid model page token. Try again, or type the model name."
                else "Google returned an unreadable model page token. Try again, or type the model name.", failure.message)
            assertEquals(1, seen.size)
        }
    }

    @Test fun emptyTrailingObjectCompletesTheAlreadyCollectedCatalog() = runTest {
        val seen = mutableListOf<Connection>()
        val result = backend(seen) { index -> Reply(body = if (index == 0) page("gemini-2.5-flash", "last") else "{}") }.listModels(config, "synthetic-key")
        assertEquals(listOf("gemini-2.5-flash"), (result as ModelListResult.Success).modelIds)
        assertEquals(2, seen.size); assertTrue(seen.all { it.disconnects == 1 })
    }
    @Test fun firstPage400And403KeyErrorsKeepTheSpecificKeyRecoveryMessage() = runTest {
        for (code in listOf(400, 403)) {
            val seen = mutableListOf<Connection>()
            val body = """{"error":{"code":$code,"status":"INVALID_ARGUMENT","message":"API key not valid","details":[{"reason":"API_KEY_INVALID"}]}}"""
            val result = backend(seen) { Reply(code, body) }.listModels(config, "synthetic-key") as ModelListResult.Failure
            assertEquals("Google didn't accept your API key. Check or replace it in Models and providers.", result.message)
            assertEquals(1, seen.size); assertEquals(1, seen.single().disconnects)
        }
    }

    @Test fun secondPageReadFailureNeverReturnsThePartialCatalog() = runTest {
        val seen = mutableListOf<Connection>()
        val result = backend(seen) { index -> if (index == 0) Reply(body = page("gemini-2.5-flash", "last"))
            else Reply(body = "", readFailure = "synthetic model page reset") }.listModels(config, "synthetic-key")
        assertTrue(result is ModelListResult.Failure)
        val message = (result as ModelListResult.Failure).message
        assertTrue(message, message.contains("Google")); assertFalse(message, message.contains("no chat models"))
        assertEquals(2, seen.size); assertTrue(seen.all { it.disconnects >= 1 })
    }
    @Test fun cancellingGoogleDiscoveryDisconnectsTheBlockedMetadataRequest() = runBlocking {
        val entered = CountDownLatch(1); val disconnected = CountDownLatch(1); val release = CountDownLatch(1)
        val caught = AtomicReference<Throwable?>()
        val connection = object : HttpURLConnection(URL("https://generativelanguage.googleapis.com/v1beta/models")) {
            override fun connect() {}
            override fun usingProxy() = false
            override fun disconnect() { disconnected.countDown(); release.countDown() }
            override fun getResponseCode(): Int { entered.countDown(); check(release.await(4, TimeUnit.SECONDS)); return 200 }
            override fun getInputStream() = ByteArrayInputStream(page("gemini-2.5-flash").toByteArray())
        }
        val backend = HttpGoogleAiStudioBackend(openModelConnection = { connection })
        val job = launch(Dispatchers.IO) { try { backend.listModels(config, "synthetic-key"); fail("Cancelled discovery returned") } catch (error: Throwable) { caught.set(error) } }
        try {
            assertTrue(entered.await(3, TimeUnit.SECONDS)); job.cancel()
            assertTrue("Cancel did not disconnect metadata request", disconnected.await(1, TimeUnit.SECONDS))
            withTimeout(2000) { job.join() }; assertTrue(caught.get() is CancellationException)
        } finally { release.countDown(); job.cancelAndJoin() }
    }
}
