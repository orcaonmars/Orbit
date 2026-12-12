package com.hydrogen.ai.network

import com.hydrogen.ai.model.GroundingSources
import com.hydrogen.ai.model.WebSearchResult
import com.hydrogen.ai.model.WebSource
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Collect citation annotations, never web page bodies, search queries, instructions or arbitrary tool arguments. */
internal class ResponseCitations {
    private val sources = linkedMapOf<String, WebSource>()
    private var searched = false
    private var failed = false
    private var inspected = 0

    /** Sparse SSE streams can send annotations separately and omit the output from their terminal event. */
    fun observe(type: String, event: JsonObject) {
        when (type) {
            "response.output_text.annotation.added" -> annotation(event["annotation"] as? JsonObject)
            "response.web_search_call.completed" -> searched = true
            "response.output_item.done" -> item(event["item"] as? JsonObject, null, 0)
        }
    }

    fun finish(response: JsonObject?, answer: String): WebSearchResult? {
        // The final output has authoritative part-relative offsets. Sparse events supply fallback URLs only.
        val final = ResponseCitations()
        var offset = 0
        for (element in (response?.get("output") as? JsonArray).orEmpty()) {
            offset += final.item(element as? JsonObject, answer, offset)
        }
        for ((key, source) in sources) {
            if (final.sources.size >= GroundingSources.MAX_SOURCES) break
            final.sources.putIfAbsent(key, source)
        }
        if (!searched && !final.searched && final.sources.isEmpty()) return null
        return WebSearchResult(final.sources.values.toList(), failed = failed || final.failed)
    }

    private fun item(item: JsonObject?, answer: String?, offset: Int): Int {
        when (item?.string("type")) {
            "web_search_call" -> {
                searched = true
                if (item.string("status") == "failed") failed = true
            }
            "message" -> {
                if (item["role"] != null && item.string("role") != "assistant") return 0
                var count = 0
                for (element in (item["content"] as? JsonArray).orEmpty()) {
                    val part = element as? JsonObject ?: continue
                    if (part.string("type") == "refusal") {
                        count += part.string("refusal").orEmpty().length
                        continue
                    }
                    if (part.string("type") != "output_text") continue
                    val text = part.string("text") ?: continue
                    val start = offset + count
                    val aligned = answer?.startsWith(text, start) == true
                    for (raw in (part["annotations"] as? JsonArray).orEmpty()) {
                        if (inspected >= MAX_INSPECTED) break
                        annotation(raw as? JsonObject, if (aligned) text else null, start)
                    }
                    count += text.length
                }
                return count
            }
        }
        return 0
    }

    private fun annotation(raw: JsonObject?, text: String? = null, offset: Int = 0) {
        if (inspected++ >= MAX_INSPECTED || raw?.string("type") != "url_citation") return
        val url = raw.string("url")?.trim() ?: return
        val source = GroundingSources.source(url, raw.string("title").orEmpty()) ?: return
        val key = GroundingSources.urlKey(url)
        val previous = sources[key]
        if (previous == null && sources.size >= GroundingSources.MAX_SOURCES) return
        val kept = previous ?: source
        val begin = raw.index("start_index")
        val end = raw.index("end_index")
        val position = if (text != null && begin != null && end != null && begin >= 0 &&
            end > begin && end <= text.length && end <= text.codePointCount(0, text.length)
        ) offset + text.offsetByCodePoints(0, end) else null
        sources[key] = if (position != null && position !in kept.ends && kept.ends.size < GroundingSources.MAX_MENTIONS)
            kept.copy(ends = kept.ends + position) else kept
    }

    private fun JsonObject.string(key: String) = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.index(key: String) = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull

    private companion object {
        const val MAX_INSPECTED = 128
    }
}
