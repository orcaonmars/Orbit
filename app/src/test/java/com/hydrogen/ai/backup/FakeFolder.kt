package com.hydrogen.ai.backup

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** A WebDAV folder on this machine: files by name, a sign-in, tags, and the answers real servers give. */
internal class FakeFolder(private val user: String = "ann", private val password: String = "app-pass") : AutoCloseable {
    val files = ConcurrentHashMap<String, ByteArray>()
    val seen = CopyOnWriteArrayList<String>()
    @Volatile var exists = true
    /** Status for the next write, once. */
    @Volatile var refuseWrite = 0
    /** Bytes kept of the next write to the latest file, once. */
    @Volatile var cutLatest = -1
    @Volatile var beforeWrite: (String) -> Unit = {}
    @Volatile var moved: String? = null
    private val pool = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = pool
        createContext("/") { exchange -> exchange.use(::handle) }
        start()
    }
    val url = "http://127.0.0.1:${server.address.port}/dav/Orbit"

    private fun tag(bytes: ByteArray) = "\"${bytes.contentHashCode()}\""

    private fun handle(exchange: HttpExchange) {
        val name = exchange.requestURI.path.substringAfterLast('/')
        val body = exchange.requestBody.readBytes()
        seen += "${exchange.requestMethod} $name"
        fun answer(status: Int, bytes: ByteArray? = null) {
            exchange.sendResponseHeaders(status, bytes?.size?.toLong() ?: -1)
            bytes?.let { exchange.responseBody.write(it) }
        }
        moved?.let { exchange.responseHeaders.add("Location", it); return answer(302) }
        if (exchange.requestHeaders.getFirst("Authorization") !=
            "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())) {
            exchange.responseHeaders.add("WWW-Authenticate", "Basic realm=\"files\"")
            return answer(401)
        }
        if (exchange.requestMethod == "GET") {
            val file = files[name]?.takeIf { exists } ?: return answer(404)
            exchange.responseHeaders.add("ETag", tag(file))
            return answer(200, file)
        }
        beforeWrite(name)
        if (refuseWrite != 0) return answer(refuseWrite).also { refuseWrite = 0 }
        if (!exists) return answer(409)
        val old = files[name]
        val match = exchange.requestHeaders.getFirst("If-Match")
        if (match != null && (old == null || tag(old) != match)) return answer(412)
        if (exchange.requestHeaders.getFirst("If-None-Match") == "*" && old != null) return answer(412)
        val cut = cutLatest.takeIf { it >= 0 && name == BackupCopy.LATEST.file }
        if (cut != null) cutLatest = -1
        files[name] = if (cut != null) body.copyOf(cut) else body
        answer(if (old == null) 201 else 204)
    }

    override fun close() {
        server.stop(0)
        pool.shutdownNow()
    }
}
