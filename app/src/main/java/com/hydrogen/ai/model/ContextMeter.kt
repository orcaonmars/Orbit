package com.hydrogen.ai.model

import java.util.Locale

/**
 * How full a chat's context window is for the next send. Measured with the same character budget and
 * trimming rule as [ContextWindowTrimmer], so the meter tells the truth about what the model will see.
 */
data class ContextUsage(
    val usedChars: Long,
    val budgetChars: Int,
    val droppedMessages: Int,
    val overLimit: Boolean = false,
    val webSearchPaused: Boolean = false
) {
    enum class Level { HIDDEN, NOTICE, NEAR, TRIMMED, OVER_LIMIT }

    /** Share of the budget in use; may exceed 1 when older messages are being dropped. */
    val fraction: Float
        get() = if (budgetChars <= 0) 0f else (usedChars.toDouble() / budgetChars).toFloat().coerceAtLeast(0f)

    val approxTokens: Long
        get() {
            val chars = usedChars.coerceAtLeast(0L)
            val charsPerToken = ContextMeter.CHARS_PER_TOKEN.toLong()
            return chars / charsPerToken + if (chars % charsPerToken == 0L) 0L else 1L
        }
    val budgetTokens: Long get() = budgetChars.toLong() / ContextMeter.CHARS_PER_TOKEN

    val level: Level
        get() = when {
            overLimit -> Level.OVER_LIMIT
            droppedMessages > 0 -> Level.TRIMMED
            percent >= NEAR_PERCENT -> Level.NEAR
            percent >= SHOW_PERCENT -> Level.NOTICE
            else -> Level.HIDDEN
        }

    /** Whole percent for the label, never above 100. */
    val percent: Int
        get() = if (budgetChars <= 0) 0 else {
            val bounded = usedChars.coerceIn(0L, budgetChars.toLong())
            (bounded * 100L / budgetChars).toInt()
        }

    /**
     * One short line next to the context ring, in plain words (docs/ORBIT_DESIGN.md, "Context ring tooltip");
     * empty when the ring is hidden.
     */
    val label: String
        get() = when (level) {
            Level.HIDDEN -> ""
            Level.OVER_LIMIT -> "Current prompt or instructions may be too large for this model"
            Level.TRIMMED ->
                if (droppedMessages == 1) "Long chat: the oldest message isn't sent to this model. It stays in the chat"
                else "Long chat: the oldest $droppedMessages messages aren't sent to this model. They stay in the chat"
            Level.NEAR -> "This chat is $percent% full. Older messages may be left out"
            Level.NOTICE -> "This chat is $percent% full"
        }

    companion object {
        private const val SHOW_PERCENT = 50
        private const val NEAR_PERCENT = 85
        const val SHOW_FRACTION = SHOW_PERCENT / 100f
        const val NEAR_FRACTION = NEAR_PERCENT / 100f
    }
}

object ContextMeter {
    /** Rough average for English text; the meter always shows "~". */
    const val CHARS_PER_TOKEN = 4

    /** Same filter the send path applies before trimming: failed or empty replies are never sent. */
    fun isSent(message: ChatMessage): Boolean = when (message.role) {
        MessageRole.SYSTEM, MessageRole.USER -> true
        MessageRole.ASSISTANT -> message.status == MessageStatus.COMPLETED &&
            (message.content.isNotBlank() || message.turnMetadata?.toolCalls?.isNotEmpty() == true)
    }

    /**
     * Usage if the user sent now: the chat's sendable history plus the current draft ([draftText] weighted
     * with [ContextWindowPolicy.estimatedChars] and [draftImages] attached images).
     */
    fun measure(
        messages: List<ChatMessage>,
        systemPrompt: String,
        route: ProviderRoute,
        draftText: String,
        draftImages: Int = 0,
        budgetChars: Int = ContextWindowTrimmer.budgetFor(route)
    ): ContextUsage = measure(
        messages = messages,
        systemPrompt = systemPrompt,
        route = route,
        draftChars = ContextWindowPolicy.estimatedChars(draftText),
        draftImages = draftImages,
        budgetChars = budgetChars
    )

    /**
     * Usage if the user sent now: the chat's sendable history plus the current draft ([draftChars] text and
     * [draftImages] attached images).
     */
    fun measure(
        messages: List<ChatMessage>,
        systemPrompt: String,
        route: ProviderRoute,
        draftChars: Int = 0,
        draftImages: Int = 0,
        budgetChars: Int = ContextWindowTrimmer.budgetFor(route)
    ): ContextUsage {
        val budget = if (budgetChars <= 0) ContextWindowPolicy.DEFAULT_BUDGET_CHARS else budgetChars
        val (system, turns) = messages.filter(::isSent).partition { it.role == MessageRole.SYSTEM }
        val reserved = ContextWindowPolicy.estimatedCharsLong(systemPrompt) +
            system.sumOf { ContextWindowPolicy.estimatedCharsLong(it.content) }
        val items = turns.map {
            ContextWindowPolicy.Item(
                it.role.name.lowercase(),
                ContextWindowPolicy.estimatedChars(it.content),
                it.attachments.count { a -> !a.omittedFromRemote }
            )
        } + if (draftChars > 0 || draftImages > 0) {
            listOf(ContextWindowPolicy.Item("user", draftChars.coerceAtLeast(0), draftImages.coerceAtLeast(0)))
        } else {
            emptyList()
        }
        if (items.isEmpty()) return ContextUsage(reserved, budget, 0, overLimit = reserved > budget)
        val total = reserved + items.sumOf {
            it.chars.toLong() + it.imageCount.toLong() * ContextWindowPolicy.IMAGE_COST_CHARS
        }
        val plan = ContextWindowPolicy.plan(
            items = items,
            budgetChars = budget,
            systemPromptChars = reserved.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        )
        return ContextUsage(total, budget, plan.droppedCount, overLimit = reserved > budget || plan.overBudget)
    }

    /** 950 -> "950", 6000 -> "6k", 4200 -> "4.2k", 100000 -> "100k". */
    fun compact(value: Long): String = when {
        value < 1_000 -> value.coerceAtLeast(0).toString()
        value < 9_950 -> String.format(Locale.US, "%.1f", value / 1_000.0).removeSuffix(".0") + "k"
        else -> "${value / 1_000 + if (value % 1_000 >= 500) 1 else 0}k"
    }
}
