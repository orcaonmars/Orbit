package com.hydrogen.ai.network.catalog

import org.junit.Assert.*
import org.junit.Test

class CatalogComparisonTest {
    @Test fun catalogPreservesSupportedTernaryQuantNamesBeforeDownload() {
        val repo = "test/quant"
        val rev = "a".repeat(40)
        fun row(q: String) = """{"rfilename":"model-$q.gguf","size":100,"lfs":{"sha256":"${"c".repeat(64)}","size":100}}"""
        val files = listOf("TQ1_0","TQ2_0","TQ3_0","Q8_MADEUP","IQ4_INVALID","FP16","FP32","Q2_0","Q3_K_S")
            .joinToString { row(it) }
        val listing = """{"id":"$repo","sha":"$rev","gated":false,"private":false,"tags":["gguf"],"gguf":{"total":1000},"siblings":[$files]}"""
        val rows = HuggingFaceCatalog({ listing }).files(repo,200)!!.comparisons(emptyMap()).associateBy { it.file.path }
        assertEquals("TQ1_0",rows.getValue("model-TQ1_0.gguf").quant)
        assertEquals("TQ2_0",rows.getValue("model-TQ2_0.gguf").quant)
        assertNull(rows.getValue("model-TQ3_0.gguf").quant)
        assertNull(rows.getValue("model-Q8_MADEUP.gguf").quant)
        assertNull(rows.getValue("model-IQ4_INVALID.gguf").quant)
        assertEquals("FP16",rows.getValue("model-FP16.gguf").quant)
        assertEquals("FP32",rows.getValue("model-FP32.gguf").quant)
        assertEquals("Q2_0",rows.getValue("model-Q2_0.gguf").quant)
        assertEquals("Q3_K_S",rows.getValue("model-Q3_K_S.gguf").quant)
    }

    @Test fun bindsOnlyThisPhonesWordsToExactWeightsAndNeverRatesAnAddOn() {
        val repo = "ggml-org/Qwen3-0.6B-GGUF"
        val revision = "afe8ad3577aa22500b3cd1c880f153b3b0e1cae8"
        val digest = "da2572f16c06133561ce56accaa822216f2391ef4d37fba427801cd6736417d4"
        // Public file metadata only. The other rows are synthetic comparators.
        fun row(path: String, bytes: Long, hash: String) =
            """{"rfilename":"$path","size":$bytes,"lfs":{"sha256":"$hash","size":$bytes}}"""
        val siblings = listOf(row("Qwen3-0.6B-Q4_0.gguf", 428970080, digest),
            row("alternate/Qwen3-0.6B-Q4_0.gguf", 428970080, "b".repeat(64)),
            row("mmproj-F16.gguf", 2000, "c".repeat(64)))
        val body = """{"id":"$repo","private":false,"gated":false,"sha":"$revision","tags":["gguf"],"gguf":{"total":751632384},"siblings":[${siblings.joinToString()}]}"""
        val catalog = HuggingFaceCatalog({ body })
        val choices = catalog.files(repo, Long.MAX_VALUE)!!
        val rows = choices.comparisons(mapOf(digest to CatalogLocalMeasurement(428970080,14.25),
            "b".repeat(64) to CatalogLocalMeasurement(428970080,Double.NaN),
            "Qwen3-0.6B-Q4_0.gguf" to CatalogLocalMeasurement(428970080,100.0),
            "c".repeat(64) to CatalogLocalMeasurement(2000,17.0)))
        assertEquals(2, rows.size)
        val measured = rows.single { it.file.sha256 == digest }
        assertEquals(14.25, measured.measuredWordsPerSecond!!, 0.0)
        assertEquals(751632384L, measured.parameters)
        assertEquals("Q4_0", measured.quant)
        assertEquals(revision, measured.file.revision)
        assertNull(rows.single { it.file.sha256 != digest }.measuredWordsPerSecond)
        assertTrue(choices.comparisons(emptyMap()).all { it.measuredWordsPerSecond == null })
        // A changed remote file length must never inherit the local observation, even with a claimed matching digest.
        val wrongSize = choices.copy(files = listOf(choices.files.first { it.ref.sha256 == digest }
            .let { it.copy(ref = it.ref.copy(size = it.ref.size + 1)) }))
        assertNull(wrongSize.comparisons(mapOf(digest to CatalogLocalMeasurement(428970080,14.25))).single().measuredWordsPerSecond)
    }
}
