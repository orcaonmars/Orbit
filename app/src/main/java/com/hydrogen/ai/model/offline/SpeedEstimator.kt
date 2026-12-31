package com.hydrogen.ai.model.offline

import java.util.Locale

internal enum class SpeedSource { SOC_ESTIMATE, BENCHMARK, REPLIES, SAVED_MEASUREMENT }
internal data class DecodeTiming(val tokens: Int, val milliseconds: Long) {
    fun rate(): Double? = if (tokens > 0 && milliseconds > 0) tokens * 1000.0 / milliseconds else null
}
internal data class SpeedEstimate(val tokensPerSecond: Double, val source: SpeedSource)

internal object SpeedEstimator {
    const val BENCH_MILLIS = 10_000L
    // Deliberately conservative 2B CPU starting estimates, not device benchmark results.
    private val seeds = mapOf("SM8750" to 6.0, "SM8650" to 5.0, "SM8550" to 4.0, "TENSOR G4" to 3.0)

    /** The expert-count ratio alone excludes shared/dense parameters; never multiply total by it. */
    fun estimate(socModel: String?, model: InstalledModel, benchmark: DecodeTiming? = null,
                 replies: List<DecodeTiming> = emptyList()): SpeedEstimate {
        val estimate = estimate(socModel, model.parameters, model.activeParameters, benchmark, replies)
        // The app-private index keeps measurements for this device across process restarts.
        if (estimate.source != SpeedSource.SOC_ESTIMATE) return estimate
        return model.measuredSpeed?.takeIf { it.isFinite() && it > 0 }?.let {
            SpeedEstimate(it, SpeedSource.SAVED_MEASUREMENT)
        } ?: estimate
    }

    /** Pass Build.SOC_MODEL (or null pre-31). Timings belong to this exact device and model. */
    fun estimate(socModel: String?, parameters: Long, activeParameters: Long? = null,
                 benchmark: DecodeTiming? = null, replies: List<DecodeTiming> = emptyList()): SpeedEstimate {
        require(parameters > 0)
        val active = activeParameters ?: parameters
        require(active in 1..parameters)
        val measured = replies.asReversed().asSequence().filter { it.tokens >= 2 }.mapNotNull { it.rate() }
            .take(9).sorted().toList()
        if (measured.isNotEmpty()) {
            val middle = measured.size / 2
            val median = (measured[(measured.size - 1) / 2] + measured[middle]) / 2
            return SpeedEstimate(median, SpeedSource.REPLIES)
        }
        if (benchmark != null && benchmark.milliseconds >= BENCH_MILLIS) {
            benchmark.rate()?.let { return SpeedEstimate(it, SpeedSource.BENCHMARK) }
        }
        val seed = seeds[socModel?.trim()?.uppercase(Locale.ROOT)] ?: 2.0
        return SpeedEstimate((seed * 2_000_000_000.0 / active).coerceIn(0.1, 30.0), SpeedSource.SOC_ESTIMATE)
    }

}
