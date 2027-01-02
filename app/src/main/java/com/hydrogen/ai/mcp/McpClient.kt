package com.hydrogen.ai.mcp

import com.hydrogen.ai.model.LocalServerPresets
import com.hydrogen.ai.network.RequestSteps
import com.hydrogen.ai.network.postOnce
import com.hydrogen.ai.network.withCancellableConnection
import java.io.BufferedReader
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One tool a server offers. Everything in it was written by the server, so none of it is trusted. */
data class McpTool(val name: String, val title: String?, val description: String, val inputSchema: JsonObject)

/** What a tool sent back, as text. [failed] means the server ran the tool and the tool reported a problem. */
data class McpResult(val text: String, val failed: Boolean)

/** Why a server could not be used. The screens turn each kind into a sentence. */
enum class McpTrouble { ADDRESS, UNREACHABLE, TIMEOUT, SIGN_IN, REFUSED, NOT_FOUND, MOVED, SERVER, UNREADABLE, TOO_MUCH, DECLINED }

/** [signInHint] is where the server says its sign-in is described. [detail] is the server's own, untrusted wording. */
class McpProblem(val trouble: McpTrouble, val signInHint: String? = null, val detail: String? = null) :
    IOException(trouble.name)

data class McpLimits(val connectMs: Int = 15_000, val requestMs: Long = 30_000, val callMs: Long = 180_000)

/**
 * Connects to one remote MCP server, runs [block], and disconnects. The server gets JSON-RPC messages by POST
 * ("Streamable HTTP"); one that only knows the older HTTP+SSE transport gets that instead. No message is ever sent
 * twice, because a repeated tools/call could run a tool twice. Stopping the caller closes every socket.
 */
suspend fun <T> withMcpServer(
    address: String,
    token: String? = null,
    limits: McpLimits = McpLimits(),
    block: suspend McpSession.() -> T
): T = withContext(Dispatchers.IO) {
    val url = mcpAddress(address) ?: throw McpProblem(McpTrouble.ADDRESS)
    coroutineScope {
        val session = McpSession(url, token, limits, this)
        try {
            session.open()
            session.block()
        } finally {
            session.close()
        }
    }
}

/**
 * HTTPS, or plain HTTP to this phone itself. 10.0.2.2 counts only inside the emulator: on a real phone it is an
 * ordinary network address, and a token sent there in plain HTTP could be read. Nothing may be hidden in the address.
 */
internal fun mcpAddress(text: String): URL? = runCatching {
    val uri = URI(text.trim())
    val host = uri.host?.lowercase()
    val scheme = uri.scheme?.lowercase()
    if (host.isNullOrEmpty() || uri.rawUserInfo != null || uri.rawFragment != null || text.length > 2048) null
    else if (scheme == "https" || (scheme == "http" && LocalServerPresets.isLocalHost(host))) uri.toURL() else null
}.getOrNull()

private fun URL.origin() = Triple(protocol.lowercase(), host.lowercase(), if (port < 0) defaultPort else port)

class McpSession internal constructor(
    private val url: URL,
    private val token: String?,
    private val limits: McpLimits,
    private val scope: CoroutineScope
) {
    private val ids = AtomicLong()
    @Volatile private var sessionId: String? = null
    @Volatile private var protocol: String? = null
    private var older: OlderTransport? = null

    internal suspend fun open() {
        val result = try {
            initialize()
        } catch (problem: Unsupported) {
            // This server does not take messages at its own address. The older transport starts with a GET.
            older = OlderTransport().also { it.open(problem) }
            initialize()
        }
        val version = result.text("protocolVersion")
        if (version !in versions) throw McpProblem(McpTrouble.UNREADABLE)
        protocol = version
        within(limits.requestMs) { send(message(null, "notifications/initialized", JsonObject(emptyMap())), null) }
    }

    private suspend fun initialize(): JsonObject = request("initialize", buildJsonObject {
        put("protocolVersion", versions.first())
        putJsonObject("capabilities") {}
        putJsonObject("clientInfo") { put("name", "Pagoda"); put("version", "1") }
    })

    /** Every tool the server lists, up to [MAX_TOOLS]. Entries that make no sense or repeat a name are left out. */
    suspend fun tools(): List<McpTool> {
        val found = LinkedHashMap<String, McpTool>()
        var cursor: String? = null
        for (page in 1..MAX_PAGES) {
            val result = request("tools/list", buildJsonObject { cursor?.let { put("cursor", it) } })
            val entries = result["tools"] as? JsonArray ?: throw McpProblem(McpTrouble.UNREADABLE)
            entries.mapNotNull(::readTool).forEach { found.putIfAbsent(it.name, it) }
            val next = result.text("nextCursor")
            if (next.isNullOrEmpty() || next == cursor || found.size >= MAX_TOOLS) break
            cursor = next
        }
        return found.values.take(MAX_TOOLS)
    }

    /** Runs one tool once. After a timeout, a lost connection or Stop, the tool may still have run. */
    suspend fun call(tool: String, arguments: JsonObject): McpResult =
        readResult(request("tools/call", buildJsonObject { put("name", tool); put("arguments", arguments) }, limits.callMs))

    private suspend fun request(method: String, params: JsonObject, timeoutMs: Long = limits.requestMs): JsonObject {
        val id = ids.incrementAndGet()
        // The spec asks for this when a caller stops waiting. It never delays Stop.
        fun gaveUp() {
            if (method != "initialize") farewell(message(null, "notifications/cancelled", buildJsonObject { put("requestId", id) }))
        }
        val answer = try {
            within(timeoutMs) { send(message(id, method, params), id) } ?: throw McpProblem(McpTrouble.UNREADABLE)
        } catch (stopped: CancellationException) {
            gaveUp()
            throw stopped
        } catch (problem: McpProblem) {
            if (problem.trouble == McpTrouble.TIMEOUT) gaveUp()
            throw problem
        }
        (answer["error"] as? JsonObject)?.let {
            throw McpProblem(McpTrouble.DECLINED, detail = it.text("message")?.take(MAX_DETAIL))
        }
        return answer["result"] as? JsonObject ?: throw McpProblem(McpTrouble.UNREADABLE)
    }

    private suspend fun <T> within(timeoutMs: Long, work: suspend () -> T): T = try {
        withTimeout(timeoutMs) { work() }
    } catch (_: CancellationException) {
        // Either the caller was stopped, which must stay a stop, or the time ran out.
        currentCoroutineContext().ensureActive()
        throw McpProblem(McpTrouble.TIMEOUT)
    } catch (_: java.net.SocketTimeoutException) {
        throw McpProblem(McpTrouble.TIMEOUT)
    } catch (problem: McpProblem) {
        throw problem
    } catch (older: Unsupported) {
        throw older
    } catch (_: IOException) {
        currentCoroutineContext().ensureActive()
        throw McpProblem(McpTrouble.UNREACHABLE)
    }

    private suspend fun send(body: JsonObject, id: Long?): JsonObject? {
        val transport = older ?: return post(url, body, id)
        return transport.send(body, id)
    }

    /** Posts one message. With an [id] the reply holds the answer; without one it only has to be accepted. */
    private suspend fun post(target: URL, body: JsonObject, id: Long?): JsonObject? {
        val connection = connect(target)
        try {
            return withCancellableConnection(connection) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setRequestProperty("Accept", "application/json, text/event-stream")
                val first = body.text("method") == "initialize"
                val status = connection.postOnce(body.toString().toByteArray(), RequestSteps())
                check(connection, status, mayBeOlder = first && target === url && older == null)
                if (first && target === url) connection.getHeaderField("Mcp-Session-Id")?.let {
                    if (!sessionShape.matches(it)) throw McpProblem(McpTrouble.UNREADABLE)
                    sessionId = it
                }
                if (id == null) return@withCancellableConnection null
                val input = Capped(connection.inputStream, MAX_REPLY_BYTES)
                when (connection.contentType.orEmpty().substringBefore(';').trim().lowercase()) {
                    "application/json" -> answerIn(input.bufferedReader().use { it.readText() }, id)
                    "text/event-stream" -> input.bufferedReader().use { reader ->
                        var answer: JsonObject? = null
                        while (answer == null) answer = answerIn((readEvent(reader) ?: break).data, id)
                        answer
                    }
                    else -> null
                } ?: throw McpProblem(McpTrouble.UNREADABLE)
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun connect(target: URL) = (target.openConnection() as HttpURLConnection).apply {
        connectTimeout = limits.connectMs
        // The time limit around each request ends it. This only keeps a dead socket from staying open.
        readTimeout = limits.callMs.toInt()
        // A redirect could carry the token to another server.
        instanceFollowRedirects = false
        useCaches = false
        setRequestProperty("User-Agent", "Pagoda")
        token?.let { setRequestProperty("Authorization", "Bearer $it") }
        sessionId?.let { setRequestProperty("Mcp-Session-Id", it) }
        protocol?.let { setRequestProperty("MCP-Protocol-Version", it) }
    }

    private fun check(connection: HttpURLConnection, status: Int, mayBeOlder: Boolean = false) {
        if (status in 200..299) return
        val trouble = when (status) {
            401 -> McpTrouble.SIGN_IN
            403, 407 -> McpTrouble.REFUSED
            404, 405, 410 -> McpTrouble.NOT_FOUND
            408, 504 -> McpTrouble.TIMEOUT
            in 300..399 -> McpTrouble.MOVED
            else -> McpTrouble.SERVER
        }
        if (mayBeOlder && status in setOf(400, 404, 405)) throw Unsupported(trouble)
        throw McpProblem(trouble, signInHint = if (status == 401) signInHint(connection.getHeaderField("WWW-Authenticate")) else null)
    }

    /** The answer to request [id] in a message or a batch. Questions from the server are answered on the way. */
    private fun answerIn(text: String, id: Long): JsonObject? = messagesIn(text).firstOrNull { it.answers() == id }

    private fun messagesIn(text: String): List<JsonObject> {
        val parsed = runCatching { Json.parseToJsonElement(text) }.getOrNull()
        val messages = ((parsed as? JsonArray) ?: listOfNotNull(parsed)).filterIsInstance<JsonObject>()
        for (message in messages) {
            val asked = message["id"] as? JsonPrimitive ?: continue
            val method = message.text("method") ?: continue
            if (asked is JsonNull) continue
            // Pagoda offers servers nothing: no model access, no files, no questions to the person.
            farewell(buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", asked)
                if (method == "ping") putJsonObject("result") {} else putJsonObject("error") {
                    put("code", -32601)
                    put("message", "Not supported by Pagoda.")
                }
            })
        }
        return messages
    }

    private fun JsonObject.answers(): Long? = if ("method" in this) null else (this["id"] as? JsonPrimitive)?.longOrNull

    /** Sends something the caller doesn't wait for, even while it is being stopped. */
    private fun farewell(body: JsonObject) {
        val target = older?.endpoint ?: if (older == null) url else return
        background.launch { withTimeoutOrNull(FAREWELL_MS) { runCatching { post(target, body, null) } } }
    }

    internal fun close() {
        older?.reader?.cancel()
        if (sessionId == null) return
        val connection = connect(url)
        background.launch {
            withTimeoutOrNull(FAREWELL_MS) {
                runCatching { withCancellableConnection(connection) { connection.requestMethod = "DELETE"; connection.responseCode } }
            }
            connection.disconnect()
        }
    }

    /** HTTP+SSE from the first MCP spec: one long GET carries every answer, and its first event says where to POST. */
    private inner class OlderTransport {
        private val address = CompletableDeferred<URL>()
        private val waiting = ConcurrentHashMap<Long, CompletableDeferred<JsonObject>>()
        @Volatile private var ended: IOException? = null
        @Volatile var endpoint: URL? = null
            private set
        var reader: Job? = null
            private set

        /** If this doesn't work either, the first refusal says more than the second. */
        suspend fun open(first: Unsupported) {
            reader = scope.launch(Dispatchers.IO) { listen() }
            endpoint = try {
                within(limits.requestMs) { address.await() }
            } catch (problem: McpProblem) {
                throw if (problem.trouble == McpTrouble.SIGN_IN) problem else McpProblem(first.trouble)
            }
        }

        private suspend fun listen() {
            val connection = connect(url)
            try {
                withCancellableConnection(connection) {
                    connection.readTimeout = 0
                    connection.setRequestProperty("Accept", "text/event-stream")
                    check(connection, connection.responseCode)
                    if (!connection.contentType.orEmpty().startsWith("text/event-stream", ignoreCase = true)) throw McpProblem(McpTrouble.UNREADABLE)
                    Capped(connection.inputStream, MAX_STREAM_BYTES).bufferedReader().use { reader ->
                        while (true) {
                            val event = readEvent(reader) ?: break
                            if (event.name == "endpoint") {
                                // Only the first one counts, and never another server: it would get the token.
                                val target = runCatching { URL(url, event.data.trim()) }.getOrNull()
                                if (target == null || target.origin() != url.origin()) throw McpProblem(McpTrouble.UNREADABLE)
                                address.complete(target)
                            } else messagesIn(event.data).forEach { message ->
                                message.answers()?.let { waiting.remove(it) }?.complete(message)
                            }
                        }
                    }
                }
                fail(McpProblem(McpTrouble.UNREACHABLE))
            } catch (error: IOException) {
                fail(error)
            } finally {
                connection.disconnect()
            }
        }

        private fun fail(error: IOException) {
            ended = error
            address.completeExceptionally(error)
            waiting.values.forEach { it.completeExceptionally(error) }
        }

        suspend fun send(body: JsonObject, id: Long?): JsonObject? {
            val target = endpoint ?: throw McpProblem(McpTrouble.UNREACHABLE)
            if (id == null) return post(target, body, null)
            val answer = CompletableDeferred<JsonObject>()
            waiting[id] = answer
            try {
                ended?.let { throw it }
                post(target, body, null)
                return answer.await()
            } finally {
                waiting.remove(id)
            }
        }
    }

    private companion object {
        /** The newest first: it is the one Pagoda asks for. */
        val versions = listOf("2025-06-18", "2025-11-25", "2025-03-26", "2024-11-05")
        val sessionShape = Regex("[\\x21-\\x7e]{1,256}")
        val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        const val FAREWELL_MS = 3_000L
        const val MAX_PAGES = 20
        const val MAX_TOOLS = 200
        const val MAX_DETAIL = 300
        const val MAX_REPLY_BYTES = 1_000_000L
        const val MAX_STREAM_BYTES = 8_000_000L
    }
}

/** The first message was refused in the way a server with only the older transport refuses it. */
private class Unsupported(val trouble: McpTrouble) : IOException()

private fun message(id: Long?, method: String, params: JsonObject) = buildJsonObject {
    put("jsonrpc", "2.0")
    id?.let { put("id", it) }
    put("method", method)
    put("params", params)
}

internal fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private class ServerEvent(val name: String, val data: String)

/** The next event with data, or null when the stream has ended. An event cut off by the end does not count. */
private fun readEvent(reader: BufferedReader): ServerEvent? {
    var name = "message"
    val data = mutableListOf<String>()
    while (true) {
        val line = (reader.readLine() ?: return null).removePrefix("\uFEFF")
        when {
            line.isEmpty() -> if (data.isNotEmpty()) return ServerEvent(name, data.joinToString("\n")) else name = "message"
            line.startsWith("data:") -> data += line.removePrefix("data:").removePrefix(" ")
            line.startsWith("event:") -> name = line.removePrefix("event:").trim()
        }
    }
}

/** Refuses to read more than [limit] bytes, so a server can't fill the phone's memory. */
internal class Capped(input: InputStream, private var limit: Long) : FilterInputStream(input) {
    override fun read(): Int = super.read().also { if (it >= 0) count(1) }
    override fun read(bytes: ByteArray, offset: Int, length: Int): Int = super.read(bytes, offset, length).also { if (it > 0) count(it) }
    private fun count(bytes: Int) {
        limit -= bytes
        if (limit < 0) throw McpProblem(McpTrouble.TOO_MUCH)
    }
}

private val hint = Regex("resource_metadata\\s*=\\s*\"([^\"]{1,2048})\"", RegexOption.IGNORE_CASE)
internal fun signInHint(challenge: String?): String? = challenge?.let { hint.find(it) }?.groupValues?.get(1)?.takeIf { mcpAddress(it) != null }

private fun readTool(entry: JsonElement): McpTool? {
    val tool = entry as? JsonObject ?: return null
    val name = tool.text("name")?.takeIf { it.isNotBlank() && it.length <= 128 && it.none(Char::isISOControl) } ?: return null
    val schema = tool["inputSchema"] as? JsonObject ?: return null
    val title = tool.text("title") ?: (tool["annotations"] as? JsonObject)?.text("title")
    return McpTool(name, title?.trim()?.take(100)?.ifEmpty { null }, tool.text("description").orEmpty().trim(), schema)
}

/** Pictures, sound and files are named, not shown: the model gets text. */
private fun readResult(result: JsonObject): McpResult {
    val parts = (result["content"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().map { part ->
        val inner = part["resource"] as? JsonObject
        when (val type = part.text("type")) {
            "text" -> part.text("text").orEmpty()
            "resource" -> inner?.text("text") ?: "[file: ${inner?.text("uri").orEmpty()}]"
            "resource_link" -> "[link: ${part.text("uri").orEmpty()}]"
            else -> "[${type ?: "unknown"} left out]"
        }
    }
    val text = parts.joinToString("\n").ifBlank { result["structuredContent"]?.takeIf { it !is JsonNull }?.toString().orEmpty() }
    return McpResult(text, (result["isError"] as? JsonPrimitive)?.booleanOrNull == true)
}
