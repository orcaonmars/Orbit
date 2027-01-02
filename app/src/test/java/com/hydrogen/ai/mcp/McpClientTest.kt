package com.hydrogen.ai.mcp

import com.hydrogen.ai.mcp.FakeMcpServer.Style
import com.hydrogen.ai.model.LocalServerPresets
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpClientTest {
    private val nothing = JsonObject(emptyMap())
    private val quick = McpLimits(connectMs = 2_000, requestMs = 5_000, callMs = 5_000)

    private fun trouble(address: String, limits: McpLimits = quick, block: suspend McpSession.() -> Unit = {}): McpProblem =
        runBlocking { runCatching { withMcpServer(address, null, limits, block) } }.exceptionOrNull() as? McpProblem
            ?: throw AssertionError("expected a problem")

    @Test
    fun listsAndCallsOverBothReplyStyles() {
        for (style in listOf(Style.JSON, Style.EVENTS)) FakeMcpServer(style).use { server ->
            server.token = "secret"
            val (tools, result) = runBlocking {
                withMcpServer(server.url, "secret", quick) { tools() to call("echo", buildJsonObject { put("text", "hé") }) }
            }
            assertEquals(McpTool("echo", "Echo", "Says it back", tools.single().inputSchema), tools.single())
            assertEquals(McpResult("done", failed = false), result)
            assertEquals(listOf("initialize", "notifications/initialized", "tools/list", "tools/call"), server.methods())
            assertTrue(""""arguments":{"text":"hé"}""" in server.calls().single().body)
            // The first message has no session yet. Every later one names the session and the agreed version.
            assertNull(server.seen[0].headers["mcp-session-id"])
            server.seen.drop(1).take(3).forEach {
                assertEquals("session-1", it.headers["mcp-session-id"])
                assertEquals("2025-06-18", it.headers["mcp-protocol-version"])
            }
            server.waitFor("the session to end") { server.seen.any { it.verb == "DELETE" } }
            assertTrue(server.seen.all { it.headers["authorization"] == "Bearer secret" && it.headers["user-agent"] == "Pagoda" })
        }
    }

    @Test
    fun fallsBackToTheOlderTransport() = FakeMcpServer(Style.OLDER).use { server ->
        server.version = "2024-11-05"
        val text = runBlocking { withMcpServer(server.url, null, quick) { tools(); call("echo", nothing).text } }
        assertEquals("done", text)
        assertEquals(1, server.calls().size)
        assertEquals(1, server.seen.count { it.verb == "GET" })
        assertTrue(server.calls().single().path == "/messages?id=7")
    }

    @Test
    fun theOlderTransportNeverSendsMessagesToAnotherServer() = FakeMcpServer(Style.OLDER).use { server ->
        FakeMcpServer().use { other ->
            server.endpoint = other.url
            assertEquals(McpTrouble.NOT_FOUND, trouble(server.url).trouble)
            assertTrue(other.seen.isEmpty())
        }
    }

    @Test
    fun aRedirectIsRefusedAndTheTokenStaysHere() = FakeMcpServer().use { server ->
        FakeMcpServer().use { other ->
            server.answer = { exchange, _ -> exchange.responseHeaders.add("Location", other.url); server.reply(exchange, 307); true }
            assertEquals(McpTrouble.MOVED, trouble(server.url).trouble)
            assertTrue(other.seen.isEmpty())
        }
    }

    @Test
    fun askingForSignInCarriesTheHint() = FakeMcpServer().use { server ->
        server.token = "secret"
        val problem = trouble(server.url)
        assertEquals(McpTrouble.SIGN_IN, problem.trouble)
        assertEquals("${server.origin}/.well-known/oauth-protected-resource/mcp", problem.signInHint)
        assertNull(signInHint("""Bearer resource_metadata="http://example.com/x""""))
        assertNull(signInHint("Basic realm=\"x\""))
    }

    @Test
    fun aLostReplyNeverRunsTheToolAgain() = FakeMcpServer().use { server ->
        // The server ran the tool, then the connection dropped before the reply.
        server.answer = { exchange, request -> (request.method == "tools/call").also { if (it) exchange.close() } }
        assertEquals(McpTrouble.UNREACHABLE, trouble(server.url) { tools(); call("echo", nothing) }.trouble)
        Thread.sleep(300)
        assertEquals(1, server.calls().size)
    }

    @Test
    fun stopEndsTheCallAtOnceAndTellsTheServer() {
        for (style in listOf(Style.JSON, Style.OLDER)) FakeMcpServer(style).use { server ->
            server.result = { Thread.sleep(8_000); "{}" }
            runBlocking {
                val work = async(Dispatchers.IO) { withMcpServer(server.url, null, McpLimits()) { call("echo", nothing) } }
                server.waitFor("the call") { server.calls().isNotEmpty() }
                val took = measureTimeMillis { work.cancel(); work.join() }
                assertTrue("$style took $took ms", took < 3_000)
                assertTrue(work.isCancelled)
            }
            server.waitFor("the cancel message") { "notifications/cancelled" in server.methods() }
            assertEquals(1, server.calls().size)
        }
    }

    @Test
    fun aSlowServerTimesOut() = FakeMcpServer().use { server ->
        server.result = { Thread.sleep(4_000); "{}" }
        assertEquals(McpTrouble.TIMEOUT, trouble(server.url, quick.copy(callMs = 300)) { call("echo", nothing) }.trouble)
        assertEquals(1, server.calls().size)
    }

    @Test
    fun oversizedAndUnreadableRepliesAreRefused() = FakeMcpServer().use { server ->
        server.result = { """{"content":[{"type":"text","text":"${"x".repeat(1_100_000)}"}]}""" }
        assertEquals(McpTrouble.TOO_MUCH, trouble(server.url) { call("echo", nothing) }.trouble)
        server.answer = { exchange, _ -> server.reply(exchange, 200, "<html>Sign in</html>", "text/html"); true }
        assertEquals(McpTrouble.UNREADABLE, trouble(server.url).trouble)
        server.answer = { exchange, _ -> server.reply(exchange, 200, "not json"); true }
        assertEquals(McpTrouble.UNREADABLE, trouble(server.url).trouble)
        server.answer = { exchange, _ -> server.reply(exchange, 503); true }
        assertEquals(McpTrouble.SERVER, trouble(server.url).trouble)
    }

    @Test
    fun anUnknownProtocolVersionIsRefused() = FakeMcpServer().use { server ->
        server.version = "1999-01-01"
        assertEquals(McpTrouble.UNREADABLE, trouble(server.url).trouble)
    }

    @Test
    fun theServerCannotAskOrbitForAnything() = FakeMcpServer(Style.EVENTS).use { server ->
        server.before = "data: {\"jsonrpc\":\"2.0\",\"id\":\"q\",\"method\":\"sampling/createMessage\",\"params\":{}}\n\n" +
            "data: {\"jsonrpc\":\"2.0\",\"id\":\"p\",\"method\":\"ping\"}\n\n"
        assertEquals("done", runBlocking { withMcpServer(server.url, null, quick) { call("echo", nothing).text } })
        fun repliesTo(id: String) = server.seen.mapNotNull { it.message }.filter { it["id"]?.jsonPrimitive?.content == id }
        server.waitFor("both answers") { repliesTo("q").isNotEmpty() && repliesTo("p").isNotEmpty() }
        assertTrue(repliesTo("q").all { "error" in it })
        assertTrue(repliesTo("p").all { "result" in it })
    }

    @Test
    fun readsPagesAndLeavesOutBrokenTools() = FakeMcpServer().use { server ->
        server.answer = { exchange, request ->
            (request.method == "tools/list").also {
                if (it) {
                    val last = "\"cursor\":\"two\"" in request.body
                    val body = if (last) """{"tools":[{"name":"b","inputSchema":{}},{"name":"a","description":"again","inputSchema":{}}]}"""
                    else """{"tools":[{"name":"a","inputSchema":{}},{"name":"","inputSchema":{}},{"name":"no-schema"},7],"nextCursor":"two"}"""
                    server.reply(exchange, 200, """{"jsonrpc":"2.0","id":${request.message!!["id"]},"result":$body}""")
                }
            }
        }
        val tools = runBlocking { withMcpServer(server.url, null, quick) { tools() } }
        assertEquals(listOf("a", "b"), tools.map { it.name })
        assertEquals("", tools.first().description)
    }

    @Test
    fun resultsBecomeText() = FakeMcpServer().use { server ->
        fun read(result: String): McpResult {
            server.result = { result }
            return runBlocking { withMcpServer(server.url, null, quick) { call("echo", nothing) } }
        }
        assertEquals(McpResult("a\n[image left out]\n[link: x://y]\nin file", true), read("""{"isError":true,"content":[{"type":"text","text":"a"},
            {"type":"image","data":"zz"},{"type":"resource_link","uri":"x://y"},{"type":"resource","resource":{"uri":"f","text":"in file"}}]}""".replace("\n", "")))
        assertEquals(McpResult("""{"n":1}""", false), read("""{"content":[],"structuredContent":{"n":1}}"""))
        server.answer = { exchange, request ->
            (request.method == "tools/call").also {
                if (it) server.reply(exchange, 200, """{"jsonrpc":"2.0","id":${request.message!!["id"]},"error":{"code":-32602,"message":"No such tool"}}""")
            }
        }
        val problem = trouble(server.url) { call("echo", nothing) }
        assertEquals(McpTrouble.DECLINED to "No such tool", problem.trouble to problem.detail)
    }

    @Test
    fun onlySafeAddressesAreUsed() {
        listOf("https://example.com/mcp", "http://localhost:3000/mcp", "http://127.0.0.1/x").forEach { assertNotNull(it, mcpAddress(it)) }
        listOf("http://example.com/mcp", "https://user:pw@example.com/", "https://example.com/#x", "file:///etc/hosts", "https://", "mcp", "")
            .forEach { assertNull(it, mcpAddress(it)) }
        assertEquals(McpTrouble.ADDRESS, trouble("http://example.com/mcp").trouble)
        assertFalse(mcpAddress("HTTPS://Example.com/mcp") == null)
    }

    @Test
    fun theEmulatorAddressIsPlainHttpOnlyInTheEmulator() {
        val previous = LocalServerPresets.pcHost
        try {
            LocalServerPresets.pcHost = LocalServerPresets.DEVICE_HOST
            assertNull(mcpAddress("http://10.0.2.2:3000/mcp"))
            assertEquals(McpTrouble.ADDRESS, trouble("http://10.0.2.2:3000/mcp").trouble)
            assertNotNull(mcpAddress("https://10.0.2.2:3000/mcp"))
            LocalServerPresets.pcHost = LocalServerPresets.EMULATOR_HOST
            assertNotNull(mcpAddress("http://10.0.2.2:3000/mcp"))
        } finally {
            LocalServerPresets.pcHost = previous
        }
    }
}
