package com.hydrogen.ai.network

import com.hydrogen.ai.model.ToolCallRecord
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** A tool the model may ask for. [parameters] is a JSON Schema object. */
data class ModelTool(val name: String, val description: String, val parameters: JsonObject)

data class ToolAnswer(val text: String, val failed: Boolean = false)

/**
 * One finished step in a reply that uses tools: what the model wrote and asked for, and an answer for each request in
 * the same order. [native] is the model's own output exactly as its service sent it. Signatures and hidden reasoning in
 * it are only valid unchanged, and only with that service, so it is never saved with the chat.
 */
data class ToolRound(
    val text: String,
    val calls: List<ToolCallRecord>,
    val native: JsonArray?,
    val answers: List<ToolAnswer>
) {
    init { require(calls.size == answers.size) { "Every request needs an answer" } }
}

/** How each service wants tools offered and finished steps sent back. */
internal object ToolMessages {
    private fun arguments(call: ToolCallRecord): JsonObject =
        runCatching { Json.parseToJsonElement(call.argumentsJson) }.getOrNull() as? JsonObject ?: JsonObject(emptyMap())

    /** Some services refuse a schema that doesn't say it is an object. */
    private fun ModelTool.schema(): JsonObject = if (parameters.text("type") == "object" && "properties" in parameters) parameters
        else JsonObject(mapOf("type" to JsonPrimitive("object"), "properties" to JsonObject(emptyMap())) + (parameters - "type") + ("type" to JsonPrimitive("object")))

    private fun offer(tools: List<ModelTool>, build: (ModelTool) -> JsonObject) = JsonArray(tools.map(build))

    // OpenAI chat format
    fun chatTools(tools: List<ModelTool>) = offer(tools) { tool ->
        buildJsonObject {
            put("type", "function")
            put("function", buildJsonObject { put("name", tool.name); put("description", tool.description); put("parameters", tool.schema()) })
        }
    }

    // Preserve the gateway's spelling and nesting. Never forward an arbitrary provider object.
    private val signatureNames = listOf("thought_signature", "thoughtSignature")

    fun chatSignatures(call: JsonObject): Map<String, String> = buildMap {
        fun collect(prefix: String, fields: JsonObject?) {
            for (name in signatureNames) fields?.text(name)?.let { put(prefix + name, it) }
        }
        collect("", call)
        collect("extra_content.google.", (call["extra_content"] as? JsonObject)?.get("google") as? JsonObject)
        collect("provider_specific_fields.", call["provider_specific_fields"] as? JsonObject)
    }

    private fun ToolCallRecord.signatureFields(prefix: String) = buildJsonObject {
        for (name in signatureNames) chatSignatures[prefix + name]?.let { put(name, it) }
    }

    fun chatRound(round: ToolRound): List<JsonObject> = buildList {
        add(buildJsonObject {
            put("role", "assistant")
            put("content", if (round.text.isEmpty()) JsonNull else JsonPrimitive(round.text))
            put("tool_calls", JsonArray(round.calls.map { call ->
                buildJsonObject {
                    put("id", call.id)
                    put("type", "function")
                    put("function", buildJsonObject { put("name", call.name); put("arguments", arguments(call).toString()) })
                    if (call.chatSignatures.isNotEmpty()) {
                        call.signatureFields("").forEach { (name, value) -> put(name, value) }
                        val google = call.signatureFields("extra_content.google.")
                        if (google.isNotEmpty()) put("extra_content", buildJsonObject { put("google", google) })
                        val fields = call.signatureFields("provider_specific_fields.")
                        if (fields.isNotEmpty()) put("provider_specific_fields", fields)
                    }
                }
            }))
        })
        round.calls.zip(round.answers) { call, answer ->
            add(buildJsonObject { put("role", "tool"); put("tool_call_id", call.id); put("content", answer.text) })
        }
    }

    // OpenAI Responses format
    fun responsesTools(tools: List<ModelTool>) = offer(tools) { tool ->
        buildJsonObject {
            put("type", "function"); put("name", tool.name); put("description", tool.description); put("parameters", tool.schema())
            put("strict", false)
        }
    }

    /** Nothing is stored at the service, so an item can't be named by its ID, and reasoning is only usable with its sealed content. */
    fun responsesRound(round: ToolRound): List<JsonObject> {
        val sent = round.native.orEmpty().filterIsInstance<JsonObject>().mapNotNull { item ->
            when (item.text("type")) {
                "reasoning" -> item.takeIf { it.text("encrypted_content") != null }?.let { JsonObject(it - "status") }
                "message" -> JsonObject(item - "id" - "status")
                // One that couldn't be read has no answer, and the service refuses a request without one.
                "function_call" -> JsonObject(item - "id" - "status").takeIf { round.calls.any { call -> call.id == item.text("call_id") } }
                else -> null
            }
        }
        return sent + round.calls.zip(round.answers) { call, answer ->
            buildJsonObject { put("type", "function_call_output"); put("call_id", call.id); put("output", answer.text) }
        }
    }

    fun responsesCalls(items: List<JsonObject>): List<ToolCallRecord> = items.filter { it.text("type") == "function_call" }.mapNotNull { item ->
        val id = item.text("call_id") ?: return@mapNotNull null
        record(id, item.text("name"), item.text("arguments"))
    }

    // Anthropic format
    fun messagesTools(tools: List<ModelTool>) = offer(tools) { tool ->
        buildJsonObject { put("name", tool.name); put("description", tool.description); put("input_schema", tool.schema()) }
    }

    /** What the model said, then the answers as the person's turn. */
    fun messagesRound(round: ToolRound): Pair<List<JsonObject>, List<JsonObject>> =
        round.native.orEmpty().filterIsInstance<JsonObject>() to round.calls.zip(round.answers) { call, answer ->
            buildJsonObject {
                put("type", "tool_result"); put("tool_use_id", call.id); put("content", answer.text)
                if (answer.failed) put("is_error", true)
            }
        }

    fun messagesCalls(blocks: JsonArray): List<ToolCallRecord> = blocks.filterIsInstance<JsonObject>()
        .filter { it.text("type") == "tool_use" }.mapNotNull { block ->
            val id = block.text("id") ?: return@mapNotNull null
            record(id, block.text("name"), (block["input"] as? JsonObject)?.toString())
        }

    // Google format
    fun googleTools(tools: List<ModelTool>) = buildJsonArray {
        add(buildJsonObject {
            put("functionDeclarations", offer(tools) { tool ->
                buildJsonObject { put("name", tool.name); put("description", tool.description); put("parametersJsonSchema", tool.schema()) }
            })
        })
    }

    fun googleRound(round: ToolRound): List<JsonObject> = listOf(
        turn("model", buildList {
            if (round.text.isNotBlank()) add(buildJsonObject { put("text", round.text) })
            round.calls.forEach { call ->
                add(buildJsonObject {
                    put("functionCall", buildJsonObject { put("name", call.name); put("args", arguments(call)) })
                    call.thoughtSignature?.takeIf { it.isNotBlank() }?.let { put("thoughtSignature", it) }
                })
            }
        }),
        turn("user", round.calls.zip(round.answers) { call, answer ->
            buildJsonObject {
                put("functionResponse", buildJsonObject {
                    put("name", call.name)
                    put("response", buildJsonObject { put(if (answer.failed) "error" else "result", answer.text) })
                })
            }
        })
    )

    private fun turn(role: String, parts: List<JsonObject>) = buildJsonObject { put("role", role); put("parts", JsonArray(parts)) }

    /** A request that can't be read is never guessed at. No arguments at all is a normal way to say "none". */
    private fun record(id: String, name: String?, arguments: String?): ToolCallRecord? {
        val text = arguments?.ifBlank { null } ?: "{}"
        val readable = runCatching { Json.parseToJsonElement(text) is JsonObject }.getOrDefault(false)
        return if (name.isNullOrBlank() || !readable) null else ToolCallRecord(id, name, text)
    }

    private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /** Puts an Anthropic reply's blocks back together from its stream, so they can be sent back unchanged. */
    class Blocks {
        private class Block(val start: JsonObject) {
            val added = LinkedHashMap<String, StringBuilder>()
            fun add(field: String, text: String?) { if (text != null) added.getOrPut(field, ::StringBuilder).append(text) }
        }
        private val blocks = sortedMapOf<Int, Block>()

        fun observe(event: JsonObject) {
            val index = (event["index"] as? JsonPrimitive)?.intOrNull ?: return
            (event["content_block"] as? JsonObject)?.let { blocks[index] = Block(it) }
            val delta = event["delta"] as? JsonObject ?: return
            val block = blocks[index] ?: return
            block.add("text", delta.text("text"))
            block.add("thinking", delta.text("thinking"))
            block.add("signature", delta.text("signature"))
            block.add("input", delta.text("partial_json"))
        }

        /** Null when a block can't be put together. An empty text block is left out: the service refuses it. */
        fun finish(): JsonArray? = JsonArray(blocks.values.map { block ->
            JsonObject(block.start + block.added.mapValues { (field, added) ->
                if (field == "input") runCatching { Json.parseToJsonElement(added.toString().ifBlank { "{}" }) as JsonObject }.getOrNull() ?: return null
                else JsonPrimitive(block.start.text(field).orEmpty() + added) as JsonElement
            })
        }.filterNot { it.text("type") == "text" && it.text("text").isNullOrEmpty() })
    }
}
