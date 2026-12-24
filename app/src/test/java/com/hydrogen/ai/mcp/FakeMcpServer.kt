package com.hydrogen.ai.mcp

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A small MCP server on this computer. It keeps every request it saw, so tests can check what was sent and how often. */
class FakeMcpServer(private val style: Style = Style.JSON) : AutoCloseable {
    enum class Style { JSON, EVENTS, OLDER }

    class Seen(val verb: String, val path: String, val headers: Map<String, String>, val body: String) {
        val message: JsonObject? = body.takeIf { it.startsWith("{") }?.let { Json.parseToJsonElement(it).jsonObject }
        val method: String? = message?.get("method")?.jsonPrimitive?.content
    }

    val seen = CopyOnWriteArrayList<Seen>()
    /** Set to answer a request by hand. Return true when it was handled. */
    var answer: (HttpExchange, Seen) -> Boolean = { _, _ -> false }
    var tools: String = """{"tools":[{"name":"echo","title":"Echo","description":"Says it back","inputSchema":{"type":"object"}}]}"""
    var result: (JsonObject) -> String = { """{"content":[{"type":"text","text":"done"}]}""" }
    var version = "2025-06-18"
    var sessionId: String? = "session-1"
    var token: String? = null
    var endpoint = "/messages?id=7"
    /** Sent on the reply stream before the answer. */
    var before = ""

    private val stream = LinkedBlockingQueue<String>()
    private val closed = CountDownLatch(1)
    private val threads = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = threads
        createContext("/") { exchange -> runCatching { handle(exchange) }; exchange.close() }
        start()
    }
    val origin get() = "http://127.0.0.1:${server.address.port}"
    val url get() = "$origin/mcp"

    fun methods() = seen.mapNotNull { it.method }
    fun calls() = seen.filter { it.method == "tools/call" }
    fun waitFor(what: String, found: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!found()) {
            check(System.nanoTime() < end) { "Waited too long for $what; saw ${seen.map { it.verb + " " + it.body }}" }
            Thread.sleep(10)
        }
    }

    fun reply(exchange: HttpExchange, status: Int, body: String = "", type: String = "application/json") {
        exchange.responseHeaders.add("Content-Type", type)
        val bytes = body.toByteArray()
        exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        if (bytes.isNotEmpty()) exchange.responseBody.write(bytes)
    }

    private fun handle(exchange: HttpExchange) {
        val request = Seen(
            exchange.requestMethod, exchange.requestURI.toString(),
            exchange.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() },
            exchange.requestBody.readBytes().decodeToString()
        )
        seen += request
        if (answer(exchange, request)) return
        if (token != null && request.headers["authorization"] != "Bearer $token") {
            exchange.responseHeaders.add("WWW-Authenticate", """Bearer resource_metadata="$origin/.well-known/oauth-protected-resource/mcp"""")
            return reply(exchange, 401)
        }
        if (style == Style.OLDER && request.verb == "GET") return holdStream(exchange)
        if (style == Style.OLDER && request.path != endpoint) return reply(exchange, 405)
        if (request.verb != "POST") return reply(exchange, if (request.verb == "DELETE") 200 else 405)
        val id = request.message?.get("id")?.takeIf { request.method != null } ?: return reply(exchange, 202)
        val result = when (request.method) {
            "initialize" -> """{"protocolVersion":"$version","capabilities":{"tools":{}},"serverInfo":{"name":"fake","version":"1"}}"""
            "tools/list" -> tools
            else -> result(request.message["params"]!!.jsonObject)
        }
        val text = """{"jsonrpc":"2.0","id":$id,"result":$result}"""
        if (request.method == "initialize") sessionId?.takeIf { style != Style.OLDER }?.let { exchange.responseHeaders.add("Mcp-Session-Id", it) }
        when (style) {
            Style.JSON -> reply(exchange, 200, text)
            Style.EVENTS -> reply(exchange, 200, "$before: a comment\r\nevent: message\r\ndata: $text\r\n\r\n", "text/event-stream; charset=utf-8")
            Style.OLDER -> { reply(exchange, 202, "Accepted", "text/plain"); stream += "event: message\ndata: $text\n\n" }
        }
    }

    private fun holdStream(exchange: HttpExchange) {
        exchange.responseHeaders.add("Content-Type", "text/event-stream")
        exchange.sendResponseHeaders(200, 0)
        stream += "event: endpoint\ndata: $endpoint\n\n"
        while (closed.count > 0) {
            val next = stream.poll(50, TimeUnit.MILLISECONDS) ?: ":\n\n"
            exchange.responseBody.write(next.toByteArray())
            exchange.responseBody.flush()
        }
    }

    override fun close() {
        closed.countDown()
        server.stop(0)
        threads.shutdownNow()
    }
}
