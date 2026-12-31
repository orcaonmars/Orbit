package com.hydrogen.ai.network.catalog

import com.hydrogen.ai.model.download.ModelFileRef
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import java.util.Locale

internal data class PublicRepo(val id: String, val downloads: Long)
internal data class CatalogFile(val ref: ModelFileRef, val quant: String?, val projector: Boolean) {
    val usualPick get() = quant == "Q4_K_M" && !projector
}
internal data class CatalogChoices(val repo: String, val licence: String?, val licenceUrl: URI,
    val parameters: Long?, val files: List<CatalogFile>, val revision: String)

internal class HuggingFaceCatalog(
    private val fetch: (URI) -> String = ::readPublicCatalog,
    private val nowMillis: () -> Long = { TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) },
) {
    private data class CachedPage(val at: Long, val text: String)
    private val pages = object : LinkedHashMap<URI, CachedPage>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<URI, CachedPage>?) = size > 8
    }

    private fun page(uri: URI): String {
        synchronized(pages) { pages[uri]?.let { if (nowMillis() - it.at in 0 until HOUR) return it.text } }
        val result = fetch(uri)
        if (result.length > 2_000_000) throw IOException("Catalog entry too large")
        Json.parseToJsonElement(result) // Do not cache a malformed response.
        synchronized(pages) { pages[uri] = CachedPage(nowMillis(), result) }
        return result
    }

    fun search(query: String, maxParameters: Long): List<PublicRepo> {
        require(maxParameters > 0)
        val uri = URI("https://huggingface.co/api/models?filter=gguf&sort=downloads&direction=-1&gated=false&limit=40" +
            "&expand=gated&expand=private&expand=downloads&expand=tags&num_parameters=max:$maxParameters&search=" + encode(query))
        return Json.parseToJsonElement(page(uri)).jsonArray.mapNotNull {
            val o = it as? JsonObject ?: return@mapNotNull null
            val id = o["id"]?.jsonPrimitive?.content ?: return@mapNotNull null
            if (!publicModel(o) || !validRepo(id)) return@mapNotNull null
            PublicRepo(id, o["downloads"]?.jsonPrimitive?.longOrNull?.coerceAtLeast(0) ?: 0)
        }.distinctBy { it.id }.sortedByDescending { it.downloads }
    }

    /** Both views filter the library, search text, parameter ceiling and downloads order. */
    fun webSearch(query: String, maxParameters: Long): URI {
        require(maxParameters > 0)
        return URI("https://huggingface.co/models?library=gguf&sort=downloads&num_parameters=max:$maxParameters&search=" + encode(query))
    }

    fun files(repo: String, maxBytes: Long, ref: String? = null, onGated: () -> Unit = {}): CatalogChoices? {
        require(validRepo(repo) && maxBytes >= 0)
        require(ref == null || (ref.matches(Regex("[A-Za-z0-9_][A-Za-z0-9._-]{0,95}")) && ".." !in ref))
        val suffix = if (ref == null) "" else "/revision/$ref"
        val o = Json.parseToJsonElement(page(URI("https://huggingface.co/api/models/$repo$suffix?blobs=true"))).jsonObject
        if (o["id"] == JsonPrimitive(repo) && o["private"] == JsonPrimitive(false) &&
            (o["gated"] == JsonPrimitive(true) || o["gated"] == JsonPrimitive("auto") || o["gated"] == JsonPrimitive("manual"))) {
            onGated()
            return null
        }
        if (!publicModel(o) || o["id"]?.jsonPrimitive?.content != repo) return null
        val revision = o["sha"]?.jsonPrimitive?.content ?: return null
        if (!revision.matches(Regex("[a-f0-9]{40}"))) return null
        if (ref != null && ref.matches(Regex("[a-fA-F0-9]{40}")) && !revision.equals(ref, true)) return null
        val card = o["cardData"] as? JsonObject
        val licence = (card?.get("license") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it.length <= 128 }
        val parameters = (o["gguf"] as? JsonObject)?.get("total")?.jsonPrimitive?.longOrNull?.takeIf { it > 0 }
        val choices = (o["siblings"] as? JsonArray).orEmpty().mapNotNull {
            val row = it as? JsonObject ?: return@mapNotNull null
            val lfs = row["lfs"] as? JsonObject ?: return@mapNotNull null
            val path = row["rfilename"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val bytes = row["size"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            if (bytes !in 1..maxBytes || lfs["size"]?.jsonPrimitive?.longOrNull != bytes ||
                Regex("-[0-9]{5}-of-[0-9]{5}\\.gguf$", RegexOption.IGNORE_CASE).containsMatchIn(path)) return@mapNotNull null
            val hash = lfs["sha256"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val ref = try { ModelFileRef(repo, revision, path, bytes, hash) } catch (_: IllegalArgumentException) { return@mapNotNull null }
            val name = path.substringAfterLast('/').uppercase(Locale.ROOT)
            val quant = knownQuant.find(name)?.groupValues?.get(1)
            CatalogFile(ref, quant, name.startsWith("MMPROJ") || name.startsWith("MMPROJECTOR"))
        }.groupBy { it.ref.path }.values.mapNotNull { it.singleOrNull() }
            .sortedWith(compareBy<CatalogFile> { it.projector }.thenByDescending { it.usualPick }.thenBy { it.ref.size })
        return CatalogChoices(repo, licence, URI("https://huggingface.co/$repo/tree/$revision"), parameters, choices, revision)
    }

    companion object {
        private const val HOUR = 60 * 60 * 1000L
        // Only recognized, exact precision suffixes. The file name is advisory until its header is read.
        // Keep this list in sync with the phone model rating rule.
        private val knownQuant = Regex("(?:^|[-.])(" +
            "Q1_0|IQ1_[SM]|Q2_0|Q2_K|Q2_K_S|IQ2_(?:XXS|XS|S|M)|TQ[12]_0|" +
            "Q3_K_[SML]|IQ3_(?:XXS|XS|S|M)|Q4_[01]|Q4_K_[SM]|IQ4_(?:NL|XS)|" +
            "Q5_[01]|Q5_K_[SM]|Q6_K|Q8_0|FP?16|BF16|FP?32)\\.GGUF$")
        private fun validRepo(id: String) = id.length <= 257 && id.split('/').let {
            it.size == 2 && it.all { s -> s.matches(Regex("[a-zA-Z0-9_][a-zA-Z0-9._-]{0,127}")) && ".." !in s }
        }
        private fun encode(query: String) = URLEncoder.encode(query.trim().take(120), "UTF-8")
        private fun publicModel(o: JsonObject) = o["gated"] == JsonPrimitive(false) && o["private"] == JsonPrimitive(false) &&
            (o["tags"] as? JsonArray)?.contains(JsonPrimitive("gguf")) == true
    }
}

private fun readPublicCatalog(uri: URI): String {
    require(uri.scheme == "https" && uri.host == "huggingface.co" && uri.port == -1 && uri.userInfo == null)
    val c = uri.toURL().openConnection() as HttpURLConnection
    try {
        c.instanceFollowRedirects = false
        c.connectTimeout = 12_000; c.readTimeout = 20_000
        c.setRequestProperty("Accept", "application/json")
        if (c.responseCode != 200) throw IOException("Catalog unavailable")
        return c.inputStream.use { stream ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = stream.read(buf)
                if (n == -1) break
                if (out.size() + n > 2_000_000) throw IOException("Catalog entry too large")
                out.write(buf, 0, n)
            }
            out.toString("UTF-8")
        }
    } finally { c.disconnect() }
}
