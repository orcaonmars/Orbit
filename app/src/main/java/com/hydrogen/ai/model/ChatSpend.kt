package com.hydrogen.ai.model

import java.math.BigDecimal
import java.util.Locale

/** Constructed only when the person opens Chat spend. No transcript text or mutable account state. */
internal class ChatSpend(messages: List<ChatMessage>, labels: Labels = Labels()) {
    data class Row(val label: String, val receipt: SpendReceipt)

    /** Row labels for one interface language. The defaults are the English copy. */
    data class Labels(
        val photoRead: String = "Photo read %1\$d for reply %2\$d",
        val comparison: String = "Comparison %1\$d",
        val reply: String = "Reply %1\$d",
        val providerNotRecorded: String = "Provider not recorded",
        val locale: Locale = Locale.ENGLISH
    )

    val rows = buildList {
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
                add(Row(kind, receipt))
            }
            if (message.status == MessageStatus.COMPLETED && message.spend.none { !it.photoRead }) {
                val label = message.requestProfile?.providerLabel
                val known = ProviderPreset.entries.firstOrNull { it.title == label }?.title
                    ?: if (label == "Google") ProviderPreset.GOOGLE_GEMINI.title else labels.providerNotRecorded
                add(Row(String.format(labels.locale, if (message.comparison) labels.comparison else labels.reply, reply), SpendReceipt(known)))
            }
        }
    }.asReversed()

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
