package com.hydrogen.ai.offline

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

/** Synthetic one-layer decoder: every token embeds the same vector and only "a" scores above zero. */
internal object TinyPhoneWeights {
    private class LE(val out: OutputStream) {
        fun int(i: Int) { repeat(4) { out.write(i ushr (it * 8)) } }
        fun long(i: Long) { repeat(8) { out.write((i ushr (it * 8)).toInt()) } }
        fun float(f: Float) = int(f.toRawBits())
        fun string(s: String) { val bytes = s.toByteArray(); long(bytes.size.toLong()); out.write(bytes) }
    }
    fun write(file: File) = write(file, finite = false)
    fun writeFirstAnswer(file: File) = write(file, finite = true)

    private fun write(file: File, finite: Boolean) {
        val kv = ByteArrayOutputStream()
        val keys = LE(kv)
        var keyCount = 0
        fun key(name: String, type: Int) { keys.string(name); keys.int(type); keyCount++ }
        fun str(name: String, value: String) { key(name, 8); keys.string(value) }
        fun uint(name: String, value: Int) { key(name, 4); keys.int(value) }
        fun array(name: String, type: Int, size: Int, body: (Int) -> Unit) {
            key(name, 9); keys.int(type); keys.long(size.toLong()); repeat(size, body)
        }
        // Pagoda doesn't save a speed measured over less than a millisecond. The first answer is a single word, so its model
        // needs enough arithmetic, all of it with zeros, to take longer than that on any computer.
        val feedForward = if (finite) 262_144 else 16
        str("general.architecture", "llama"); str("general.name", "Pagoda ChatML fixture")
        uint("general.file_type", 0); uint("llama.context_length", 4096); uint("llama.embedding_length", 8)
        uint("llama.block_count", 1); uint("llama.feed_forward_length", feedForward); uint("llama.attention.head_count", 1)
        uint("llama.attention.head_count_kv", 1); uint("llama.rope.dimension_count", 8)
        key("llama.attention.layer_norm_rms_epsilon", 6); keys.float(0.00001f)
        str("tokenizer.ggml.model", "llama")
        val tokens = listOf("<unk>", "<s>", "</s>", "a") + (0..255).map { "<0x" + it.toString(16).uppercase().padStart(2, '0') + ">" }
        array("tokenizer.ggml.tokens", 8, tokens.size) { keys.string(tokens[it]) }
        array("tokenizer.ggml.scores", 6, tokens.size) { keys.float(0f) }
        array("tokenizer.ggml.token_type", 5, tokens.size) { keys.int(when (it) { 0 -> 2; 1, 2 -> 3; 3 -> 1; else -> 6 }) }
        uint("tokenizer.ggml.bos_token_id", 1); uint("tokenizer.ggml.eos_token_id", 2)
        uint("tokenizer.ggml.unknown_token_id", 0)
        val tensors = linkedMapOf(
            "token_embd.weight" to intArrayOf(8,tokens.size), "output_norm.weight" to intArrayOf(8),
            "output.weight" to intArrayOf(8,tokens.size), "blk.0.attn_norm.weight" to intArrayOf(8),
            "blk.0.attn_q.weight" to intArrayOf(8,8), "blk.0.attn_k.weight" to intArrayOf(8,8),
            "blk.0.attn_v.weight" to intArrayOf(8,8), "blk.0.attn_output.weight" to intArrayOf(8,8),
            "blk.0.ffn_norm.weight" to intArrayOf(8), "blk.0.ffn_gate.weight" to intArrayOf(8,feedForward),
            "blk.0.ffn_up.weight" to intArrayOf(8,feedForward), "blk.0.ffn_down.weight" to intArrayOf(feedForward,8)
        )
        val header = ByteArrayOutputStream()
        val h = LE(header)
        header.write("GGUF".toByteArray()); h.int(3); h.long(tensors.size.toLong()); h.long(keyCount.toLong()); kv.writeTo(header)
        val body = ByteArrayOutputStream(); val data = LE(body)
        for ((name, dims) in tensors) {
            while (body.size() % 32 != 0) body.write(0)
            h.string(name); h.int(dims.size); dims.forEach { h.long(it.toLong()) }; h.int(0); h.long(body.size().toLong())
            val values = dims.fold(1, Int::times)
            if (dims.size == 2 && ".ffn_" in name) body.write(ByteArray(values * 4)) else repeat(values) { i ->
                data.float(when {
                    dims.size == 1 -> 1f
                    // Only this second fixture changes the "a" embedding to axis 1; that axis selects EOS.
                    // The existing interruption fixture always remains on axis 0 and keeps emitting "a".
                    finite && name == "token_embd.weight" && i / 8 == 3 -> if (i % 8 == 1) 1f else 0f
                    finite && name == "output.weight" && i == 2 * 8 + 1 -> 32f
                    name == "token_embd.weight" && i % 8 == 0 -> 1f
                    name == "output.weight" && i == 24 -> 32f
                    else -> 0f
                })
            }
        }
        while (header.size() % 32 != 0) header.write(0)
        file.outputStream().buffered().use { header.writeTo(it); body.writeTo(it) }
    }
}
