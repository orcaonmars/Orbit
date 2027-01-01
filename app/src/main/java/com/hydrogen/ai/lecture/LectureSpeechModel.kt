package com.hydrogen.ai.lecture

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** The only network action in Lectures is an explicit request for this public, pinned model file. */
internal object LectureSpeechModel {
    const val SIZE = 59_707_625L
    const val SHA256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"
    const val DOWNLOAD_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-base-q5_1.bin"
    fun supported() = Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" }

    fun verified(file: File): Boolean = runCatching {
        file.isFile && file.length() == SIZE && file.inputStream().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            hex(digest.digest()) == SHA256
        }
    }.getOrDefault(false)

    suspend fun install(context: Context, store: LectureStore, progress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager.activeNetwork ?: throw LectureWifiRequired()
        fun wifi() = manager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        if (!wifi()) throw LectureWifiRequired()
        val target = store.modelFile(createFolder = true)
        if (verified(target)) return@withContext
        if (target.parentFile!!.usableSpace < SIZE + LectureAudio.RESERVE_BYTES) throw LectureStorageFailure()
        val temp = store.current { Files.createTempFile(target.parentFile!!.toPath(), "speech-model-", ".part").toFile() }
        try {
            var url = URL(DOWNLOAD_URL)
            for (attempt in 0..6) {
                currentCoroutineContext().ensureActive()
                if (!wifi()) throw LectureWifiRequired()
                if (url.protocol != "https" || url.userInfo != null || !modelHost(url.host)) throw IOException("Untrusted model location")
                val connection = network.openConnection(url) as HttpURLConnection
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 15_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                try {
                    val code = connection.responseCode
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        url = URL(url, connection.getHeaderField("Location") ?: throw IOException("Missing model location"))
                        continue
                    }
                    if (code != 200 || connection.contentLengthLong.let { it >= 0 && it != SIZE }) throw IOException("Invalid model download")
                    val coroutine = currentCoroutineContext()
                    connection.inputStream.use { input ->
                        val stream = store.current {
                            coroutine.ensureActive()
                            if (!Files.isRegularFile(temp.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
                                throw IOException("Model download was removed")
                            FileOutputStream(temp)
                        }
                        stream.use { output ->
                            val count = copyVerified(input, output, SIZE, SHA256) { received ->
                                coroutine.ensureActive()
                                if (!wifi()) throw LectureWifiRequired()
                                if (temp.parentFile!!.usableSpace < SIZE - received + LectureAudio.RESERVE_BYTES) throw LectureStorageFailure()
                                progress((received * 100 / SIZE).toInt())
                            }
                            check(count == SIZE)
                            output.fd.sync()
                        }
                    }
                    store.current {
                        coroutine.ensureActive()
                        try { Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE) }
                        catch (_: AtomicMoveNotSupportedException) { Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING) }
                    }
                    return@withContext
                } finally { connection.disconnect() }
            }
            throw IOException("Too many model redirects")
        } finally { Files.deleteIfExists(temp.toPath()) }
    }

    internal fun modelHost(host: String) = host == "huggingface.co" || host.endsWith(".hf.co") ||
        host == "hf.co" || host.endsWith(".huggingface.co")

    internal fun copyVerified(input: InputStream, output: java.io.OutputStream, bytes: Long, hash: String, check: (Long) -> Unit): Long {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var received = 0L
        while (true) {
            check(received)
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0 || received + count > bytes) throw IOException("Unexpected model length")
            digest.update(buffer, 0, count)
            output.write(buffer, 0, count)
            received += count
        }
        if (received != bytes || hex(digest.digest()) != hash) throw IOException("Model verification failed")
        return received
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}

internal class LectureWifiRequired : IOException("Wi-Fi required")
