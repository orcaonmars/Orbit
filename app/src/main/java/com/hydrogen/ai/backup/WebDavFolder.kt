package com.hydrogen.ai.backup

import com.hydrogen.ai.mcp.mcpAddress
import com.hydrogen.ai.network.withCancellableConnection
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpRetryException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class FolderTrouble { SIGN_IN, NO_FOLDER, MOVED, UNREACHABLE, FULL, CHANGED, SERVER, TOO_LARGE }

internal class FolderProblem(val trouble: FolderTrouble) : IOException(trouble.name)

/**
 * One folder on a WebDAV server the person chose. Only plain reads and writes of named files are used, so it works with
 * Android's own HTTP client, which refuses WebDAV's listing and folder commands. The folder has to exist already.
 */
internal class WebDavFolder(private val base: URL, user: String, password: String) {
    class Found(val bytes: ByteArray, val tag: String?)

    private val sign = "Basic " + Base64.getEncoder().encodeToString("$user:$password".toByteArray())

    /** Null when there is no such file, or no such folder: a server answers both the same way. */
    suspend fun read(name: String): Found? = call(name, { }) { connection, status ->
        if (status == 404) return@call null
        check(status)
        val out = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) throw FolderProblem(FolderTrouble.TOO_LARGE)
            }
        }
        // A weak tag can't be used to protect a write.
        Found(out.toByteArray(), connection.getHeaderField("ETag")?.takeIf { it.startsWith('"') })
    }

    /** Replaces [over], or makes a new file. When someone else changed the file in between, the server refuses. */
    suspend fun write(name: String, bytes: ByteArray, over: Found?) = call(name, { connection ->
        connection.requestMethod = "PUT"
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/octet-stream")
        if (over == null) connection.setRequestProperty("If-None-Match", "*")
        else over.tag?.let { connection.setRequestProperty("If-Match", it) }
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.outputStream.use { it.write(bytes) }
    }) { _, status ->
        if (status == 404 || status == 409) throw FolderProblem(FolderTrouble.NO_FOLDER)
        check(status)
    }

    private fun check(status: Int) {
        if (status in 200..299) return
        throw FolderProblem(when (status) {
            401, 403 -> FolderTrouble.SIGN_IN
            404 -> FolderTrouble.NO_FOLDER
            412 -> FolderTrouble.CHANGED
            413, 507 -> FolderTrouble.FULL
            in 300..399 -> FolderTrouble.MOVED
            else -> FolderTrouble.SERVER
        })
    }

    private suspend fun <T> call(name: String, send: (HttpURLConnection) -> Unit, answer: (HttpURLConnection, Int) -> T): T =
        withContext(Dispatchers.IO) {
            try {
                val connection = (URL(base, name).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    // A redirect could carry the password to another server.
                    instanceFollowRedirects = false
                    useCaches = false
                    setRequestProperty("User-Agent", "Pagoda")
                    setRequestProperty("Accept-Encoding", "identity")
                    setRequestProperty("Authorization", sign)
                }
                withCancellableConnection(connection) {
                    val status = try {
                        send(connection)
                        connection.responseCode
                    } catch (refused: HttpRetryException) {
                        refused.responseCode()
                    }
                    answer(connection, status).also { connection.disconnect() }
                }
            } catch (problem: FolderProblem) {
                throw problem
            } catch (_: IOException) {
                throw FolderProblem(FolderTrouble.UNREACHABLE)
            }
        }

    companion object {
        /** A sealed backup is packed, so this holds far more chat text than its size. Several copies are in memory at once. */
        const val MAX_BYTES = 64_000_000

        /** HTTPS only, like tool servers: this address gets a password. Nothing may follow the folder's path. */
        fun address(text: String): URL? = mcpAddress(text)?.takeIf { it.query == null }?.let { url ->
            if (url.path.endsWith("/")) url else URL("$url/")
        }
    }
}
