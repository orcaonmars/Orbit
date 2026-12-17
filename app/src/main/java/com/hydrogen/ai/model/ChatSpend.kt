package com.hydrogen.ai.model

import java.math.BigDecimal

/** Constructed only when the person opens Chat spend. No transcript text or mutable account state. */
internal class ChatSpend(messages: List<ChatMessage>) {
    data class Row(val label: String, val receipt: SpendReceipt)

    val rows = buildList {
        var reply = 0
        for (message in messages) {
            if (message.role != MessageRole.ASSISTANT) continue
            reply++
            var part = 0
            for (receipt in message.spend) {
                val kind = when {
                    receipt.photoRead -> "Photo read ${++part} for reply $reply"
                    message.comparison -> "Comparison $reply"
                    else -> "Reply $reply"
                }
                add(Row(kind, receipt))
            }
            if (message.status == MessageStatus.COMPLETED && message.spend.none { !it.photoRead }) {
                val label = message.requestProfile?.providerLabel
                val known = ProviderPreset.entries.firstOrNull { it.title == label }?.title
                    ?: if (label == "Google") ProviderPreset.GOOGLE_GEMINI.title else "Provider not recorded"
                add(Row(if (message.comparison) "Comparison $reply" else "Reply $reply", SpendReceipt(known)))
            }
        }
    }.asReversed()

    val priced = rows.count { it.receipt.estimatedNanoUsd != null || it.receipt.reportedNanoCredits != null }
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
