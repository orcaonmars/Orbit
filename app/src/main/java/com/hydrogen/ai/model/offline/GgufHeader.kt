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
    val trainingContext: Long?, val experts: MoeExperts? = null, val weightFileCount: Int = 1
) {
    companion object {
        fun read(file: File): GgufHeader = RandomAccessFile(file, "r").use { input ->
            val cursor = MetadataCursor(input)
            cursor.readHeader()
        }
    }
}

private class MetadataCursor(private val input: RandomAccessFile) {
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
        if (number(8) !in 0..1_000_000L) bad()
        val count = number(8)
        if (count !in 1..65_536L) bad()
        var arch: String? = null
        var declaredFiles: Int? = null
        var fileIndex: Int? = null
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
            experts, weightFileCount)
    }
}
