package com.hydrogen.ai.model

/**
 * Pure Kotlin policy for trimming long chat histories to fit within a model's character budget.
 * Linear time, never throws, and has zero Android dependencies.
 */
object ContextWindowPolicy {

    const val DEFAULT_BUDGET_CHARS = 24_000
    const val IMAGE_COST_CHARS = 3_000
    const val CJK_CHAR_WEIGHT = 4

    data class Item(
        val role: String,
        val chars: Int,
        val imageCount: Int = 0
    )

    data class Plan(
        val keepFromIndex: Int,
        val droppedCount: Int,
        val usedChars: Int,
        val overBudget: Boolean
    )

    fun plan(
        items: List<Item>,
        budgetChars: Int = DEFAULT_BUDGET_CHARS,
        systemPromptChars: Int = 0
    ): Plan {
        val safeSystemChars = systemPromptChars.coerceAtLeast(0)
        val effectiveBudget = if (budgetChars <= 0) DEFAULT_BUDGET_CHARS else budgetChars
        if (items.isEmpty()) {
            return Plan(
                keepFromIndex = 0,
                droppedCount = 0,
                usedChars = safeSystemChars,
                overBudget = safeSystemChars > effectiveBudget
            )
        }

        val budgetLong = effectiveBudget.toLong()
        val lastIndex = items.lastIndex

        var usedLong = safeSystemChars.toLong() + itemCostLong(items[lastIndex])
        var keepFrom = lastIndex

        if (usedLong <= budgetLong) {
            var i = lastIndex - 1
            while (i >= 0) {
                val cost = itemCostLong(items[i])
                if (usedLong + cost <= budgetLong) {
                    usedLong += cost
                    keepFrom = i
                    i--
                } else {
                    break
                }
            }
        }

        while (keepFrom < lastIndex && shouldSkipLeadingRole(items[keepFrom].role)) {
            usedLong -= itemCostLong(items[keepFrom])
            keepFrom++
        }

        val overBudget = usedLong > budgetLong
        val saturatedUsed = usedLong.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

        return Plan(
            keepFromIndex = keepFrom,
            droppedCount = keepFrom,
            usedChars = saturatedUsed,
            overBudget = overBudget
        )
    }

    private fun itemCostLong(item: Item): Long {
        val safeChars = item.chars.coerceAtLeast(0).toLong()
        val safeImages = item.imageCount.coerceAtLeast(0).toLong()
        val rawCost = safeChars + safeImages * IMAGE_COST_CHARS.toLong()
        return rawCost
    }

    private fun shouldSkipLeadingRole(role: String): Boolean {
        val normalized = role.trim()
        return normalized.equals("assistant", ignoreCase = true) ||
            normalized.equals("tool", ignoreCase = true) ||
            normalized.equals("function", ignoreCase = true)
    }

    /**
     * Estimates budget-equivalent character cost for [text].
     * ASCII/Latin text averages ~4 chars per token (weight 1), whereas CJK characters
     * typically tokenize to ~1 token per character (weight [CJK_CHAR_WEIGHT]).
     * Other text costs one per UTF-16 code unit, so an emoji's surrogate pair costs 2; a surrogate pair that encodes a
     * supplementary CJK ideograph (Extension B and later) costs [CJK_CHAR_WEIGHT] like any other ideograph.
     */
    fun estimatedCharsLong(text: String): Long {
        var total = 0L
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val next = if (i + 1 < text.length) text[i + 1] else null
            if (ch.isHighSurrogate() && next != null && next.isLowSurrogate()) {
                val codePoint = 0x10000 + ((ch.code - 0xD800) shl 10) + (next.code - 0xDC00)
                total += if (isSupplementaryCjk(codePoint)) CJK_CHAR_WEIGHT.toLong() else 2L
                i += 2
            } else {
                total += if (isCjk(ch)) CJK_CHAR_WEIGHT.toLong() else 1L
                i++
            }
        }
        return total
    }

    fun estimatedChars(text: String): Int =
        estimatedCharsLong(text).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

    private fun isCjk(ch: Char): Boolean {
        val code = ch.code
        return code in 0x3000..0x303F || // CJK Symbols and Punctuation
            code in 0x3040..0x309F ||    // Hiragana
            code in 0x30A0..0x30FF ||    // Katakana
            code in 0x3400..0x4DBF ||    // CJK Unified Ideographs Extension A
            code in 0x4E00..0x9FFF ||    // CJK Unified Ideographs
            code in 0xAC00..0xD7AF ||    // Hangul Syllables
            code in 0xF900..0xFAFF ||    // CJK Compatibility Ideographs
            code in 0xFF00..0xFFEF       // Halfwidth and Fullwidth Forms
    }

    /** Supplementary and Tertiary Ideographic Planes: CJK Extensions B to J and Compatibility Ideographs Supplement. */
    private fun isSupplementaryCjk(codePoint: Int): Boolean = codePoint in 0x20000..0x3FFFF
}
