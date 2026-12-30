package com.hydrogen.ai.model.offline

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction

/** Routed experts per token. This is not the fraction of all model weights activated. */
internal data class MoeExperts(val count: Long, val usedCount: Long) {
    init { require(count in 1..0xffffffffL && usedCount in 1..count) }
}

/** Reads metadata, not tensors. Positions and counts are checked before allocating or seeking. */
internal data class GgufHeader(
    val architecture: String, val layers: Long?, val embedding: Long?,
    val heads: Long?, val kvHeads: Long?, val keyLength: Long?, val valueLength: Long?,
    val trainingContext: Long?, val experts: MoeExperts? = null, val weightFileCount: Int = 1,
    /** The file's declared predominant weight format; native loading still checks tensor layout. */
    val quant: String? = null
) {
    companion object {
        /** Count tensor dimensions for a local file without guessing from its size or file name. */
        fun inspectForImport(file: File): Pair<GgufHeader, Long> = RandomAccessFile(file, "r").use {
            val cursor = MetadataCursor(it)
            cursor.readHeader() to cursor.readParameterCount()
        }

        fun read(file: File): GgufHeader = RandomAccessFile(file, "r").use { input ->
            val cursor = MetadataCursor(input)
            cursor.readHeader()
        }
    }
}

private class MetadataCursor(private val input: RandomAccessFile) {
    private var tensorCount = 0L
    private val limit = minOf(input.length(), 64L * 1024 * 1024)
    private var order = ByteOrder.LITTLE_ENDIAN
    private fun bad(): Nothing = throw IOException("Invalid or unsupported GGUF metadata")
    private fun reserve(size: Long) { if (size < 0 || size > limit - input.filePointer) bad() }
    private fun bytes(size: Int): ByteArray {
        reserve(size.toLong())
        return ByteArray(size).also { input.readFully(it) }
    }
    private fun number(size: Int): Long {
        val b = ByteBuffer.wrap(bytes(size)).order(order)
        return when (size) {
            1 -> b.get().toLong() and 255
            2 -> b.short.toLong() and 65535
            4 -> b.int.toLong() and 0xffffffffL
            8 -> b.long
            else -> bad()
        }
    }
    private fun skip(size: Long) { reserve(size); input.seek(input.filePointer + size) }
    private fun string(max: Int): String {
        val length = number(8)
        if (length !in 0..max.toLong()) bad()
        return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes(length.toInt()))).toString()
    }
    private fun width(type: Long): Int = when (type) {
        0L,1L,7L -> 1
        2L,3L -> 2
        4L,5L,6L -> 4
        10L,11L,12L -> 8
        else -> bad()
    }
    private fun discard(type: Long) {
        when (type) {
            8L -> skip(number(8))
            9L -> {
                val element = number(4)
                val count = number(8)
                if (count !in 0..2_000_000L) bad()
                if (element == 8L) repeat(count.toInt()) { skip(number(8)) }
                else skip(count * width(element))
            }
            else -> skip(width(type).toLong())
        }
    }
    fun readHeader(): GgufHeader {
        if (!bytes(4).contentEquals("GGUF".toByteArray(Charsets.US_ASCII))) bad()
        val v = number(4)
        if (v == 0x03000000L) order = ByteOrder.BIG_ENDIAN else if (v != 2L && v != 3L) bad()
        tensorCount = number(8)
        if (tensorCount !in 0..1_000_000L) bad()
        val count = number(8)
        if (count !in 1..65_536L) bad()
        var arch: String? = null
        var declaredFiles: Int? = null
        var fileIndex: Int? = null
        var sawFileType = false
        var fileType: Long? = null
        val dims = mutableMapOf<String,Long>()
        val fields = listOf("block_count", "embedding_length", "attention.head_count", "attention.head_count_kv",
            "attention.key_length", "attention.value_length", "context_length", "expert_count", "expert_used_count")
        repeat(count.toInt()) {
            val key = string(1024)
            val type = number(4)
            when {
                key == "general.architecture" -> {
                    if (arch != null || type != 8L) bad()
                    arch = string(128).also { if (!it.matches(Regex("[a-zA-Z0-9_-]+"))) bad() }
                }
                key == "general.file_type" -> {
                    // GGUF UINT32. An omitted, ambiguous or unsupported declaration must stay unknown.
                    val value = if (type == 4L) number(4) else { discard(type); null }
                    fileType = if (sawFileType) null else value
                    sawFileType = true
                }
                key == "split.count" -> {
                    if (declaredFiles != null || type != 2L) bad()
                    declaredFiles = number(2).toInt()
                }
                key == "split.no" -> {
                    if (fileIndex != null || type != 2L) bad()
                    fileIndex = number(2).toInt()
                }
                fields.any { key.endsWith("." + it) } -> {
                    // A per-layer array cannot be summarized as a scalar safely.
                    val value = if (type in listOf(0L,2L,4L,10L)) number(width(type)) else { discard(type); -1L }
                    if (dims.put(key, value) != null) bad()
                }
                else -> discard(type)
            }
        }
        // A reassembled GGUF can retain split.count=0. Its weights are again in one file.
        if (fileIndex != null && declaredFiles == null) bad()
        val weightFileCount = maxOf(declaredFiles ?: 1, 1)
        if ((fileIndex ?: 0) >= weightFileCount) bad()
        val prefix = arch ?: bad()
        fun dim(s: String) = dims["$prefix.$s"]
        val experts = dim("expert_count")?.let { n ->
            dim("expert_used_count")?.takeIf { n in 1..0xffffffffL && it in 1..n }?.let { MoeExperts(n, it) }
        }
        return GgufHeader(prefix, dim("block_count"), dim("embedding_length"), dim("attention.head_count"),
            dim("attention.head_count_kv"), dim("attention.key_length"), dim("attention.value_length"), dim("context_length"),
            experts, weightFileCount, quantName(fileType))
    }
    // Format identifiers from llama_ftype in the pinned engine's include/llama.h.
    // These labels correspond to the rating rule's recognized precision families.
    // Removed, guessed, and unsupported formats deliberately have no label.
    private fun quantName(type: Long?): String? = when (type) {
        0L -> "F32"
        1L -> "F16"
        2L -> "Q4_0"
        3L -> "Q4_1"
        7L -> "Q8_0"
        8L -> "Q5_0"
        9L -> "Q5_1"
        10L -> "Q2_K"
        11L -> "Q3_K_S"
        12L -> "Q3_K_M"
        13L -> "Q3_K_L"
        14L -> "Q4_K_S"
        15L -> "Q4_K_M"
        16L -> "Q5_K_S"
        17L -> "Q5_K_M"
        18L -> "Q6_K"
        19L -> "IQ2_XXS"
        20L -> "IQ2_XS"
        21L -> "Q2_K_S"
        22L -> "IQ3_XS"
        23L -> "IQ3_XXS"
        24L -> "IQ1_S"
        25L -> "IQ4_NL"
        26L -> "IQ3_S"
        27L -> "IQ3_M"
        28L -> "IQ2_S"
        29L -> "IQ2_M"
        30L -> "IQ4_XS"
        31L -> "IQ1_M"
        32L -> "BF16"
        36L -> "TQ1_0"
        37L -> "TQ2_0"
        40L -> "Q1_0"
        41L -> "Q2_0"
        else -> null
    }

    fun readParameterCount(): Long {
        if (tensorCount !in 1..1_000_000L) bad()
        var total = 0L
        var largestOffset = 0L
        var minWeightBytes = 0L
        repeat(tensorCount.toInt()) {
            if (string(1024).isBlank()) bad()
            val rank = number(4)
            if (rank !in 1..4) bad()
            var elements = 1L
            repeat(rank.toInt()) {
                val dim = number(8)
                if (dim < 1 || elements > Long.MAX_VALUE / dim) bad()
                elements *= dim
            }
            if (total > Long.MAX_VALUE - elements) bad()
            total += elements
            number(4) // Tensor storage kind is interpreted by the native loader.
            val offset = number(8)
            if (offset < 0 || offset >= input.length()) bad()
            largestOffset = maxOf(largestOffset, offset)
            // A lower bound only. The native loader validates the quantization block layout.
            minWeightBytes += elements / 8
        }
        val payload = input.length() - input.filePointer
        if (largestOffset >= payload || minWeightBytes > payload) bad()
        return total
    }

}
