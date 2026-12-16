package com.hydrogen.ai.model

object ReplyPlaybackPolicy {
    val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

    fun normalizeSpeed(value: Float): Float =
        if (value in speeds) value else 1f

    /** Restart at the current word when the engine reports ranges, otherwise at the chunk boundary. */
    fun remaining(chunks: List<String>, index: Int, offset: Int = 0): List<String> {
        if (chunks.isEmpty()) return emptyList()
        val rest = chunks.drop(index.coerceIn(chunks.indices))
        val chunk = rest.first()
        if (offset !in 1 until chunk.length) return rest
        val at = if (chunk[offset].isLowSurrogate() && chunk[offset - 1].isHighSurrogate()) offset - 1 else offset
        val word = chunk.substring(at).trimStart().takeIf { it.isNotEmpty() } ?: return rest
        return listOf(word) + rest.drop(1)
    }
}
