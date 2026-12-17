package com.hydrogen.ai.network

import java.math.BigDecimal
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Reads numbers, never the prompt, provider labels or account data. One snapshot per request. */
internal object ReportedUsage {
    fun completions(root: JsonObject): TokenUsage? = openFormat(root, "prompt", "completion")

    fun responses(root: JsonObject?): TokenUsage? = root?.let { openFormat(it, "input", "output") }

    private fun openFormat(root: JsonObject, input: String, output: String): TokenUsage? {
        val row = root["usage"] as? JsonObject ?: return null
        val inputDetails = row[input + "_tokens_details"] as? JsonObject
        val outputDetails = row[output + "_tokens_details"] as? JsonObject
        val writes = inputDetails?.get("cache_write_tokens_details") as? JsonObject
        return Counts().run {
            checkObject(row[input + "_tokens_details"])
            checkObject(row[output + "_tokens_details"])
            checkObject(inputDetails?.get("cache_write_tokens_details"))
            snapshot(
                input = count(row[input + "_tokens"]),
                output = count(row[output + "_tokens"]),
                reasoning = count(outputDetails?.get("reasoning_tokens")),
                total = count(row["total_tokens"]),
                cached = count(inputDetails?.get("cached_tokens")),
                written = count(inputDetails?.get("cache_write_tokens")),
                shortWrites = count(writes?.get("ttl_30m_tokens")),
                longWrites = count(writes?.get("ttl_12h_tokens")),
                credits = nanoCredits(row["cost"]),
                standard = standardTier(root["service_tier"])
            )
        }
    }

    fun generate(root: JsonObject): TokenUsage? {
        val row = root["usageMetadata"] as? JsonObject ?: return null
        return Counts().run {
            val thought = count(row["thoughtsTokenCount"])
            snapshot(
                input = plus(count(row["promptTokenCount"]), count(row["toolUsePromptTokenCount"])),
                output = plus(count(row["candidatesTokenCount"]), thought),
                reasoning = thought,
                total = count(row["totalTokenCount"]),
                cached = count(row["cachedContentTokenCount"])
            )
        }
    }

    /** Input excludes reads and writes. The first streaming output count is provisional, not additive. */
    fun messages(row: JsonObject?): TokenUsage? {
        if (row == null) return null
        val writes = row["cache_creation"] as? JsonObject
        return Counts().run {
            checkObject(row["cache_creation"])
            val read = count(row["cache_read_input_tokens"])
            val written = count(row["cache_creation_input_tokens"])
            snapshot(
                input = plus(plus(count(row["input_tokens"]), read), written),
                output = count(row["output_tokens"]),
                cached = read,
                written = written,
                shortWrites = count(writes?.get("ephemeral_5m_input_tokens")),
                longWrites = count(writes?.get("ephemeral_1h_input_tokens")),
                standard = standardTier(row["service_tier"])
            )
        }
    }

    private fun standardTier(raw: JsonElement?): Boolean =
        raw == null || (raw as? JsonPrimitive)?.content in setOf("default", "standard")

    // OpenRouter reports credits, not USD. Bound both scale and exponent before decimal arithmetic.
    private val creditNumber = Regex("""[0-9]{1,7}(?:\.[0-9]{1,18})?(?:[eE][+-]?[0-9]{1,2})?""")
    private fun nanoCredits(raw: JsonElement?): Long? {
        if (raw !is JsonPrimitive || raw.isString || raw.content.length > 32 || !creditNumber.matches(raw.content)) return null
        return try {
            BigDecimal(raw.content).movePointRight(9).longValueExact().takeIf { it in 0L..1_000_000_000_000_000L }
        } catch (_: ArithmeticException) {
            null
        }
    }

    private class Counts {
        private var malformed = false
        fun checkObject(value: JsonElement?) {
            if (value != null && value !is JsonObject) malformed = true
        }

        fun count(value: JsonElement?): Int? {
            if (value == null) return null
            val n = (value as? JsonPrimitive)?.takeUnless { it.isString }?.content?.toIntOrNull()
            if (n != null && n in 0..1_000_000_000) return n
            malformed = true
            return null
        }

        fun plus(a: Int?, b: Int?): Int? = a?.let { it + (b ?: 0) }?.also {
            if (it > 1_000_000_000) malformed = true
        }

        fun snapshot(
            input: Int?, output: Int?, reasoning: Int? = null, cached: Int?, total: Int? = null,
            written: Int? = null, shortWrites: Int? = null, longWrites: Int? = null,
            credits: Long? = null, standard: Boolean = true
        ): TokenUsage? {
            val complete = input != null && output != null
            if (malformed ||
                (total != null && complete && total != input + output) ||
                ((cached ?: 0) + (written ?: 0) > (input ?: 0)) ||
                ((reasoning ?: 0) > (output ?: 0)) ||
                ((shortWrites != null || longWrites != null) && (shortWrites ?: 0) + (longWrites ?: 0) != written) ||
                (input == null && output == null)
            ) return credits?.let { TokenUsage(reportedNanoCredits = it) }
            return TokenUsage(
                input, output, reasoning, cached, written,
                extendedWriteTokens = if (shortWrites != null || longWrites != null) longWrites ?: 0 else null,
                reportedNanoCredits = credits, standardTier = standard
            )
        }
    }
}
