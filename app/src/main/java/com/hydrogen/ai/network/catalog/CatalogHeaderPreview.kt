package com.hydrogen.ai.network.catalog

import com.hydrogen.ai.model.download.ModelFileRef
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request

/** Only called for an explicitly selected file. A prefix is metadata input, never a verified install. */
internal class CatalogHeaderPreview(private val calls: Call.Factory = publicClient) {
    fun <T> read(ref: ModelFileRef, cacheDir: File, parse: (File) -> T): T? {
        // Never request the whole model, even for small files. Ordinary catalog search sends no Range request.
        val size = minOf(MAX_PREFIX_BYTES, ref.size / 4)
        if (size < 24L) return null
        var uri = ref.url.toURI()
        try {
            for (hop in 0..1) {
                val request = Request.Builder().url(uri.toASCIIString()).header("Accept-Encoding", "identity")
                    .header("Range", "bytes=0-${size - 1}").build()
                calls.newCall(request).execute().use { response ->
                    if (hop == 0 && response.code in redirects) {
                        // A delivery URL may be accepted only when the trusted revision endpoint binds all three
                        // properties of the requested weights before handing off.
                        if (response.header("X-Repo-Commit") != ref.revision ||
                            response.header("X-Linked-Etag")?.trim('"') != ref.sha256 ||
                            response.header("X-Linked-Size")?.toLongOrNull() != ref.size) return null
                        val next = response.header("Location")?.let { uri.resolve(it) } ?: return null
                        if (!allowedRedirect(next)) return null
                        uri = next
                    } else {
                        if (response.code != 206 || response.header("Content-Range") != "bytes 0-${size - 1}/${ref.size}" ||
                            response.header("Content-Encoding")?.equals("identity", true) == false ||
                            response.header("Content-Length")?.toLongOrNull() != size) return null
                        val temp = File.createTempFile("model-header-", ".tmp", cacheDir)
                        try {
                            response.body.byteStream().use { input ->
                                temp.outputStream().use { out ->
                                    var left = size
                                    val buffer = ByteArray(8192)
                                    while (left > 0) {
                                        val n = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                                        if (n <= 0) throw EOFException()
                                        out.write(buffer, 0, n)
                                        left -= n
                                    }
                                }
                            }
                            return parse(temp)
                        } finally {
                            temp.delete()
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // Offline, truncated response, or metadata extends beyond the preview: fit stays unknown.
        } catch (_: IllegalArgumentException) {
            // Invalid redirect or rejected metadata.
        }
        return null
    }

    companion object {
        internal const val MAX_PREFIX_BYTES = 4L * 1024 * 1024
        private val redirects = setOf(301, 302, 303, 307, 308)
        private val deliveryHosts = setOf("huggingface.co", "cas-bridge.xethub.hf.co", "cdn-lfs.huggingface.co",
            "cdn-lfs.hf.co", "cdn-lfs-us-1.hf.co", "cdn-lfs-eu-1.hf.co", "us.aws.cdn.hf.co")
        private fun allowedRedirect(uri: URI) = uri.scheme == "https" && uri.port == -1 && uri.userInfo == null &&
            uri.fragment == null && uri.host in deliveryHosts
        // Deliberately separate from provider clients: no keys, cookies, redirects, or automatic retries.
        private val publicClient by lazy {
            OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).callTimeout(12, TimeUnit.SECONDS).build()
        }
    }
}
