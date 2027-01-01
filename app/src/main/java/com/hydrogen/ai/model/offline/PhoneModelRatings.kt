package com.hydrogen.ai.model.offline

import java.util.Locale

internal enum class ModelPriority { FASTEST, BALANCED, QUALITY }

internal data class PhoneModelCandidate(
    val id: String,
    val fit: FitVerdict?,
    val sizeBytes: Long?,
    val parameters: Long?,
    val quant: String?,
    /** Counted words / elapsed seconds on this device and these exact weights. Never token throughput. */
    val measuredWordsPerSecond: Double? = null,
    val activeParameters: Long? = null,
)

internal enum class WordSpeedBand { SLOW, STEADY, FAST }
internal data class PhoneWordSpeed(val wordsPerSecond: Double, val measured: Boolean) {
    val band: WordSpeedBand get() = when {
        wordsPerSecond >= 8 -> WordSpeedBand.FAST
        wordsPerSecond >= 2 -> WordSpeedBand.STEADY
        else -> WordSpeedBand.SLOW
    }
}
internal data class PhoneModelRating(val speed: PhoneWordSpeed?, val quality: Int?)

/** One decision for the catalog and the installed list. Quality is a capacity heuristic, not a benchmark. */
internal object PhoneModelRatings {
    private fun bits(quant: String?): Int? {
        val name = quant?.takeIf { it.length <= 64 }?.trim()?.uppercase(Locale.ROOT) ?: return null
        return when (name) {
            // Conventional formats recognized by the pinned runtime, grouped by nominal
            // precision for estimation. A plausible-looking filename suffix is not a format.
            "Q1_0", "IQ1_S", "IQ1_M" -> 1
            "Q2_0", "Q2_K", "Q2_K_S", "IQ2_XXS", "IQ2_XS", "IQ2_S", "IQ2_M", "TQ1_0", "TQ2_0" -> 2
            "Q3_K_S", "Q3_K_M", "Q3_K_L", "IQ3_XXS", "IQ3_XS", "IQ3_S", "IQ3_M" -> 3
            "Q4_0", "Q4_1", "Q4_K_S", "Q4_K_M", "IQ4_NL", "IQ4_XS" -> 4
            "Q5_0", "Q5_1", "Q5_K_S", "Q5_K_M" -> 5
            "Q6_K" -> 6
            "Q8_0" -> 8
            "F16", "FP16", "BF16" -> 16
            "F32", "FP32" -> 32
            else -> null
        }
    }

    fun rate(model: PhoneModelCandidate, socModel: String? = null): PhoneModelRating {
        val bits = bits(model.quant)
        val params = model.parameters?.takeIf { it > 0 }
        val quality = if (bits == null || params == null) null else quality(params, bits)
        val measured = model.measuredWordsPerSecond?.takeIf { it.isFinite() && it > 0 }
        val speed = measured?.let { PhoneWordSpeed(it, measured = true) }
            ?: estimate(model, bits, socModel)?.let { PhoneWordSpeed(it, measured = false) }
        return PhoneModelRating(speed, quality)
    }

    // 1–5 based on total parameters discounted for precision. These are coarse guidance bands
    // (1B, 2.5B, 6B, 12B effective parameters), not observed answer scores or model-family comparisons.
    private fun quality(parameters: Long, bits: Int): Int {
        val capacity = parameters * when (bits) {
            1 -> .35; 2 -> .55; 3 -> .75; 4 -> .90; 5 -> .95; 6 -> .98; else -> 1.0
        }
        return when {
            capacity < 1e9 -> 1
            capacity < 2.5e9 -> 2
            capacity < 6e9 -> 3
            capacity < 12e9 -> 4
            else -> 5
        }
    }

    private fun estimate(model: PhoneModelCandidate, bits: Int?, soc: String?): Double? {
        val bytes = model.sizeBytes?.takeIf { it > 0 } ?: return null
        if (bits == null) return null
        val total = model.parameters?.takeIf { it > 0 }
        val active = model.activeParameters?.takeIf { total != null && it in 1..total }
        val fraction = if (total != null && active != null) active.toDouble() / total else 1.0
        // Scale the existing phone's 2B CPU seed by estimated active weight traffic and unpack work.
        // Converting this seed to approximate words is only an estimate; token timings are never measurements of words.
        val seed = SpeedEstimator.estimate(soc, 2_000_000_000L).tokensPerSecond * .65
        val giga = bytes / 1.2e9 * fraction
        val compute = (active?.toDouble() ?: total?.toDouble() ?: (bytes * 8.0 / bits)) / 2e9
        val load = .75 * giga + .25 * compute * (.75 + 1.0 / bits)
        return (seed / load).coerceIn(.05, 30.0)
    }

    fun recommend(
        models: List<PhoneModelCandidate>,
        priority: ModelPriority = ModelPriority.BALANCED,
        socModel: String? = null,
    ): PhoneModelCandidate? {
        val eligible = models.filter { it.id.isNotBlank() }
        val fit = if (eligible.any { it.fit == FitVerdict.RUNS_WELL }) FitVerdict.RUNS_WELL else FitVerdict.TIGHT
        data class Pick(val model: PhoneModelCandidate, val score: Double, val speed: Double, val quality: Int)
        return eligible.asSequence().filter { it.fit == fit }.mapNotNull { model ->
            val rating = rate(model, socModel)
            val speed = rating.speed?.wordsPerSecond
            val quality = rating.quality
            val score = when (priority) {
                ModelPriority.FASTEST -> speed
                ModelPriority.QUALITY -> quality?.toDouble()
                ModelPriority.BALANCED -> if (speed == null || quality == null) null else {
                    // Equal-weight harmonic mean: a very high score on one axis can't hide a poor score on the other.
                    val s = speed / (speed + 3.0)
                    val q = quality / 5.0
                    2 * s * q / (s + q)
                }
            } ?: return@mapNotNull null
            Pick(model, score, speed ?: 0.0, quality ?: 0)
        }.minWithOrNull(compareByDescending<Pick> { it.score }.thenByDescending { it.quality }
            .thenByDescending { it.speed }.thenBy { it.model.id })?.model
    }
}
