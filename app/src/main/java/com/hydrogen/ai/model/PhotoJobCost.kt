package com.hydrogen.ai.model

import java.math.BigDecimal
import java.math.RoundingMode

/**
 * A rough price for a message with many photos, shown before it goes so nobody pays for 200 photos by surprise.
 * Pagoda asks first whenever the photos are read in parts ([PhotoReadingPlan.needsReading]), and also whenever the
 * chat has a spending cap that this send would reach. The figure counts every reading round plus the answer, using
 * the model's standard paid rates; earlier chat history is left out, so it is a floor, not a quote.
 */
object PhotoJobCost {

    /** About what a round's instructions, or the answer request's own words, add in input tokens. */
    const val PROMPT_TOKENS = 300

    /** About how long the final answer runs, in output tokens. */
    const val ANSWER_TOKENS = 1_000

    data class Estimate(
        val photos: Int,
        /** Every request this send makes: each reading round, then the answer. */
        val requests: Int,
        /** Null when the model has no known price, such as a local or custom server. */
        val nanoUsd: Long?
    )

    /** [rates] is the model's input and output price per token in billionths of a USD, or null when unknown. */
    fun estimate(
        photos: Int, cap: Int, tokensPerPhoto: Int, rates: Pair<Long, Long>?, canCombine: Boolean = true
    ): Estimate {
        val rounds = PhotoReadingPlan.rounds(photos, cap, canCombine)
        val reading = PhotoReadingPlan.needsReading(photos, cap, canCombine)
        val roundInput = if (reading) rounds.sumOf { minOf(it.count(), cap).toLong() * tokensPerPhoto + PROMPT_TOKENS } else 0L
        val answerInput = minOf(photos, cap.coerceAtLeast(0)).toLong() * tokensPerPhoto + PROMPT_TOKENS +
            PhotoReadingPlan.notesTokens(photos, cap, canCombine)
        val output = (if (reading) photos.toLong() * PhotoReadingPlan.NOTE_TOKENS_PER_PHOTO else 0L) + ANSWER_TOKENS
        val nano = rates?.let { (input, out) -> (roundInput + answerInput) * input + output * out }
        return Estimate(photos, (if (reading) rounds.size else 0) + 1, nano)
    }

    /**
     * The chat's known spend so far, from its saved receipts: what the service reported (one OpenRouter credit is one
     * US dollar), otherwise Pagoda's estimate. Requests with neither are left out and counted by [unpricedRequests].
     * Answers that a retry or an edit replaced were paid for too, so hidden versions count.
     */
    fun spentNanoUsd(messages: List<ChatMessage>): Long =
        MessageVersions.everyMessage(messages).sumOf { message -> message.spend.sumOf { it.knownNanoUsd() ?: 0L } }

    /**
     * Requests that may have cost something Pagoda can't put a figure on, including ones that failed after they went out
     * to a hosted service ([SpendReceipt.unfinished]). A server on the person's own network is free.
     * Replies copied into a branch are older than the chat itself and were asked for in another chat, so with
     * [chatCreatedAtEpochMs] they don't count. Neither do replies imported from another app.
     */
    fun unpricedRequests(messages: List<ChatMessage>, chatCreatedAtEpochMs: Long = 0L): Int =
        MessageVersions.everyMessage(messages).filter { it.role == MessageRole.ASSISTANT }.sumOf { message ->
            val receipts = message.spend.count { it.knownNanoUsd() == null && it.service !in FREE_SERVICES }
            // Older replies were saved without a receipt.
            val unrecorded = message.status == MessageStatus.COMPLETED && message.spend.none { !it.photoRead } &&
                message.requestProfile?.providerLabel !in FREE_SERVICES &&
                message.createdAtEpochMs >= chatCreatedAtEpochMs &&
                (message.requestProfile != null || message.modelId !in ImportedChats.SOURCES)
            receipts + if (unrecorded) 1 else 0
        }

    private val FREE_SERVICES = setOf("Local server", "Offline")

    private fun SpendReceipt.knownNanoUsd(): Long? = reportedNanoCredits ?: estimatedNanoUsd

    /** True when the chat has a cap and this send would reach it, counting an unknown price as nothing. */
    fun reachesCap(spentNanoUsd: Long, sendNanoUsd: Long?, capNanoUsd: Long?): Boolean =
        capNanoUsd != null && capNanoUsd > 0 && spentNanoUsd + (sendNanoUsd ?: 0L) >= capNanoUsd

    /** US dollars to two places, with anything above zero but under a cent shown as 0.01. */
    fun dollars(nanoUsd: Long): String {
        val usd = BigDecimal.valueOf(nanoUsd, 9)
        if (nanoUsd > 0 && usd < BigDecimal("0.01")) return "0.01"
        return usd.setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

    /**
     * A saved cap exactly as it is checked, to at least two places, so two caps that read the same are the same.
     * A cap saved before whole cents were required keeps its extra places here, rather than rounding.
     */
    fun capText(nanoUsd: Long): String {
        val usd = BigDecimal.valueOf(nanoUsd, 9).stripTrailingZeros()
        return usd.setScale(maxOf(2, usd.scale())).toPlainString()
    }

    /** Parses a typed cap such as "5" or "2.50" into billionths of a USD; blank, zero or part of a cent is refused. */
    fun parseCap(text: String): Long? {
        val value = text.trim().removePrefix("$").replace(',', '.').toBigDecimalOrNull() ?: return null
        if (value.signum() <= 0 || value > BigDecimal("100000") || value.stripTrailingZeros().scale() > 2) return null
        return value.movePointRight(9).setScale(0, RoundingMode.HALF_UP).toLong()
    }
}
