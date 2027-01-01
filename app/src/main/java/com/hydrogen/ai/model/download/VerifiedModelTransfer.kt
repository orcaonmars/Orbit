package com.hydrogen.ai.model.download

import com.hydrogen.ai.model.offline.HubModelLink
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.MessageDigest

/** The reference is pinned to the revision that supplied the LFS SHA-256 and file length. */
internal data class ModelFileRef(val repo: String, val revision: String, val path: String, val size: Long, val sha256: String) {
    init {
        require(HubModelLink.validModelRepo(repo))
        require(path.length <= 512 && path.split('/').all(::segment) && path.endsWith(".gguf", true))
        require(revision.matches(Regex("[a-f0-9]{40}")) && sha256.matches(Regex("[a-f0-9]{64}")))
        require(size in 1..Long.MAX_VALUE / 2)
    }
    // Encode a decoded catalog path once. A space in a shared file name must stay a path character.
    val url: URL get() = URI("https", "huggingface.co", "/$repo/resolve/$revision/$path", null).toURL()

    companion object {
        private val fileSegment = Regex("[A-Za-z0-9_][A-Za-z0-9._ -]{0,127}")
        private fun segment(s: String) = fileSegment.matches(s) && !s.endsWith(' ') && !s.contains("..")
    }
}

/** What a download leaves free for the rest of the phone. */
internal fun diskMargin(size: Long): Long = maxOf(300_000_000L, size / 10)
internal class InvalidTransfer(message: String) : IOException(message)
internal class NotEnoughDisk : IOException("Insufficient disk space")

/** Caller owns a private directory. This class never indexes partial or unverified bytes. */
internal class VerifiedModelTransfer(
    private val directory: File,
    private val space: (File) -> Long = File::getUsableSpace,
    /** Before going on with a download that dropped. */
    private val pause: () -> Unit = { Thread.sleep(1_000) },
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    fun download(ref: ModelFileRef, active: () -> Unit = {}): File = download(ref, null, active)

    fun download(ref: ModelFileRef, addOn: ModelFileRef?, active: () -> Unit): File = synchronized(lock(ref)) {
        active()
        Files.createDirectories(directory.toPath())
        require(!Files.isSymbolicLink(directory.toPath()))
        val part = File(directory, "${ref.sha256}.part")
        val result = File(directory, "${ref.sha256}.gguf")
        for (f in listOf(part, result)) if (Files.exists(f.toPath(), NOFOLLOW_LINKS) &&
            !Files.isRegularFile(f.toPath(), NOFOLLOW_LINKS)) throw InvalidTransfer("Invalid transfer destination")
        if (result.exists() && result.length() == ref.size && digest(result, active) == ref.sha256) return@synchronized result
        if (result.exists()) Files.delete(result.toPath())
        if (part.length() > ref.size) Files.delete(part.toPath())
        // The check at review time can be stale by the time Android starts the work.
        val reserve = addOn?.let { remaining(it) } ?: 0L
        val margin = diskMargin(ref.size + (addOn?.size ?: 0L))
        fun checkSpace(written: Long) {
            // Usable space already excludes the bytes held in the partial files.
            if (space(directory) - reserve < (ref.size - written) + margin) throw NotEnoughDisk()
        }
        // A weak connection can drop many times in one large file. Go on for as long as each try gets further.
        while (part.length() < ref.size) {
            val offset = part.length()
            checkSpace(offset)
            active()
            val response = open(ref.url, offset)
            try {
                val append = when (val code = response.responseCode) {
                    200 -> false // Origin ignored Range. Restart from byte zero.
                    206 -> {
                        val expected = "bytes $offset-${ref.size - 1}/${ref.size}"
                        if (response.getHeaderField("Content-Range") != expected) throw InvalidTransfer("Unexpected byte range")
                        true
                    }
                    408, 429, in 500..599 -> throw IOException("Temporary download failure")
                    else -> throw InvalidTransfer("Download rejected: $code")
                }
                if (response.contentEncoding?.equals("identity", true) == false) throw InvalidTransfer("Unexpected encoding")
                val start = if (append) offset else 0L
                val length = response.getHeaderFieldLong("Content-Length", -1)
                if (length != -1L && length != ref.size - start) throw InvalidTransfer("Unexpected transfer length")
                response.inputStream.use { input ->
                    java.io.FileOutputStream(part, append).use { output ->
                        val buf = ByteArray(64 * 1024)
                        var written = start
                        var nextSpace = start
                        while (true) {
                            active()
                            if (written >= nextSpace) { checkSpace(written); nextSpace = written + 1024 * 1024 }
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n > ref.size - written) throw InvalidTransfer("Excess data")
                            output.write(buf, 0, n); written += n
                        }
                        if (written != ref.size) throw EOFException("Incomplete transfer")
                        output.fd.sync()
                    }
                }
            } catch (bad: InvalidTransfer) {
                Files.deleteIfExists(part.toPath())
                throw bad
            } catch (full: NotEnoughDisk) {
                throw full
            } catch (dropped: IOException) {
                if (part.length() <= offset) throw dropped
                active()
                pause()
            } finally { response.disconnect() }
        }
        if (digest(part, active) != ref.sha256) {
            Files.delete(part.toPath())
            throw InvalidTransfer("Downloaded file failed verification")
        }
        active()
        Files.move(part.toPath(), result.toPath(), ATOMIC_MOVE)
        result
    }

    private fun remaining(ref: ModelFileRef): Long {
        val file = File(directory, "${ref.sha256}.gguf")
        if (Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) && file.length() == ref.size) return 0L
        val part = File(directory, "${ref.sha256}.part")
        val written = if (Files.isRegularFile(part.toPath(), NOFOLLOW_LINKS)) part.length() else 0L
        return ref.size - (written.takeIf { it in 0..ref.size } ?: 0L)
    }

    /** Explicit discard only removes a resumable partial, never a finished model. */
    fun discardPartial(ref: ModelFileRef) = synchronized(lock(ref)) {
        require(!Files.isSymbolicLink(directory.toPath()))
        Files.deleteIfExists(File(directory, "${ref.sha256}.part").toPath())
    }

    private fun open(start: URL, offset: Long): HttpURLConnection {
        var url = start
        repeat(6) {
            if (url.protocol != "https" || url.port !in listOf(-1, 443) || url.userInfo != null ||
                !(url.host == "huggingface.co" || url.host.endsWith(".huggingface.co") || url.host.endsWith(".hf.co"))) {
                throw InvalidTransfer("Untrusted download redirect")
            }
            val c = connect(url)
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15_000; c.readTimeout = 30_000
                c.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) c.setRequestProperty("Range", "bytes=$offset-")
                if (c.responseCode !in listOf(301, 302, 303, 307, 308)) return c
                url = URL(url, c.getHeaderField("Location") ?: throw InvalidTransfer("Missing redirect"))
            } catch (e: Exception) { c.disconnect(); throw e }
            c.disconnect()
        }
        throw InvalidTransfer("Too many download redirects")
    }

    companion object {
        private val locks = Array(32) { Any() }
        private fun lock(ref: ModelFileRef) = locks[(ref.sha256.hashCode() and 0x7fffffff) % locks.size]
        internal fun digest(file: File, active: () -> Unit = {}): String {
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    active()
                    val n = input.read(buf)
                    if (n == -1) break
                    hash.update(buf, 0, n)
                }
            }
            return hash.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
