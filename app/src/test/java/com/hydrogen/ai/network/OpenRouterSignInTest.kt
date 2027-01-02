package com.hydrogen.ai.network

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.*
import org.junit.Test

class OpenRouterSignInTest {
    private val key = "sk-or-v1-fixture-secret"
    private val source = "fixture-code"

    private class Connection(url: URL, val status: Int, val body: String) : HttpURLConnection(url) {
        var closed = false
        val sent = ByteArrayOutputStream()
        override fun connect() {}
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getInputStream() = body.byteInputStream()
        override fun getOutputStream() = sent
    }

    @Test fun headlessFlowUsesAnS256ChallengeAndDoesNotExposeTheVerifierOrUseASecretCallback() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val signIn = OpenRouterSignIn(newVerifier = { verifier })
        assertEquals("https://openrouter.ai/auth?code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM" +
            "&code_challenge_method=S256&key_label=Pagoda&limit=1", signIn.begin())
        val live = OpenRouterSignIn()
        assertNotEquals(live.begin(), live.begin())
    }

    @Test fun pasteBackExchangesOnlyOnceThenReadsExactKeyAndOnlyReleasesItWithVerifiedMonthlyLimit() = runBlocking {
        val seen = mutableListOf<Connection>()
        val api = OpenRouterSignInHttp { url ->
            Connection(url, 200, if (seen.isEmpty()) """{"key":"$key"}""" else
                """{"data":{"limit":0.50,"limit_reset":"monthly"}}""").also { seen += it }
        }
        val signIn = OpenRouterSignIn(api, newVerifier = { "test-verifier" })
        signIn.begin()
        val result = signIn.finish("  $source  ") as OpenRouterSignIn.Result.Connected
        assertEquals(key, result.key)
        assertFalse(result.toString().contains(key))
        assertFalse(signIn.canRecheck)
        assertSame(OpenRouterSignIn.Result.Restart, signIn.finish(source))
        assertSame(OpenRouterSignIn.Result.Restart, signIn.recheck())
        assertEquals(listOf("https://openrouter.ai/api/v1/auth/keys", "https://openrouter.ai/api/v1/key"), seen.map { it.url.toString() })
        val (exchange, info) = seen
        assertTrue(seen.all { it.closed && !it.instanceFollowRedirects && !it.useCaches })
        assertEquals("POST", exchange.requestMethod)
        assertNull(exchange.getRequestProperty("Authorization"))
        val body = Json.parseToJsonElement(exchange.sent.toString("UTF-8")).jsonObject
        assertEquals(setOf("code", "code_verifier", "code_challenge_method"), body.keys)
        assertEquals(source, body.getValue("code").jsonPrimitive.content)
        assertEquals("test-verifier", body.getValue("code_verifier").jsonPrimitive.content)
        assertEquals("S256", body.getValue("code_challenge_method").jsonPrimitive.content)
        assertEquals("GET", info.requestMethod)
        assertEquals("Bearer $key", info.getRequestProperty("Authorization"))
        assertEquals(0, info.sent.size())
    }

    @Test fun metadataMustConfirmAnActualSmallLimitAndRetryDoesNotIssueAnotherKey() = runBlocking {
        for (data in listOf("""{"limit":null,"limit_reset":"monthly"}""","""{"limit":"1","limit_reset":"monthly"}""",
            """{"limit":-1,"limit_reset":"monthly"}""","""{"limit":1.01,"limit_reset":"monthly"}""",
            """{"limit":1,"limit_reset":"hourly"}""","""{"limit":1,"limit_reset":1}""","""{}""")) {
            val seen = mutableListOf<Connection>()
            val signIn = OpenRouterSignIn(OpenRouterSignInHttp { url -> Connection(url, 200, when (seen.size) {
                0 -> """{"key":"$key"}"""
                1 -> """{"data":$data}"""
                else -> """{"data":{"limit":1,"limit_reset":"monthly"}}"""
            }).also { seen += it } })
            signIn.begin()
            val adjust = signIn.finish(source) as OpenRouterSignIn.Result.AdjustLimit
            assertTrue(signIn.canRecheck)
            assertEquals("https://openrouter.ai/keys/47d8cb91d0c18545a76253eed6ac0e0f800c4784fa4bad517e4122b5cd53d8c9", adjust.settingsUrl)
            assertEquals(key, (signIn.recheck() as OpenRouterSignIn.Result.Connected).key)
            assertEquals(listOf("/api/v1/auth/keys", "/api/v1/key", "/api/v1/key"), seen.map { it.url.path })
        }
    }

    @Test fun aLimitOfADollarOrLessIsAcceptedHoweverItResets() = runBlocking {
        for (reset in listOf("", ""","limit_reset":null""", ""","limit_reset":"daily"""", ""","limit_reset":"weekly"""",
            ""","limit_reset":"monthly"""")) for (limit in listOf("0", "0.5", "1", "1.00")) {
            var calls = 0
            val signIn = OpenRouterSignIn(OpenRouterSignInHttp { url -> Connection(url, 200,
                if (calls++ == 0) """{"key":"$key"}""" else """{"data":{"limit":$limit$reset}}""") })
            signIn.begin()
            assertEquals("$limit$reset", key, (signIn.finish(source) as OpenRouterSignIn.Result.Connected).key)
        }
    }

    @Test fun theBrowserReturnsACodeOnlyToTheAttemptThatAskedForIt() {
        val callback = OpenRouterReturn.callback("io.github.orcaonmars.orbit")
        var now = 0L
        val signIn = OpenRouterSignIn(now = { now }, newVerifier = { "test-verifier" }, newState = { "state-1" })
        val page = signIn.begin(callback)
        assertTrue(page.endsWith("&limit=1&callback_url=io.github.orcaonmars.orbit%3A%2F%2Fopenrouter&state=state-1"))
        assertFalse("The verifier never leaves the phone", page.contains("test-verifier"))
        for (wrong in listOf("$callback?code=$source", "$callback?code=$source&state=state-2", "$callback?state=state-1",
            "$callback?code=a&code=b&state=state-1", "$callback?code=a%20b&state=state-1", "$callback.evil?code=$source&state=state-1",
            "other.app://openrouter?code=$source&state=state-1", "$callback?code=${"a".repeat(5000)}&state=state-1")) {
            assertNull(wrong.take(80), signIn.codeFrom(wrong))
        }
        assertEquals("A wrong answer leaves the attempt open", source, signIn.codeFrom("$callback?code=$source&state=state-1"))
        now = 600_000
        assertNull(signIn.codeFrom("$callback?code=$source&state=state-1"))
        // A code shown for pasting never had an address to come back to.
        signIn.begin()
        assertNull(signIn.codeFrom("$callback?code=$source&state=state-1"))
    }

    @Test fun onlyOpenRoutersOwnAddressIsTakenFromTheToolServers() {
        val app = "io.github.orcaonmars.orbit"
        assertFalse(OpenRouterReturn.offer(app, "$app:/tool-sign-in?code=x&state=y"))
        assertNull(OpenRouterReturn.address.value)
        assertTrue(OpenRouterReturn.offer(app, "$app://openrouter?code=x&state=y"))
        assertEquals("$app://openrouter?code=x&state=y", OpenRouterReturn.address.value)
        OpenRouterReturn.clear()
        assertNull(OpenRouterReturn.address.value)
    }

    @Test fun expiredOrCancelledAttemptAndPastedKeyOrUrlNeverReachTheExchange() = runBlocking {
        var now = 0L
        val signIn = OpenRouterSignIn(OpenRouterSignInHttp { error("Must not contact provider") }, now = { now })
        signIn.begin()
        for (secret in listOf(key, "AQ.fixture12345.sig", "AIza" + "z".repeat(35),
            "gsk_" + "1".repeat(30), "xai-" + "2".repeat(30), "sk-ant-fixture-secret")) {
            assertSame(OpenRouterSignIn.Result.Restart, signIn.finish(secret))
        }
        assertSame(OpenRouterSignIn.Result.Restart, signIn.finish("https://example.invalid/?code=test"))
        now = 600_000
        assertSame(OpenRouterSignIn.Result.Restart, signIn.finish(source))
        signIn.begin()
        signIn.cancel()
        assertSame(OpenRouterSignIn.Result.Restart, signIn.finish(source))
        assertSame(OpenRouterSignIn.Result.Restart, signIn.recheck())
    }

    @Test fun duplicateSubmitAndReplacedSessionCannotReleaseAnOldKey() = runBlocking {
        val checking = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val api = object : OpenRouterSignInApi {
            override suspend fun exchange(code: String, verifier: String): String = key
            override suspend fun confirmLimit(key: String): Boolean {
                checking.complete(Unit); resume.await(); return true
            }
        }
        val signIn = OpenRouterSignIn(api)
        signIn.begin()
        val stale = async { signIn.finish(source) }
        checking.await()
        assertSame(OpenRouterSignIn.Result.Restart, signIn.finish(source))
        assertSame(OpenRouterSignIn.Result.Restart, signIn.recheck())
        signIn.begin()
        resume.complete(Unit)
        assertSame(OpenRouterSignIn.Result.Restart, stale.await())
        assertFalse(signIn.canRecheck)
    }

    @Test fun networkErrorDuringMetadataCheckKeepsOnlyTheSamePendingKeyForRecheck() = runBlocking {
        val seen = mutableListOf<Connection>()
        val signIn = OpenRouterSignIn(OpenRouterSignInHttp { url ->
            Connection(url, if (seen.size == 1) 503 else 200, when (seen.size) {
                0 -> """{"key":"$key"}"""
                1 -> "private diagnostic"
                else -> """{"data":{"limit":1,"limit_reset":"monthly"}}"""
            }).also { seen += it }
        })
        signIn.begin()
        assertSame(OpenRouterSignIn.Result.Unavailable, signIn.finish(source))
        assertTrue(signIn.canRecheck)
        assertEquals(key, (signIn.recheck() as OpenRouterSignIn.Result.Connected).key)
        assertEquals(listOf("POST", "GET", "GET"), seen.map { it.requestMethod })
    }

    @Test fun cancelledPendingExchangeNeverInspectsOrReleasesItsLateKey() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val signIn = OpenRouterSignIn(object : OpenRouterSignInApi {
            override suspend fun exchange(code: String, verifier: String): String {
                started.complete(Unit); finish.await(); return key
            }
            override suspend fun confirmLimit(key: String): Boolean = error("Cancelled key must be discarded")
        })
        signIn.begin()
        val old = async { signIn.finish(source) }
        started.await()
        signIn.cancel()
        finish.complete(Unit)
        assertSame(OpenRouterSignIn.Result.Restart, old.await())
        assertFalse(signIn.canRecheck)
    }

    @Test fun redirectsBadCodesAndUnexpectedBodiesCannotExposeRawResponses() = runBlocking {
        for ((status, body) in listOf(302 to "", 500 to "sensitive", 403 to "sensitive", 200 to "bad-json-secret",
            200 to """{"key":"not-an-openrouter-key"}""", 200 to "x".repeat(65537))) {
            val calls = AtomicInteger()
            val signIn = OpenRouterSignIn(OpenRouterSignInHttp { url ->
                calls.incrementAndGet(); Connection(url, status, body)
            })
            signIn.begin()
            val result = signIn.finish(source)
            assertTrue(result === OpenRouterSignIn.Result.Restart || result === OpenRouterSignIn.Result.Unavailable)
            assertSame(OpenRouterSignIn.Result.Restart, signIn.finish(source))
            assertEquals(1, calls.get())
            assertFalse(signIn.canRecheck)
        }
    }
}
