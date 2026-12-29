package com.hydrogen.ai.model.offline

internal enum class FitVerdict { RUNS_WELL, TIGHT, WONT_FIT }
internal data class FitResult(val verdict: FitVerdict, val requiredBytes: Long?)

/** Conservative CPU envelope with full weights, FP16 K/V, optional vision weights and working space. */
internal object FitCheck {
    const val WORKING_BYTES = 300L * 1024 * 1024

    fun assess(header: GgufHeader, modelBytes: Long, contextTokens: Int, totalBytes: Long,
               availableBytes: Long, visionBytes: Long = 0): FitResult {
        val unknown = FitResult(FitVerdict.WONT_FIT, null)
        // modelBytes is for one imported file, not the sum of a multipart weight set.
        if (header.weightFileCount != 1) return unknown
        if (modelBytes <= 0 || visionBytes < 0 || contextTokens <= 0 || totalBytes <= 0 ||
            availableBytes !in 0..totalBytes) return unknown
        val heads = header.heads ?: return unknown
        val kv = header.kvHeads ?: heads
        val layers = header.layers ?: return unknown
        if (heads <= 0 || kv !in 1..heads || layers <= 0) return unknown
        val perHead = header.embedding?.takeIf { it > 0 && it % heads == 0L }?.div(heads)
        val k = header.keyLength ?: perHead ?: return unknown
        val v = header.valueLength ?: perHead ?: return unknown
        if (k <= 0 || v <= 0 || (header.trainingContext != null && contextTokens > header.trainingContext)) return unknown
        val bytes = try {
            val cache = listOf(kv, layers, contextTokens.toLong(), 2L)
                .fold(Math.addExact(k, v), Math::multiplyExact)
            listOf(modelBytes, visionBytes, WORKING_BYTES).fold(cache, Math::addExact)
        } catch (_: ArithmeticException) { return unknown }
        // Leave at least a fifth of physical RAM for the OS. Tight means under 20% budget headroom.
        val budget = minOf(availableBytes, totalBytes - totalBytes / 5)
        val verdict = when {
            bytes > budget -> FitVerdict.WONT_FIT
            bytes > budget - budget / 5 -> FitVerdict.TIGHT
            else -> FitVerdict.RUNS_WELL
        }
        return FitResult(verdict, bytes)
    }
}
