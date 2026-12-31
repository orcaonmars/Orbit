package com.hydrogen.ai.network.catalog

import com.hydrogen.ai.model.download.ModelFileRef

/** Inputs for the same rating rule as installed models. A projector is an add-on, not a model. */
internal data class CatalogComparison(
    val file: ModelFileRef,
    val quant: String?,
    val parameters: Long?,
    val measuredWordsPerSecond: Double?,
)

/** A local observation is tied to the measured file's digest and actual byte count. */
internal data class CatalogLocalMeasurement(val bytes: Long, val wordsPerSecond: Double)

internal fun CatalogChoices.comparisons(observations: Map<String, CatalogLocalMeasurement>): List<CatalogComparison> =
    files.filterNot { it.projector }.map {
        CatalogComparison(it.ref, it.quant, parameters,
            observations[it.ref.sha256]?.takeIf { sample -> sample.bytes == it.ref.size }
                ?.wordsPerSecond?.takeIf { speed -> speed.isFinite() && speed > 0 })
    }
