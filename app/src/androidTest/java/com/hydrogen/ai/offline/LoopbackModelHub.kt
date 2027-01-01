package com.hydrogen.ai.offline

import com.hydrogen.ai.network.catalog.CatalogHeaderPreview
import com.hydrogen.ai.network.catalog.HubServices
import com.hydrogen.ai.network.catalog.HuggingFaceCatalog
import java.io.Closeable
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.OkHttpClient

/** Private test server. Only the small synthetic CPU fixture is served. No public hosts are resolved. */
internal class LoopbackModelHub(cache: File, continuous: Boolean) : Closeable {
    val repo = "orbit-test/Alder-GGUF"
    val filename = "Alder-F32.gguf"
    val revision = "1b".repeat(20)
    private val file = File.createTempFile("alder-", ".gguf", cache)
    val bytes = try {
        if (continuous) TinyPhoneWeights.write(file) else TinyPhoneWeights.writeFirstAnswer(file)
        file.readBytes().copyOf(512 * 1024)
    } finally { file.delete() }
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    val requests = CopyOnWriteArrayList<String>()
    val paused = CountDownLatch(1)
    val release = CountDownLatch(1)
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    private val origin = "http://127.0.0.1:${server.localPort}"
    private val handler = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: break
            socket.use { runCatching { respond(it) } }
        }
    }

    private fun connection(url: URL): HttpURLConnection {
        check(url.protocol == "https" && url.host == "huggingface.co" && url.port == -1)
        return URL(origin + url.file).openConnection() as HttpURLConnection
    }

    val services = HubServices(
        catalog = HuggingFaceCatalog({ uri ->
            val connection = connection(uri.toURL())
            try {
                connection.inputStream.bufferedReader().use { it.readText() }
            } finally { connection.disconnect() }
        }),
        preview = CatalogHeaderPreview(OkHttpClient.Builder().addInterceptor { chain ->
            val input = chain.request()
            check(input.url.host == "huggingface.co")
            chain.proceed(input.newBuilder().url(origin + input.url.encodedPath).build())
        }.build()),
        connect = { _, url -> connection(url) }
    )

    private fun respond(socket: Socket) {
        socket.soTimeout = 10_000
        val reader = socket.getInputStream().bufferedReader()
        val path = reader.readLine().split(" ")[1]
        val headers = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
        check(headers.none { it.startsWith("Authorization:", true) || it.startsWith("Cookie:", true) })
        val range = headers.firstOrNull { it.startsWith("Range:", true) }?.substringAfter('=')
        requests += "$path ${range.orEmpty()}"
        val output = socket.getOutputStream()
        fun send(text: String) {
            val data = text.toByteArray()
            output.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: ${data.size}\r\n\r\n".toByteArray())
            output.write(data)
        }
        val fields = """"id":"$repo","private":false,"gated":false,"tags":["gguf"],"downloads":124"""
        when {
            path.startsWith("/api/models?") -> {
                check(listOf("filter=gguf","num_parameters=max:", "gated=false","sort=downloads").all(path::contains))
                send(if (path.contains("search=Alder")) "[{$fields}]" else "[]")
            }
            path == "/api/models/$repo?blobs=true" || path == "/api/models/$repo/revision/$revision?blobs=true" -> {
                val size = bytes.size
                send("""{$fields,"sha":"$revision","cardData":{"license":"mit"},"gguf":{"total":5000},"siblings":[
                    {"rfilename":"Alder-Q4_K_M.gguf","size":100000,"lfs":{"size":100000,"sha256":"${"c".repeat(64)}"}},
                    {"rfilename":"$filename","size":$size,"lfs":{"size":$size,"sha256":"$digest"}}]}""")
            }
            path == "/$repo/resolve/$revision/$filename" -> {
                val start = range?.substringBefore('-')?.toInt() ?: 0
                val last = range?.substringAfter('-')?.toIntOrNull() ?: bytes.lastIndex
                val status = if (range == null) "200 OK" else "206 Partial Content"
                val extra = if (range == null) "" else "Content-Range: bytes $start-$last/${bytes.size}\r\n"
                val length = last - start + 1
                output.write("HTTP/1.1 $status\r\nConnection: close\r\n${extra}Content-Length: $length\r\n\r\n".toByteArray())
                if (range == null && paused.count > 0) {
                    output.write(bytes, 0, bytes.size / 2)
                    output.flush()
                    paused.countDown()
                    check(release.await(35, TimeUnit.SECONDS))
                    // End the interrupted response. Continuing must make a fresh request at the saved offset.
                } else output.write(bytes, start, length)
            }
            else -> error("Unexpected catalog path")
        }
        output.flush()
    }

    override fun close() {
        release.countDown()
        server.close()
        handler.join(3000)
    }
}
