package com.hydrogen.ai.model

import java.math.BigDecimal
import java.util.Locale

/** Chat info and Usage share these rows. No transcript text or mutable account state. */
internal class ChatSpend private constructor(val rows: List<Row>) {
    constructor(messages: List<ChatMessage>, labels: Labels = Labels()) : this(spendRows(messages, labels))

    data class Row(val label: String, val receipt: SpendReceipt, val modelId: String, val createdAtEpochMs: Long)

    /** Row labels for one interface language. The defaults are the English copy. */
    data class Labels(
        val photoRead: String = "Photo read %1\$d for reply %2\$d",
        val comparison: String = "Comparison %1\$d",
        val reply: String = "Reply %1\$d",
        val providerNotRecorded: String = "Provider not recorded",
        val locale: Locale = Locale.ENGLISH
    )

    /** Group the exact rows shown in Chat info, including photo reads billed separately from the answer. */
    fun <K> groupedBy(key: (Row) -> K): Map<K, ChatSpend> = rows.groupBy(key).mapValues { ChatSpend(it.value) }

    // Input already includes cache traffic. A missing count is different from a reported zero.
    private fun tokens(value: (SpendReceipt) -> Int?): Long? {
        var total: Long? = null
        for (row in rows) value(row.receipt)?.let { total = (total ?: 0L) + it }
        return total
    }

    val partialTokens = rows.any { it.receipt.input == null || it.receipt.output == null }
    val inputTokens = tokens { it.input }
    val outputTokens = tokens { it.output }
    val reportedTokens = if (inputTokens == null && outputTokens == null) null else (inputTokens ?: 0L) + (outputTokens ?: 0L)

    val priced = rows.count { it.receipt.estimatedNanoUsd != null || it.receipt.reportedNanoCredits != null }
    /** Failed requests the service may have charged for. They have no cost, so [priced] leaves them out. */
    val unfinished = rows.count { it.receipt.unfinished }
    val savingsKnown = rows.count { it.receipt.estimatedSavingNanoUsd != null }

    private fun amount(value: (SpendReceipt) -> Long?): BigDecimal? {
        var total: BigDecimal? = null
        for (row in rows) {
            val nanos = value(row.receipt) ?: continue
            total = (total ?: BigDecimal.ZERO).add(BigDecimal.valueOf(nanos, 9))
        }
        return total
    }

    val estimated = amount { it.estimatedNanoUsd }
    val reported = amount { it.reportedNanoCredits }
    val cacheDifference = amount { it.estimatedSavingNanoUsd }
}

private fun spendRows(messages: List<ChatMessage>, labels: ChatSpend.Labels) = buildList {
    var reply = 0
    for (message in messages) {
        if (message.role != MessageRole.ASSISTANT) continue
        reply++
        var part = 0
        for (receipt in message.spend) {
            val kind = when {
                receipt.photoRead -> String.format(labels.locale, labels.photoRead, ++part, reply)
                message.comparison -> String.format(labels.locale, labels.comparison, reply)
                else -> String.format(labels.locale, labels.reply, reply)
            }
            add(ChatSpend.Row(kind, receipt, message.modelId, message.createdAtEpochMs))
        }
        if (message.status == MessageStatus.COMPLETED && message.spend.none { !it.photoRead }) {
            val label = message.requestProfile?.providerLabel
            val known = ProviderPreset.entries.firstOrNull { it.title == label }?.title
                ?: if (label == "Google") ProviderPreset.GOOGLE_GEMINI.title else labels.providerNotRecorded
            val kind = String.format(labels.locale, if (message.comparison) labels.comparison else labels.reply, reply)
            add(ChatSpend.Row(kind, SpendReceipt(known), message.modelId, message.createdAtEpochMs))
        }
    }
}.asReversed()
