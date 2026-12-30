package com.hydrogen.ai.network.catalog

import com.hydrogen.ai.model.download.ModelFileRef

/** Inputs for the same rating rule as installed models. A projector is an add-on, not a model. */
internal data class CatalogComparison(
    val file: ModelFileRef,
    val quant: String?,
    val parameters: Long?,
    val measuredWordsPerSecond: Double?,
)

internal fun CatalogChoices.comparisons(wordsPerSecondByDigest: Map<String, Double>): List<CatalogComparison> =
    files.filterNot { it.projector }.map {
        CatalogComparison(it.ref, it.quant, parameters,
            wordsPerSecondByDigest[it.ref.sha256]?.takeIf { speed -> speed.isFinite() && speed > 0 })
    }
