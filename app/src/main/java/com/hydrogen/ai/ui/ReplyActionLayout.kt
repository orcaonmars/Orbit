package com.hydrogen.ai.ui

internal enum class ReplyAction { COPY, READ, RETRY, SHARE, PICTURE, COMPARE, BRANCH }

internal data class ReplyActionPlan(val inline: List<ReplyAction>, val overflow: List<ReplyAction>)

/** Copy and Try again stay in reach, the rest waits behind More, and every target keeps its 48 dp. */
internal object ReplyActionLayout {
    private const val TARGET_DP = 48f
    private val common = setOf(ReplyAction.COPY, ReplyAction.RETRY)

    /** While a reply is read aloud its Stop button is one tap away, not in the menu. */
    fun plan(available: List<ReplyAction>, widthDp: Float, speaking: Boolean = false): ReplyActionPlan {
        val ordered = available.distinct()
        val primary = ordered.filter { it in common || speaking && it == ReplyAction.READ }
        val slots = (widthDp / TARGET_DP).toInt().coerceIn(1, ReplyAction.entries.size + 1)
        val needsMenu = primary.size < ordered.size || primary.size > slots
        val inline = primary.take(if (needsMenu) slots - 1 else slots)
        return ReplyActionPlan(inline, ordered.filterNot { it in inline })
    }
}
